cmake_minimum_required(VERSION 3.22.1)
if(CMAKE_SOURCE_DIR STREQUAL CMAKE_CURRENT_SOURCE_DIR)
    project(retros_classic_core LANGUAGES C CXX)
endif()
set(CORE_SOURCE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/upstream")
file(STRINGS "${CMAKE_CURRENT_SOURCE_DIR}/source-files.sha256" SOURCE_HASHES)
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${CMAKE_CURRENT_SOURCE_DIR}/source-files.sha256")
foreach(LINE IN LISTS SOURCE_HASHES)
    string(SUBSTRING "${LINE}" 0 64 EXPECTED)
    string(SUBSTRING "${LINE}" 66 -1 RELATIVE)
    set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${CMAKE_CURRENT_SOURCE_DIR}/${RELATIVE}")
    file(SHA256 "${CMAKE_CURRENT_SOURCE_DIR}/${RELATIVE}" ACTUAL)
    if(NOT ACTUAL STREQUAL EXPECTED)
        message(FATAL_ERROR "Pinned core input changed: ${RELATIVE}")
    endif()
endforeach()
include(sources.cmake)
add_library(retros_neogeo SHARED ${CORE_SOURCES})
set_target_properties(retros_neogeo PROPERTIES C_STANDARD 99 CXX_STANDARD 17 CXX_STANDARD_REQUIRED YES)
target_include_directories(retros_neogeo PRIVATE
    "${CORE_SOURCE_DIR}/deps"
    "${CORE_SOURCE_DIR}/deps/libretro-common/include"
    "${CORE_SOURCE_DIR}/deps/miniz"
    "${CORE_SOURCE_DIR}/deps/lzma/include"
    "${CORE_SOURCE_DIR}/deps/zstd/lib"
    "${CORE_SOURCE_DIR}/src"
    "${CORE_SOURCE_DIR}/libretro"
)
target_compile_definitions(retros_neogeo PRIVATE "__LIBRETRO__" "Z7_ST" "HAVE_ZLIB" "HAVE_7ZIP" "HAVE_DR_FLAC" "HAVE_FLAC" "HAVE_ZSTD" "ZSTD_DISABLE_ASM" "HAVE_CHDR" "GIT_VERSION=\" f91bfde\"")
target_compile_options(retros_neogeo PRIVATE "$<$<CONFIG:Debug>:-O2>")
target_link_libraries(retros_neogeo PRIVATE z m)
target_link_options(retros_neogeo PRIVATE "-Wl,--version-script=${CORE_SOURCE_DIR}/libretro/link.T" "-Wl,--no-undefined" "-Wl,-z,max-page-size=16384")
