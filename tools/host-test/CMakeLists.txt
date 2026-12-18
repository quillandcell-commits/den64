# Desktop (Linux) smoke test: builds the core with the software renderer + LLE RSP and
# runs ROMs through emubridge's portable LibretroHost. Needs Khronos GLES3/EGL headers
# on the include path (-DKHR_INCLUDE=...) only to compile GLideN64; no GPU is used.
cmake_minimum_required(VERSION 3.22)
project(n64_host_test C CXX)
set(CMAKE_CXX_STANDARD 17)
set(KHR_INCLUDE "" CACHE PATH "Directory containing EGL/ GLES3/ KHR/ headers")
include_directories(BEFORE SYSTEM ${KHR_INCLUDE})
set(N64CORE_HOST_TEST ON CACHE BOOL "" FORCE)
set(N64CORE_WITH_LLE ON CACHE BOOL "" FORCE)
add_library(n64_glstub SHARED ${CMAKE_CURRENT_SOURCE_DIR}/glstub.c)
add_subdirectory(${CMAKE_CURRENT_SOURCE_DIR}/../../n64core/src/main/cpp core)
set(BRIDGE ${CMAKE_CURRENT_SOURCE_DIR}/../../emubridge/src/main/cpp)
add_executable(host_runner host_runner.cpp ${BRIDGE}/libretro_host.cpp ${BRIDGE}/core_options.cpp ${BRIDGE}/log.cpp)
target_include_directories(host_runner PRIVATE ${BRIDGE})
target_link_libraries(host_runner PRIVATE dl pthread)
add_dependencies(host_runner m64p)

# Audio drift-correction simulation (10 simulated minutes at ±0.3 % clock drift).
add_executable(drc_test drc_test.cpp)
target_include_directories(drc_test PRIVATE ${BRIDGE})
