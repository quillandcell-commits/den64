# =============================================================================
#  :emubridge native  -  libn64bridge.so
#  A small libretro *frontend*: it dlopen()s the core (libmupen64plus_next_gles3.so,
#  built by :n64core) and provides OpenGL ES 3 (EGL), Oboe audio, input and JNI.
#  It contains no emulator code; the core is reached only through the libretro C API.
# =============================================================================
cmake_minimum_required(VERSION 3.22.1)
project(n64bridge C CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

find_package(oboe REQUIRED CONFIG)

add_library(n64bridge SHARED
  jni_bridge.cpp
  emu_session.cpp
  egl_context.cpp
  gl_renderer.cpp
  oboe_audio.cpp
  libretro_host.cpp
  core_options.cpp
  log.cpp)

target_include_directories(n64bridge PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
target_compile_options(n64bridge PRIVATE -Wall -Wextra -Wno-unused-parameter -fvisibility=hidden)
target_link_libraries(n64bridge PRIVATE oboe::oboe android log EGL GLESv3 dl)
# 16 KB page-size compatible (required for Play on Android 15+ devices).
target_link_options(n64bridge PRIVATE "-Wl,-z,max-page-size=16384")

# -----------------------------------------------------------------------------
#  libden7z.so: .7z support for the game library (list / read header / extract).
#  Igor Pavlov's 7-Zip decoder from the LZMA SDK 26.06 "C" folder, public domain
#  (third_party/lzma). Separate from libn64bridge so the library screen never loads the core.
# -----------------------------------------------------------------------------
set(LZMA_DIR ${CMAKE_CURRENT_SOURCE_DIR}/third_party/lzma)
add_library(den7z SHARED
  den7z.cpp
  ${LZMA_DIR}/7zAlloc.c ${LZMA_DIR}/7zArcIn.c ${LZMA_DIR}/7zBuf.c ${LZMA_DIR}/7zBuf2.c
  ${LZMA_DIR}/7zCrc.c ${LZMA_DIR}/7zCrcOpt.c ${LZMA_DIR}/7zDec.c ${LZMA_DIR}/7zStream.c
  ${LZMA_DIR}/Bcj2.c ${LZMA_DIR}/Bra.c ${LZMA_DIR}/Bra86.c ${LZMA_DIR}/BraIA64.c
  ${LZMA_DIR}/CpuArch.c ${LZMA_DIR}/Delta.c ${LZMA_DIR}/Lzma2Dec.c ${LZMA_DIR}/LzmaDec.c
  ${LZMA_DIR}/Ppmd7.c ${LZMA_DIR}/Ppmd7Dec.c)
target_include_directories(den7z PRIVATE ${CMAKE_CURRENT_SOURCE_DIR} ${LZMA_DIR})
# PPMd is off by default in the SDK; 7-Zip can use it, so turn it on.
target_compile_definitions(den7z PRIVATE Z7_PPMD_SUPPORT)
target_compile_options(den7z PRIVATE -fvisibility=hidden -O2)
target_link_options(den7z PRIVATE "-Wl,-z,max-page-size=16384")

