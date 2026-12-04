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
add_library(retros_atari2600 SHARED ${CORE_SOURCES})
set_target_properties(retros_atari2600 PROPERTIES C_STANDARD 99 CXX_STANDARD 17 CXX_STANDARD_REQUIRED YES)
target_include_directories(retros_atari2600 PRIVATE
    "${CORE_SOURCE_DIR}/."
    "${CORE_SOURCE_DIR}/src"
    "${CORE_SOURCE_DIR}/src/os/libretro"
    "${CORE_SOURCE_DIR}/src/emucore"
    "${CORE_SOURCE_DIR}/src/emucore/tia"
    "${CORE_SOURCE_DIR}/src/common"
    "${CORE_SOURCE_DIR}/src/common/audio"
    "${CORE_SOURCE_DIR}/src/common/tv_filters"
    "${CORE_SOURCE_DIR}/src/common/repository/sqlite"
    "${CORE_SOURCE_DIR}/src/lib/json"
    "${CORE_SOURCE_DIR}/src/lib/httplib"
    "${CORE_SOURCE_DIR}/src/lib/sqlite"
)
target_compile_definitions(retros_atari2600 PRIVATE "__LIB_RETRO__" "HAVE_STRINGS_H" "SOUND_SUPPORT" "GIT_VERSION=\" ba52c43\"")
target_compile_options(retros_atari2600 PRIVATE "$<$<CONFIG:Debug>:-O2>")
target_link_libraries(retros_atari2600 PRIVATE z m)
target_link_options(retros_atari2600 PRIVATE "-Wl,--version-script=${CORE_SOURCE_DIR}/src/os/libretro/link.T" "-Wl,--no-undefined" "-Wl,-z,max-page-size=16384")
