# Patch 0001: mask the AI (audio) DMA address to the 24 bits real hardware decodes.
#
# Upstream stores whatever the CPU writes to AI_DRAM_ADDR. Homebrew that writes a
# KSEG0 address (0x80xxxxxx) makes the audio backend read far outside RDRAM and
# crash (found with krom's public-domain PCM sound demos). Retail games write
# physical addresses, so they are unaffected. GPLv2: this change is published in
# source form here and applied verbatim at build time.
set(_f "${M64P}/mupen64plus-core/src/device/rcp/ai/ai_controller.c")
file(READ "${_f}" _src)
set(_anchor "    case AI_STATUS_REG:\n        clear_rcp_interrupt(ai->mi, MI_INTR_AI);")
string(FIND "${_src}" "${_anchor}" _pos)
if(_pos EQUAL -1)
  message(FATAL_ERROR "patch 0001: anchor not found in ai_controller.c (core updated? re-check patch)")
endif()
string(REPLACE "${_anchor}"
"    case AI_DRAM_ADDR_REG:
        /* [n64core patch 0001] hardware decodes 24 address bits, 8-byte aligned */
        masked_write(&ai->regs[AI_DRAM_ADDR_REG], value & UINT32_C(0x00FFFFF8), mask);
        return;

${_anchor}" _src "${_src}")
file(WRITE "${_f}" "${_src}")
