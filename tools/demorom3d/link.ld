OUTPUT_ARCH(mips)
ENTRY(_start)
SECTIONS {
  . = 0x80000400;
  .text : { *(.text.start) *(.text .text.*) }
  .rodata : { *(.rodata .rodata.* .rodata1) }
  .data : { *(.data .data.* .sdata .sdata.* .lit4 .lit8) }
  . = ALIGN(8);
  __bss_start = .;
  .bss : { *(.sbss .sbss.* .bss .bss.* COMMON) }
  . = ALIGN(8);
  __bss_end = .;
  /DISCARD/ : { *(.MIPS.abiflags) *(.reginfo) *(.comment) *(.pdr) *(.gnu.attributes) }
}
