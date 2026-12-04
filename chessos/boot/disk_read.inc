
; Reads sectors from the boot drive.
;   EAX   = first sector, in 512-byte sectors counted from the start of chessos.img
;   CX    = number of 512-byte sectors
;   ES:DI = where to put them
; On return the carry flag is set if the read failed and disk_error_code
; holds the BIOS error code. All registers are kept.
; Old BIOSes (no INT 13h extensions) use CHS reads; stage 1 loads a small
; CHS-only loader from sector 1, which sets DiskInfo.use_edd to 0.

%ifdef STAGE2
chs_cyl             equ 0x0B00
chs_head            equ 0x0B02
chs_sector          equ 0x0B03
chs_lba             equ 0x0B04
chs_count           equ 0x0B08
chs_buffer_offset   equ 0x0B0A
chs_buffer_segment  equ 0x0B0C
%endif

read_disk_sectors:
    pushad
    add eax, [DISK_INFO_ADDRESS + DiskInfo.image_first_sector]
    cmp byte [DISK_INFO_ADDRESS + DiskInfo.use_edd], 0
    je .chs_read

    ; --- extended INT 13h (the normal case) ---
    movzx ebx, byte [DISK_INFO_ADDRESS + DiskInfo.sectors_per_read_unit]
    xor edx, edx
    div ebx
    mov [read_packet.first_sector], eax

    ;the sector count rounded up to whole drive sectors
    movzx eax, cx
    add eax, ebx
    dec eax
    xor edx, edx
    div ebx
    mov [read_packet.sector_count], ax

    mov [read_packet.buffer_offset], di
    mov [read_packet.buffer_segment], es
    mov si, read_packet
    mov ah, 0x42                    ;BIOS extended read
    mov dl, [DISK_INFO_ADDRESS + DiskInfo.drive]
    int 0x13
    mov [disk_error_code], ah       ;mov and popad leave the carry flag alone
    popad
    ret

.chs_read:
%ifdef STAGE2
    ; CDs cannot be read without INT 13h extensions.
    cmp byte [DISK_INFO_ADDRESS + DiskInfo.sectors_per_read_unit], 1
    jne .chs_fail
    mov [chs_lba], eax
    mov [chs_count], cx
    mov [chs_buffer_offset], di
    mov [chs_buffer_segment], es
.chs_next:
    mov eax, [chs_lba]
    movzx ebx, word [DISK_INFO_ADDRESS + DiskInfo.heads]
    movzx ecx, byte [DISK_INFO_ADDRESS + DiskInfo.sectors]
    test ebx, ebx
    jz .chs_fail
    test ecx, ecx
    jz .chs_fail
    imul ebx, ecx
    xor edx, edx
    div ebx                         ; EAX=cylinder, EDX=rest
    cmp eax, 1024
    jae .chs_fail
    mov [chs_cyl], ax
    mov eax, edx
    div ecx                         ; EAX=head, EDX=sector-1
    cmp ax, [DISK_INFO_ADDRESS + DiskInfo.heads]
    jae .chs_fail
    mov [chs_head], al
    inc edx
    mov [chs_sector], dl

    mov dx, [chs_cyl]
    mov cx, dx
    shr cx, 2
    and cx, 0xC0
    or cl, [chs_sector]
    mov ch, dl
    mov dh, [chs_head]
    mov dl, [DISK_INFO_ADDRESS + DiskInfo.drive]
    mov es, [chs_buffer_segment]
    mov bx, [chs_buffer_offset]
    mov ax, 0x0201
    int 0x13
    jc .chs_error

    inc dword [chs_lba]
    add word [chs_buffer_offset], SECTOR_SIZE
    jnc .chs_no_wrap
    mov ax, [chs_buffer_segment]
    add ax, 0x1000
    mov [chs_buffer_segment], ax
.chs_no_wrap:
    dec word [chs_count]
    jnz .chs_next
    clc
    popad
    ret
.chs_error:
    mov [disk_error_code], ah
    stc
    popad
    ret
.chs_fail:
    mov byte [disk_error_code], 0xFF
    stc
    popad
    ret
%else
.chs_read:
    mov byte [disk_error_code], 0xFF
    stc
    popad
    ret
%endif

disk_error_code db 0

;disk address packet that BIOS function 0x42 needs
align 4
read_packet:
                db 16   ;size of this packet
                db 0
.sector_count   dw 0
.buffer_offset  dw 0
.buffer_segment dw 0
.first_sector   dd 0    ;low half of the 64-bit sector number
                dd 0    ;high half, always 0
