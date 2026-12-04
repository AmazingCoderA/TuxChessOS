; Sector 1. Loaded only when the BIOS has no extended INT 13h calls.
; It has a whole sector to itself, so it can afford a proper CHS reader that
; loads the real stage 2. LBA 1 is always cylinder 0 / head 0 / sector 2,
; which is all stage 1 needs to fetch this file.
bits 16
%include "layout.inc"
org STAGE1B_ADDRESS

chs_cyl     equ 0x0610
chs_head    equ 0x0612
chs_sector  equ 0x0613
buf_offset  equ 0x0614

start:
    cli
    xor ax, ax
    mov ds, ax
    mov es, ax
    mov ss, ax
    mov sp, BOOT_SECTOR_ADDRESS
    sti

    ; Geometry from the BIOS, with safe defaults for strange BIOSes.
    mov word [DISK_INFO_ADDRESS + DiskInfo.heads], 16
    mov byte [DISK_INFO_ADDRESS + DiskInfo.sectors], 63
    mov ah, 0x08
    mov dl, [DISK_INFO_ADDRESS + DiskInfo.drive]
    xor cx, cx
    xor dh, dh
    xor di, di
    int 0x13
    jc .geometry_done
    mov eax, ecx
    and eax, 0x3F                   ; CL bits 0..5 = sectors per track
    jz .geometry_done
    mov [DISK_INFO_ADDRESS + DiskInfo.sectors], al
    xor eax, eax
    mov al, dh                      ; DH = last head
    inc eax
    mov [DISK_INFO_ADDRESS + DiskInfo.heads], ax
.geometry_done:

    mov byte [DISK_INFO_ADDRESS + DiskInfo.use_edd], 0
    mov eax, STAGE2_FIRST_SECTOR
    mov cx, STAGE2_SECTOR_COUNT
    mov bx, STAGE2_ADDRESS
.next_sector:
    push eax
    push bx
    push cx
    call read_one_sector
    pop cx
    pop bx
    pop eax
    jc disk_error
    inc eax
    add bx, SECTOR_SIZE
    loop .next_sector
    jmp 0:STAGE2_ADDRESS

; Reads one 512-byte sector. EAX = LBA, ES:BX = destination.
read_one_sector:
    mov [buf_offset], bx
    movzx ebx, word [DISK_INFO_ADDRESS + DiskInfo.heads]
    movzx ecx, byte [DISK_INFO_ADDRESS + DiskInfo.sectors]
    test ebx, ebx
    jz .fail
    test ecx, ecx
    jz .fail
    imul ebx, ecx                   ; sectors per cylinder
    xor edx, edx
    div ebx                         ; EAX=cylinder, EDX=remaining sectors
    cmp eax, 1024
    jae .fail
    mov [chs_cyl], ax
    mov eax, edx
    div ecx                         ; EAX=head, EDX=sector-1
    cmp ax, [DISK_INFO_ADDRESS + DiskInfo.heads]
    jae .fail
    mov [chs_head], al
    inc edx
    mov [chs_sector], dl

    mov dx, [chs_cyl]
    mov cx, dx
    shr cx, 2
    and cx, 0xC0                    ; cylinder bits 8,9 go to CL bits 6,7
    or cl, [chs_sector]
    mov ch, dl                      ; cylinder bits 0..7
    mov dh, [chs_head]
    mov dl, [DISK_INFO_ADDRESS + DiskInfo.drive]
    mov bx, [buf_offset]
    mov ax, 0x0201                  ; AH=02 (read), AL=1 sector
    int 0x13
    ret
.fail:
    stc
    ret

disk_error:
    mov ah, 0x0E
    mov al, 'E'
    xor bh, bh
    int 0x10
.stop:
    cli
    hlt
    jmp .stop

    times 446 - ($ - $$) db 0
    times 64 db 0
    dw 0xAA55
