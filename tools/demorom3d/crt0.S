# Den64 demo: entry point (loaded at 0x80000400 by the IPL3 boot code)
    .set noreorder
    .section .text.start
    .global _start
_start:
    li    $t0, 0x24000000        # Status: CU1 (FPU) on, FR=1 off... (bit 26 = FR)
    li    $t0, 0x20000000        # CU1 only (32-bit FPU mode), interrupts off
    mtc0  $t0, $12
    nop
    ctc1  $zero, $31             # FPU: round to nearest, no exceptions
    la    $sp, 0x803FFFF0
    la    $t0, __bss_start
    la    $t1, __bss_end
1:  beq   $t0, $t1, 2f
    nop
    sw    $zero, 0($t0)
    b     1b
    addiu $t0, $t0, 4
2:  jal   main
    nop
3:  b     3b
    nop
