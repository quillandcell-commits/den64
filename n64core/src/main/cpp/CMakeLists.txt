# =============================================================================
#  :n64core  -  Mupen64Plus-Next (libretro) + GLideN64, OpenGL ES 3.0
#
#  GPLv2 ISOLATION: this module contains ONLY upstream GPLv2 code, built
#  unmodified from a pinned source archive (third_party/*.tar.gz). It produces
#  one shared library, libmupen64plus_next_gles3.so, which the app's frontend
#  (:emubridge) loads at runtime with dlopen() through the plain libretro C API.
#
#  Why CMake instead of upstream's jni/Android.mk: upstream generates assembler
#  offset headers with awk/strings/tr, which do not exist on a Windows build
#  machine. gen_asm_defines.cmake does the same job in pure CMake.
# =============================================================================
cmake_minimum_required(VERSION 3.22.1)
project(n64core C CXX)

set(M64P_ARCHIVE_SHA "8623e490a877")
set(M64P_ARCHIVE "${CMAKE_CURRENT_SOURCE_DIR}/../../../third_party/mupen64plus-libretro-nx-${M64P_ARCHIVE_SHA}.tar.gz")
# Extracted inside this folder under a deliberately tiny name: Windows object-file paths
# (.cxx/<config>/<hash>/<abi>/CMakeFiles/<target>.dir/<source path>.o) must stay < 260 chars.
set(M64P_EXTRACT_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/x")
set(M64P "${M64P_EXTRACT_ROOT}/m64p")

# ---- 1. Unpack + patch the pinned upstream source once (delete the x/ folder to redo) (lock: Gradle configures ABIs in parallel)
# The stamp covers the archive AND the patch files, so adding or editing a patch re-extracts.
file(GLOB M64P_PATCHES "${CMAKE_CURRENT_SOURCE_DIR}/../../../patches/*.cmake")
list(SORT M64P_PATCHES)
set(_patch_sums "")
foreach(p IN LISTS M64P_PATCHES)
  file(SHA1 "${p}" _sum)
  string(APPEND _patch_sums "${_sum}")
endforeach()
string(SHA1 _patch_sums "${_patch_sums}")
set(M64P_ARCHIVE_SHA "${M64P_ARCHIVE_SHA}-p${_patch_sums}")
set(_stamp "")
if(EXISTS "${M64P_EXTRACT_ROOT}/.extracted")
  file(READ "${M64P_EXTRACT_ROOT}/.extracted" _stamp)
  string(STRIP "${_stamp}" _stamp)
endif()
if(NOT _stamp STREQUAL M64P_ARCHIVE_SHA)
  file(LOCK "${CMAKE_CURRENT_SOURCE_DIR}/.extract.lock" GUARD PROCESS TIMEOUT 600)
  set(_stamp "")
  if(EXISTS "${M64P_EXTRACT_ROOT}/.extracted")
    file(READ "${M64P_EXTRACT_ROOT}/.extracted" _stamp)
    string(STRIP "${_stamp}" _stamp)
  endif()
  if(NOT _stamp STREQUAL M64P_ARCHIVE_SHA)
    message(STATUS "n64core: extracting ${M64P_ARCHIVE}")
    file(REMOVE_RECURSE "${M64P_EXTRACT_ROOT}")
    file(ARCHIVE_EXTRACT INPUT "${M64P_ARCHIVE}" DESTINATION "${M64P_EXTRACT_ROOT}")
    # Small, documented fixes on top of upstream (see n64core/patches/*.cmake).
    foreach(p IN LISTS M64P_PATCHES)
      message(STATUS "n64core: applying ${p}")
      include(${p})
    endforeach()
    file(WRITE "${M64P_EXTRACT_ROOT}/.extracted" "${M64P_ARCHIVE_SHA}\n")
  endif()
  file(LOCK "${CMAKE_CURRENT_SOURCE_DIR}/.extract.lock" RELEASE)
endif()

include(${CMAKE_CURRENT_SOURCE_DIR}/core_sources.cmake)

# ---- 2. Configuration --------------------------------------------------------
option(N64CORE_HOST_TEST "Build for a desktop Linux host (CI/compile check only)" OFF)
option(N64CORE_WITH_LLE  "Include the cxd4 LLE RSP (needed only for angrylion)" OFF)

set(M64P_C_SOURCES   ${M64P_SOURCES_C})
set(M64P_CXX_SOURCES ${M64P_SOURCES_CXX})
set(M64P_ASM_SOURCES "")

set(M64P_DEFINES
  __LIBRETRO__ USE_FILE32API M64P_PLUGIN_API M64P_CORE_PROTOTYPES _ENDUSER_RELEASE
  SINC_LOWER_QUALITY MUPENPLUSAPI TXFILTER_LIB __VEC4_OPT EGL_EGLEXT_PROTOTYPES
  HAVE_POSIX_MEMALIGN=1 EGL HAVE_OPENGLES HAVE_OPENGLES3 GLES3 HAVE_THR_AL)

if(N64CORE_HOST_TEST)
  list(FILTER M64P_CXX_SOURCES EXCLUDE REGEX "GraphicBuffer|android_hardware_buffer")
  list(APPEND M64P_DEFINES OS_LINUX)
else()
  list(APPEND M64P_DEFINES ANDROID OS_ANDROID)
endif()

if(N64CORE_WITH_LLE)
  list(APPEND M64P_C_SOURCES ${M64P_LLE_C})
  list(APPEND M64P_CXX_SOURCES ${M64P_LLE_CXX})
  list(APPEND M64P_DEFINES HAVE_LLE)
endif()

# The new dynarec exists for arm64 (GAS asm). x86_64 builds (emulator images)
# use the cached interpreter: correct, just slower - fine for dev/testing.
set(M64P_DYNAREC OFF)
if(CMAKE_ANDROID_ARCH_ABI STREQUAL "arm64-v8a")
  set(M64P_DYNAREC ON)
  enable_language(ASM)
  list(APPEND M64P_C_SOURCES ${M64P_AARCH64_DYNAREC_C})
  list(APPEND M64P_ASM_SOURCES ${M64P_AARCH64_DYNAREC_ASM})
  list(APPEND M64P_DEFINES NEW_DYNAREC=4 DYNAREC)
else()
  list(APPEND M64P_DEFINES NO_ASM)   # interpreter-only build: no recompiler symbols
endif()

set(M64P_FLAGS -w -fno-strict-aliasing -fvisibility=default)
# The core is unusably slow at -O0, so always optimise it (even in Debug builds).
set(M64P_OPT -O2)

# ---- 3. asm_defines: offsets of C structs used by the dynarec assembly -------
set(ASM_DEFINES_DIR "${CMAKE_CURRENT_BINARY_DIR}/asm_defines")
file(MAKE_DIRECTORY "${ASM_DEFINES_DIR}")
if(M64P_DYNAREC)
  add_library(m64p_asm_defines OBJECT ${M64P}/mupen64plus-core/src/asm_defines/asm_defines.c)
  target_include_directories(m64p_asm_defines PRIVATE ${M64P_INCLUDE_DIRS})
  target_compile_definitions(m64p_asm_defines PRIVATE ${M64P_DEFINES})
  target_compile_options(m64p_asm_defines PRIVATE ${M64P_FLAGS} ${M64P_OPT} -std=gnu11)
  add_custom_command(
    OUTPUT "${ASM_DEFINES_DIR}/asm_defines_gas.h" "${ASM_DEFINES_DIR}/asm_defines_nasm.h"
    COMMAND ${CMAKE_COMMAND} -DOBJ=$<TARGET_OBJECTS:m64p_asm_defines> -DOUT_DIR=${ASM_DEFINES_DIR}
            -P ${CMAKE_CURRENT_SOURCE_DIR}/gen_asm_defines.cmake
    DEPENDS m64p_asm_defines $<TARGET_OBJECTS:m64p_asm_defines> ${CMAKE_CURRENT_SOURCE_DIR}/gen_asm_defines.cmake
    COMMENT "n64core: generating dynarec asm_defines headers"
    VERBATIM)
  add_custom_target(m64p_asm_defines_gen DEPENDS "${ASM_DEFINES_DIR}/asm_defines_gas.h")
endif()

# ---- 4. The core library -----------------------------------------------------
add_library(m64p SHARED ${M64P_C_SOURCES} ${M64P_CXX_SOURCES} ${M64P_ASM_SOURCES})
# Short target name (object paths), real library name for the app: libmupen64plus_next_gles3.so
set_target_properties(m64p PROPERTIES OUTPUT_NAME mupen64plus_next_gles3)
target_include_directories(m64p PRIVATE ${ASM_DEFINES_DIR} ${M64P_INCLUDE_DIRS})
target_compile_definitions(m64p PRIVATE ${M64P_DEFINES})
target_compile_options(m64p PRIVATE
  ${M64P_FLAGS} ${M64P_OPT}
  $<$<COMPILE_LANGUAGE:C>:-std=gnu11>
  $<$<COMPILE_LANGUAGE:CXX>:-std=gnu++11 -fexceptions>)
if(M64P_DYNAREC)
  add_dependencies(m64p m64p_asm_defines_gen)
  set_source_files_properties(${M64P_ASM_SOURCES} PROPERTIES
    OBJECT_DEPENDS "${ASM_DEFINES_DIR}/asm_defines_gas.h")
endif()

# Export only the retro_* API (upstream's version script). Passed as a path RELATIVE to the
# build dir: the project folder ("N64 Emulator") has a space, and a space inside
# -Wl,--version-script=... is fragile with lld on Windows. Relative paths never contain it.
# Ninja runs the link step from the top-level build dir (== this dir in the Android build).
file(RELATIVE_PATH M64P_LINK_T_REL "${CMAKE_BINARY_DIR}" "${M64P}/libretro/link.T")
if(M64P_LINK_T_REL MATCHES " ")
  message(FATAL_ERROR "link.T relative path still contains a space: ${M64P_LINK_T_REL}")
endif()
target_link_options(m64p PRIVATE
  "-Wl,--version-script=${M64P_LINK_T_REL}"
  "-Wl,--no-undefined")
set_property(TARGET m64p APPEND PROPERTY LINK_DEPENDS "${M64P}/libretro/link.T")

if(N64CORE_HOST_TEST)
  find_library(DL_LIB dl)
  find_package(Threads REQUIRED)
  # Host check links against a stub GLES/EGL so no GPU is needed.
  target_link_libraries(m64p PRIVATE n64_glstub Threads::Threads m ${DL_LIB})
else()
  target_link_libraries(m64p PRIVATE log EGL GLESv3 android)
  # 16 KB page-size compatible (required for Play on Android 15+ devices).
  target_link_options(m64p PRIVATE "-Wl,-z,max-page-size=16384")
endif()
