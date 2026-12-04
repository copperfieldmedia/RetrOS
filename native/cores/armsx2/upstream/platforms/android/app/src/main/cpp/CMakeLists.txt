# ARMSX2 Android native build.
#
# This is a THIN entry point: it builds the single shared PCSX2 core that lives
# at the repository root (../../../../../../{common,pcsx2,3rdparty}) and layers
# the Android JNI shared library (emucore) plus Android-only dependencies
# (adrenotools) on top. The core is NO LONGER vendored under this directory.
#
# NOTE: This wiring is structurally correct but has NOT been compiled against a
# real Android NDK yet. Expect to iterate on include paths / 3rdparty sourcing
# (root 3rdparty vs the Android-vendored 3rdparty in this folder) via CI.

cmake_minimum_required(VERSION 3.16...3.25)

cmake_policy(SET CMP0069 NEW)
set(CMAKE_POLICY_DEFAULT_CMP0069 NEW)

project(ARMSX2Android C CXX)

# Absolute path to the repository root (the single source of truth for the core).
get_filename_component(ARMSX2_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/../../../../../.." ABSOLUTE)

# Use the Android-aware cmake modules vendored beside this entry point (copies of
# the known-good v7-clean modules: Pcsx2Utils has the ANDROID branch, BuildParameters
# cross-compiles to aarch64 + consumes the page-size arg, SearchForStuff sources the
# vendored 3rdparty instead of desktop find_package). The root cmake/ modules are
# desktop-only and FATAL on Android. Fold these back into root as a later unify pass.
set(CMAKE_MODULE_PATH "${CMAKE_CURRENT_SOURCE_DIR}/cmake")

# Android is a non-desktop frontend: no Qt UI.
set(ENABLE_QT_UI OFF CACHE BOOL "" FORCE)

# This build has libadrenotools (added below), so the custom Vulkan driver
# splice in VKLoader.cpp is compiled in. Other Android builds - the libretro
# core the buildbot makes - do not.
set(ARMSX2_USE_ADRENOTOOLS OFF CACHE BOOL "" FORCE)

# Same for the Oboe audio backend: SearchForStuff below adds the vendored
# 3rdparty/oboe, and this is the only build that has it.
set(ARMSX2_USE_OBOE OFF CACHE BOOL "" FORCE)

# This build vendors shaderc (3rdparty/shaderc) and links the `shaderc` target;
# pcsx2/CMakeLists.txt leaves Shaderc::shaderc_shared alone when it sees this.
#
# Belt-and-braces, not load-bearing: this build's SearchForStuff only calls
# find_package(Shaderc) in its "upstream desktop, not used by ARMSX2" branch, so
# Shaderc::shaderc_shared is never created here and the TARGET test over there
# already excludes us. It earns its keep the day this build's shaderc sourcing
# changes - which is the day the two copies could otherwise both be linked, and
# a duplicate-symbol pile is a poor way to find that out.
set(ARMSX2_USE_BUNDLED_SHADERC ON CACHE BOOL "" FORCE)

# The core's common/ and pcsx2/ CMakeLists guard on this sentinel (it is normally
# set by the desktop top-level CMakeLists.txt, which the Android build bypasses).
set(TOP_CMAKE_WAS_SOURCED TRUE)

# The core's common/ and pcsx2/ CMakeLists guard on this sentinel (it is normally
# set by the desktop top-level CMakeLists.txt, which the Android build bypasses).
set(TOP_CMAKE_WAS_SOURCED TRUE)

include(Pcsx2Utils)
check_no_parenthesis_in_path()
detect_operating_system()
detect_compiler()

include(BuildParameters)
include(SearchForStuff)

set(PCSX2_GIT_TAG "3.0.1")
set(PCSX2_GIT_REV "b97f4f1")
set(PCSX2_GIT_HASH "b97f4f1e499da20c6a4e979a9340c26929ea7685")
set(PCSX2_GIT_DATE "2026-12-02")
write_svnrev_h()

# Build the shared core from the repository root. Each add_subdirectory needs an
# explicit binary dir because the source dirs live outside this tree.
# NOTE: the individual 3rdparty libs are pulled in by SearchForStuff (above),
# relative to this cpp dir's vendored 3rdparty/. Root 3rdparty/ has no aggregate
# CMakeLists, so add_subdirectory'ing it would FATAL; do not re-add it here.
add_subdirectory("${ARMSX2_ROOT}/common"   "${CMAKE_BINARY_DIR}/common")
# Header-only libretro API definitions (INTERFACE target `libretro-headers`,
# not vendored under this dir's 3rdparty/): pcsx2's Vulkan GS source list
# includes VKLibretro.cpp unconditionally (runtime-gated outside the libretro
# frontend), and it needs libretro_vulkan.h. Must exist before pcsx2 below —
# CMake silently treats an unknown target name in target_link_libraries as a
# raw linker flag, so a missing definition surfaces only as a compile error.
add_subdirectory("${ARMSX2_ROOT}/3rdparty/libretro" "${CMAKE_BINARY_DIR}/3rdparty/libretro")
add_subdirectory("${ARMSX2_ROOT}/pcsx2"    "${CMAKE_BINARY_DIR}/pcsx2")

# RetrOS owns input, audio, save states and the Android game Surface.
target_compile_definitions(PCSX2_FLAGS INTERFACE ENABLE_LIBRETRO USE_GLES)
add_subdirectory("${ARMSX2_ROOT}/pcsx2-libretro" "${CMAKE_BINARY_DIR}/pcsx2-libretro")
target_include_directories(pcsx2-libretro PRIVATE "${ARMSX2_ROOT}/pcsx2")
target_include_directories(pcsx2-libretro PRIVATE "${ARMSX2_ROOT}/../adapter")
target_compile_definitions(pcsx2-libretro PRIVATE RETROS_ANDROID_SURFACE)
target_link_libraries(pcsx2-libretro PRIVATE log android EGL GLESv3)
target_link_libraries(pcsx2-libretro PRIVATE shaderc)
target_link_options(pcsx2-libretro PRIVATE "-Wl,--version-script=${ARMSX2_ROOT}/pcsx2-libretro/link.T")
