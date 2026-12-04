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
add_library(retros_ngp SHARED ${CORE_SOURCES})
set_target_properties(retros_ngp PROPERTIES C_STANDARD 99 CXX_STANDARD 17 CXX_STANDARD_REQUIRED YES)
target_include_directories(retros_ngp PRIVATE
    "${CORE_SOURCE_DIR}/."
    "${CORE_SOURCE_DIR}/mednafen"
    "${CORE_SOURCE_DIR}/mednafen/include"
    "${CORE_SOURCE_DIR}/mednafen/intl"
    "${CORE_SOURCE_DIR}/mednafen/hw_sound"
    "${CORE_SOURCE_DIR}/mednafen/hw_cpu"
    "${CORE_SOURCE_DIR}/mednafen/hw_misc"
    "${CORE_SOURCE_DIR}/libretro-common/include"
)
target_compile_definitions(retros_ngp PRIVATE "MEDNAFEN_VERSION_NUMERIC=926" "__LIBRETRO__" "INLINE=inline" "WANT_NGP_EMU" "LOAD_FROM_MEMORY" "WANT_16BPP" "FRONTEND_SUPPORTS_RGB565" "GIT_VERSION=\" a50d5ac\"")
target_compile_options(retros_ngp PRIVATE "$<$<CONFIG:Debug>:-O2>")
target_link_libraries(retros_ngp PRIVATE z m)
target_link_options(retros_ngp PRIVATE "-Wl,--version-script=${CORE_SOURCE_DIR}/link.T" "-Wl,--no-undefined" "-Wl,-z,max-page-size=16384")
