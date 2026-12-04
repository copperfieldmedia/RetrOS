# CPS-2-only MAME 0.174. Each target keeps the include paths and defines of its upstream library.
cmake_minimum_required(VERSION 3.22.1)
if(CMAKE_SOURCE_DIR STREQUAL CMAKE_CURRENT_SOURCE_DIR)
    project(retros_cps2_core LANGUAGES C CXX)
endif()
include(../verify-source.cmake)
retros_verify_source("${CMAKE_CURRENT_SOURCE_DIR}")
function(cps2_target target kind)
    add_library(${target} ${kind} ${ARGN})
    set_target_properties(${target} PROPERTIES CXX_STANDARD 14 CXX_EXTENSIONS ON C_STANDARD 99
        POSITION_INDEPENDENT_CODE ON)
    target_compile_options(${target} PRIVATE -O3 -fno-strict-aliasing
        -include "${CMAKE_CURRENT_SOURCE_DIR}/upstream/src/osd/retro/retroprefix.h")
    target_include_directories(${target} PRIVATE upstream/src/osd/retro/android-shim)
endfunction()
include(sources.cmake)
target_link_options(retros_cps2 PRIVATE "-Wl,--version-script=${CMAKE_CURRENT_SOURCE_DIR}/upstream/src/osd/retro/link.T"
    "-Wl,-z,max-page-size=16384")
