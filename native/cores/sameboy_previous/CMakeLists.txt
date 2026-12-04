cmake_minimum_required(VERSION 3.22.1)

# This directory can be built independently or added to the Android JNI host.
if(CMAKE_SOURCE_DIR STREQUAL CMAKE_CURRENT_SOURCE_DIR)
    project(retros_sameboy_previous_core LANGUAGES C)
endif()

set(SAMEBOY_SOURCE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/upstream")
set(SAMEBOY_GENERATED_DIR "${CMAKE_CURRENT_BINARY_DIR}/generated")
file(MAKE_DIRECTORY "${SAMEBOY_GENERATED_DIR}")
file(READ "${CMAKE_CURRENT_SOURCE_DIR}/provenance.json" SAMEBOY_PROVENANCE)
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS
    "${CMAKE_CURRENT_SOURCE_DIR}/provenance.json"
    "${CMAKE_CURRENT_SOURCE_DIR}/source-files.sha256")

# Check immutable source inputs as well as the published bootstrap assets.
file(STRINGS "${CMAKE_CURRENT_SOURCE_DIR}/source-files.sha256" SAMEBOY_SOURCE_HASHES)
foreach(SOURCE_HASH_LINE IN LISTS SAMEBOY_SOURCE_HASHES)
    string(SUBSTRING "${SOURCE_HASH_LINE}" 0 64 EXPECTED_HASH)
    string(SUBSTRING "${SOURCE_HASH_LINE}" 66 -1 SOURCE_RELATIVE)
    file(SHA256 "${CMAKE_CURRENT_SOURCE_DIR}/${SOURCE_RELATIVE}" ACTUAL_HASH)
    set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${CMAKE_CURRENT_SOURCE_DIR}/${SOURCE_RELATIVE}")
    if(NOT ACTUAL_HASH STREQUAL EXPECTED_HASH)
        message(FATAL_ERROR "SameBoy audited source changed: ${SOURCE_RELATIVE}")
    endif()
endforeach()

set(SAMEBOY_BOOT_SOURCES)
foreach(INDEX RANGE 0 6)
    string(JSON BOOT_FILE GET "${SAMEBOY_PROVENANCE}" bootstraps ${INDEX} file)
    string(JSON EXPECTED_HASH GET "${SAMEBOY_PROVENANCE}" bootstraps ${INDEX} sha256)
    set(BOOT_PATH "${CMAKE_CURRENT_SOURCE_DIR}/bootroms/${BOOT_FILE}")
    set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${BOOT_PATH}")
    file(SHA256 "${BOOT_PATH}" ACTUAL_HASH)
    if(NOT ACTUAL_HASH STREQUAL EXPECTED_HASH)
        message(FATAL_ERROR "SameBoy bootstrap hash mismatch: ${BOOT_FILE}")
    endif()
    get_filename_component(BOOT_SYMBOL "${BOOT_FILE}" NAME_WE)
    file(READ "${BOOT_PATH}" BOOT_HEX HEX)
    string(REGEX REPLACE "(..)" "0x\\1," BOOT_BYTES "${BOOT_HEX}")
    set(BOOT_C "${SAMEBOY_GENERATED_DIR}/${BOOT_SYMBOL}.c")
    file(WRITE "${BOOT_C}" "/* Generated from the audited SameBoy ${BOOT_FILE}; MIT. */\nconst unsigned char ${BOOT_SYMBOL}[] = {${BOOT_BYTES}};\nconst unsigned ${BOOT_SYMBOL}_length = sizeof(${BOOT_SYMBOL});\n")
    list(APPEND SAMEBOY_BOOT_SOURCES "${BOOT_C}")
endforeach()

# Mirrors upstream libretro/Makefile.common. Do not compile SDL, Apple or debugger frontends.
set(SAMEBOY_CORE_FILES gb sgb apu memory mbc timing display camera sm83_cpu joypad save_state random rumble)
set(SAMEBOY_CORE_SOURCES)
foreach(CORE_FILE IN LISTS SAMEBOY_CORE_FILES)
    list(APPEND SAMEBOY_CORE_SOURCES "${SAMEBOY_SOURCE_DIR}/Core/${CORE_FILE}.c")
endforeach()

add_library(retros_sameboy_previous SHARED
    ${SAMEBOY_CORE_SOURCES}
    "${SAMEBOY_SOURCE_DIR}/libretro/libretro.c"
    ${SAMEBOY_BOOT_SOURCES})
set_target_properties(retros_sameboy_previous PROPERTIES C_STANDARD 11 C_STANDARD_REQUIRED YES C_EXTENSIONS YES)
target_include_directories(retros_sameboy_previous PRIVATE "${SAMEBOY_SOURCE_DIR}")
target_compile_definitions(retros_sameboy_previous PRIVATE
    INLINE=inline __LIBRETRO__ GB_INTERNAL
    GB_DISABLE_TIMEKEEPING GB_DISABLE_REWIND GB_DISABLE_DEBUGGER GB_DISABLE_CHEATS
    GB_VERSION="1.0.4" GB_COPYRIGHT_YEAR="2026" "GIT_VERSION=\" 98da08c\"")
target_compile_options(retros_sameboy_previous PRIVATE -Wno-multichar)
target_link_libraries(retros_sameboy_previous PRIVATE m)
if(ANDROID)
    target_compile_definitions(retros_sameboy_previous PRIVATE ANDROID)
endif()
if(UNIX OR ANDROID)
    target_link_options(retros_sameboy_previous PRIVATE "-Wl,--version-script=${SAMEBOY_SOURCE_DIR}/libretro/link.T" "-Wl,--no-undefined")
    set_property(TARGET retros_sameboy_previous APPEND PROPERTY LINK_DEPENDS "${SAMEBOY_SOURCE_DIR}/libretro/link.T")
endif()
