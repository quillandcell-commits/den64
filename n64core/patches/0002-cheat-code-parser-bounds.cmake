# Patch 0002: bounds fixes in the libretro cheat-code parser (retro_cheat_set).
#
# Upstream copies each hex group into `char codePartS[matchLength]` and then writes the
# terminator at codePartS[matchLength], one byte past the end of the stack array, and
# collects parts into a fixed 256-entry array without checking the count. Den64 lets players
# type GameShark codes, so the parser must be safe for any input: size the buffer +1 and
# stop at 256 parts. (Den64 also validates codes before they reach the core.)
# GPLv2: published in source form here and applied verbatim at build time.
set(_f "${M64P}/libretro/libretro.c")
file(READ "${_f}" _src)

set(_a1 "               char codePartS[matchLength];")
string(FIND "${_src}" "${_a1}" _pos)
if(_pos EQUAL -1)
  message(FATAL_ERROR "patch 0002: anchor 1 not found in libretro.c (core updated? re-check patch)")
endif()
string(REPLACE "${_a1}" "               char codePartS[matchLength + 1]; /* [n64core patch 0002] room for the NUL */" _src "${_src}")

set(_a2 "               codeParts[partCount++]=strtoul(codePartS,NULL,16);")
string(FIND "${_src}" "${_a2}" _pos)
if(_pos EQUAL -1)
  message(FATAL_ERROR "patch 0002: anchor 2 not found in libretro.c (core updated? re-check patch)")
endif()
string(REPLACE "${_a2}" "               if (partCount < 256) codeParts[partCount++]=strtoul(codePartS,NULL,16); /* [n64core patch 0002] */" _src "${_src}")

file(WRITE "${_f}" "${_src}")
