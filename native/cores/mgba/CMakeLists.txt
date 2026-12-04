cmake_minimum_required(VERSION 3.22.1)
if(CMAKE_SOURCE_DIR STREQUAL CMAKE_CURRENT_SOURCE_DIR)
    project(retros_mgba_core LANGUAGES C)
endif()

set(MGBA_SOURCE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/upstream")
file(STRINGS "${CMAKE_CURRENT_SOURCE_DIR}/source-files.sha256" MGBA_HASHES)
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${CMAKE_CURRENT_SOURCE_DIR}/source-files.sha256")
foreach(HASH_LINE IN LISTS MGBA_HASHES)
    string(SUBSTRING "${HASH_LINE}" 0 64 EXPECTED_HASH)
    string(SUBSTRING "${HASH_LINE}" 66 -1 SOURCE_RELATIVE)
    file(SHA256 "${CMAKE_CURRENT_SOURCE_DIR}/${SOURCE_RELATIVE}" ACTUAL_HASH)
    if(NOT ACTUAL_HASH STREQUAL EXPECTED_HASH)
        message(FATAL_ERROR "mGBA audited source changed: ${SOURCE_RELATIVE}")
    endif()
    set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${CMAKE_CURRENT_SOURCE_DIR}/${SOURCE_RELATIVE}")
endforeach()

# Reuse the pinned upstream source lists without enabling desktop frontends or
# optional media/archive/scripting dependencies. This target intentionally exposes GBA only.
list(APPEND CMAKE_MODULE_PATH "${MGBA_SOURCE_DIR}/src/platform/cmake")
set(OS_SRC "${MGBA_SOURCE_DIR}/src/platform/posix/memory.c")
set(ENABLE_SCRIPTING OFF)
set(USE_LUA OFF)
foreach(PART arm core gba util)
    add_subdirectory("${MGBA_SOURCE_DIR}/src/${PART}" "source-lists/${PART}")
endforeach()

include(FindFunction)
set(FUNCTION_DEFINES)
foreach(FUNCTION_NAME strdup strlcpy strndup vasprintf freelocale newlocale setlocale uselocale futimens futimes localtime_r)
    find_function(${FUNCTION_NAME})
endforeach()
if(HAVE_FREELOCALE AND HAVE_NEWLOCALE)
    list(APPEND FUNCTION_DEFINES HAVE_LOCALE)
endif()
if(ANDROID)
    list(APPEND FUNCTION_DEFINES HAVE_STRTOF_L)
endif()

set(GIT_COMMIT "26b7884bc25a5933960f3cdcd98bac1ae14d42e2")
set(GIT_COMMIT_SHORT "26b7884")
set(GIT_BRANCH "0.10.5")
set(GIT_REV -1)
set(BINARY_NAME "mgba")
set(PROJECT_NAME "mGBA")
set(VERSION_STRING "0.10.5")
configure_file("${MGBA_SOURCE_DIR}/src/core/version.c.in" "${CMAKE_CURRENT_BINARY_DIR}/version.c")

add_library(retros_mgba SHARED
    ${ARM_SRC} ${CORE_SRC} ${GBA_SRC} ${UTIL_SRC} ${OS_SRC}
    "${CMAKE_CURRENT_BINARY_DIR}/version.c"
    "${MGBA_SOURCE_DIR}/src/util/vfs/vfs-mem.c"
    "${MGBA_SOURCE_DIR}/src/util/vfs/vfs-fifo.c"
    "${MGBA_SOURCE_DIR}/src/util/vfs/vfs-fd.c"
    "${MGBA_SOURCE_DIR}/src/util/vfs/vfs-dirent.c"
    "${MGBA_SOURCE_DIR}/src/third-party/inih/ini.c"
    "${MGBA_SOURCE_DIR}/src/third-party/blip_buf/blip_buf.c"
    "${MGBA_SOURCE_DIR}/src/platform/libretro/libretro.c")
set_target_properties(retros_mgba PROPERTIES C_STANDARD 11 C_STANDARD_REQUIRED YES C_EXTENSIONS YES)
target_include_directories(retros_mgba PRIVATE "${MGBA_SOURCE_DIR}/include" "${MGBA_SOURCE_DIR}/src")
target_compile_definitions(retros_mgba PRIVATE
    __LIBRETRO__ M_CORE_GBA COLOR_16_BIT COLOR_5_6_5 DISABLE_THREADING MGBA_STANDALONE
    MINIMAL_CORE=2 ${FUNCTION_DEFINES})
target_compile_options(retros_mgba PRIVATE -Wall -Wextra -Wno-missing-field-initializers -Werror=implicit-function-declaration)
target_link_libraries(retros_mgba PRIVATE m)
target_link_options(retros_mgba PRIVATE "-Wl,--version-script=${CMAKE_CURRENT_SOURCE_DIR}/link.T" "-Wl,--no-undefined")
set_property(TARGET retros_mgba APPEND PROPERTY LINK_DEPENDS "${CMAKE_CURRENT_SOURCE_DIR}/link.T")
