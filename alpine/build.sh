#!/usr/bin/env bash
# Builds the tiny Alpine variant (terminal mode) and, optionally, the combo
# image that offers both Alpine and the tweaked ChessOS in one boot menu.
# Heavy files are kept in $WORK (tmp) and the result in dist/ only.
set -euo pipefail

VARIANT="${1:-combo}"            # alpine | combo
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
WORK="${WORKDIR:-/tmp/chessos-alpine-work}"
OUT="${OUTDIR:-$ROOT/dist}"
ALPINE_VER="${ALPINE_VER:-3.23}"
MIRROR="${MIRROR:-https://dl-cdn.alpinelinux.org/alpine}"
RAM_MB="${RAM_MB:-512}"           # used in docs / smoke tests

WORK="$WORK/$VARIANT-$ALPINE_VER"
BASEFS="$WORK/basefs"
ROOTFS="$WORK/rootfs"
ISO_DIR="$WORK/iso"
BOOT_DIR="$ISO_DIR/boot"
CACHE_TAR="${ROOTFS_CACHE:-$WORK/basefs.tar.gz}"
mkdir -p "$WORK" "$OUT" "$BASEFS" "$BOOT_DIR"

log() { printf '\n[%s] %s\n' "$VARIANT" "$*"; }

# ---------------------------------------------------------------- apk-tools
log "getting apk-tools for Alpine $ALPINE_VER"
APKINDEX="$WORK/APKINDEX.tar.gz"
[ -f "$APKINDEX" ] || curl -fsSL -o "$APKINDEX" "$MIRROR/v$ALPINE_VER/main/x86_64/APKINDEX.tar.gz"
APK_PKG=$(tar -xzOf "$APKINDEX" APKINDEX | awk '
    /^P:apk-tools-static$/ {found=1}
    found && /^V:/ {v=substr($0,3)}
    found && /^$/ && v && !printed {
        print "apk-tools-static-" v ".apk"
        printed=1
        found=0
        v=""
    }
')
[ -n "$APK_PKG" ] || { echo "cannot find apk-tools-static" >&2; exit 1; }
if [ ! -x "$WORK/apkbin/sbin/apk.static" ]; then
    [ -f "$WORK/apk-static.apk" ] || \
        curl -fsSL -o "$WORK/apk-static.apk" "$MIRROR/v$ALPINE_VER/main/x86_64/$APK_PKG"
    mkdir -p "$WORK/apkbin"
    tar -xzf "$WORK/apk-static.apk" -C "$WORK/apkbin" sbin/apk.static
    chmod +x "$WORK/apkbin/sbin/apk.static"
fi
APK="$WORK/apkbin/sbin/apk.static"

# ------------------------------------------------------------- repositories
mkdir -p "$BASEFS/etc/apk" "$BASEFS/lib/apk/db" "$BASEFS/var/cache/apk" \
         "$BASEFS/etc/apk/keys" "$BASEFS/var/log" \
         "$BASEFS/etc/apk/protected_paths.d" "$BASEFS/etc/apk/cache"
: > "$BASEFS/lib/apk/db/installed"
: > "$BASEFS/etc/apk/world"
cat > "$BASEFS/etc/apk/repositories" <<EOF
$MIRROR/v$ALPINE_VER/main
$MIRROR/v$ALPINE_VER/community
EOF
# The snippet from the request, kept runnable inside the image too.
mkdir -p "$BASEFS/usr/local/bin"
cat > "$BASEFS/usr/local/bin/setup-repos" <<'EOF'
#!/bin/sh
ver=$(cut -d. -f1,2 /etc/alpine-release)
echo "https://dl-cdn.alpinelinux.org/alpine/v${ver}/main" > /etc/apk/repositories
echo "https://dl-cdn.alpinelinux.org/alpine/v${ver}/community" >> /etc/apk/repositories
apk update && apk add --no-cache bash curl ca-certificates gcompat libstdc++
EOF
chmod +x "$BASEFS/usr/local/bin/setup-repos"

run_apk() {
    # apk may exit non-zero when package triggers cannot run inside the
    # current sandbox (GitHub Actions runners deny unshare). Package files
    # themselves are unpacked fine, so we only warn and keep going.
    if ! "$APK" --root "$BASEFS" --arch x86_64 --no-cache --allow-untrusted "$@"; then
        echo "WARNING: apk add $* finished with errors (likely skipped triggers); continuing"
    fi
}

# -------------------------------------------------------------- install OS
if [ -f "$CACHE_TAR" ]; then
    log "restoring base rootfs from cache"
    rm -rf "$BASEFS"
    tar -xzf "$CACHE_TAR" -C "$WORK"
else
    log "installing packages (slow step, cached in CI)"
    run_apk add alpine-keys
    run_apk add \
        alpine-baselayout alpine-keys apk-tools busybox musl \
        bash curl ca-certificates gcompat libstdc++ \
        busybox-extras kmod iw wpa_supplicant dhcpcd \
        bluez bluez-tools \
        w3m aria2 mpg123 libcaca libcaca-apps \
        font-terminus font-unifont font-dejavu fontconfig \
        gnuchess \
        linux-firmware-none linux-lts
    tar -czf "$CACHE_TAR" -C "$WORK" basefs
fi

# Our own configuration and commands live in the overlay, never in the cache.
rm -rf "$ROOTFS"
cp -a "$BASEFS" "$ROOTFS"
cp -a "$ROOT/alpine/overlay/." "$ROOTFS/"
find "$ROOTFS/usr/local/bin" -type f -exec chmod +x {} +
chmod +x "$ROOTFS/etc/init.d/startup"

# Minimal /dev nodes so busybox init can open console before devtmpfs mounts.
mkdir -p "$ROOTFS/dev" "$ROOTFS/proc" "$ROOTFS/sys" "$ROOTFS/run"
mknod -m 600 "$ROOTFS/dev/console" c 5 1 2>/dev/null || true
mknod -m 666 "$ROOTFS/dev/null"    c 1 3 2>/dev/null || true
mknod -m 666 "$ROOTFS/dev/tty"     c 5 0 2>/dev/null || true
mknod -m 620 "$ROOTFS/dev/tty1"    c 4 1 2>/dev/null || true

# Hotkey helper (Super+Enter / Alt+Tab / Super+arrows to switch tty1<->tty2).
if command -v gcc >/dev/null 2>&1; then
    gcc -static -O2 -s -o "$ROOTFS/usr/local/bin/hotkeys" "$ROOT/alpine/tools/hotkeys.c" || true
fi

# Kernel goes next to the bootloader, not inside the initramfs.
cp "$ROOTFS/boot/vmlinuz-lts" "$BOOT_DIR/vmlinuz"
rm -f "$ROOTFS/boot/vmlinuz-lts"
rm -rf "$ROOTFS/var/cache/apk/"* "$ROOTFS/tmp/"*

# --------------------------------------------------------------- initramfs
log "building initramfs"
(cd "$ROOTFS" && find . -print0 | cpio --null -o -H newc | xz -T0 -6 > "$BOOT_DIR/initramfs.xz")

# --------------------------------------------------------------- isolinux
log "building bootable ISO"
_SYSLINUX_BIOS=/usr/lib/syslinux/modules/bios
cp /usr/lib/ISOLINUX/isolinux.bin "$ISO_DIR/isolinux.bin"
for f in ldlinux.c32 libcom32.c32 libutil.c32 menu.c32; do
    [ -f "$_SYSLINUX_BIOS/$f" ] && cp "$_SYSLINUX_BIOS/$f" "$ISO_DIR/$f"
done
if [ -f /usr/lib/syslinux/memdisk ]; then
    cp /usr/lib/syslinux/memdisk "$BOOT_DIR/memdisk"
elif [ -f "$_SYSLINUX_BIOS/memdisk" ]; then
    cp "$_SYSLINUX_BIOS/memdisk" "$BOOT_DIR/memdisk"
fi

{
cat <<EOF
UI menu.c32
PROMPT 0
TIMEOUT 120
MENU TITLE ChessOS / Alpine toolbox

LABEL alpine
  MENU LABEL Alpine Linux (terminal, tweaked)
  KERNEL /boot/vmlinuz
  INITRD /boot/initramfs.xz
  APPEND quiet init=/sbin/init

LABEL alpine-en
  MENU LABEL Alpine Linux (English help)
  KERNEL /boot/vmlinuz
  INITRD /boot/initramfs.xz
  APPEND quiet init=/sbin/init lang=en

LABEL alpine-ru
  MENU LABEL Alpine Linux (Russian help)
  KERNEL /boot/vmlinuz
  INITRD /boot/initramfs.xz
  APPEND quiet init=/sbin/init lang=ru
EOF
if [ "$VARIANT" = "combo" ]; then
    cat <<EOF

LABEL chessos
  MENU LABEL ChessOS (tweaked)
  KERNEL /boot/memdisk
  INITRD /boot/chessos.img
  APPEND harddisk
EOF
    cp "$ROOT/chessos/chessos.img" "$BOOT_DIR/chessos.img"
fi
} > "$ISO_DIR/isolinux.cfg"

if [ "$VARIANT" = "combo" ]; then NAME="chessos-combo"; else NAME="alpine-tweaked"; fi
ISO="$OUT/$NAME.iso"
xorriso -as mkisofs -quiet -V "$NAME" \
    -b isolinux.bin -c boot.cat -no-emul-boot -boot-load-size 4 \
    -boot-info-table -isohybrid-mbr /usr/lib/ISOLINUX/isohdpfx.bin \
    -o "$ISO" "$ISO_DIR"
isohybrid "$ISO" 2>/dev/null || true

log "done: $ISO ($(du -h "$ISO" | cut -f1))"
printf 'Boot it with: qemu-system-x86_64 -m %sM -cdrom "%s"\n' "$RAM_MB" "$ISO"
