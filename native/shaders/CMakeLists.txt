# Reuse the audited Khronos sources and notices already shipped with Dolphin.
# Keep the compiler in a separate DSO so games with shaders off never load it.
set(khronos "${CMAKE_CURRENT_SOURCE_DIR}/../cores/dolphin/upstream/Externals")
set(cross "${khronos}/spirv_cross/SPIRV-Cross")
set(BUILD_EXTERNAL OFF)
set(BUILD_SHARED_LIBS OFF)
set(GLSLANG_TESTS OFF)
set(GLSLANG_ENABLE_INSTALL OFF)
set(ENABLE_GLSLANG_BINARIES OFF)
set(ENABLE_HLSL OFF)
set(ENABLE_PCH OFF)
set(ENABLE_OPT OFF)
set(CMAKE_POLICY_DEFAULT_CMP0077 NEW)
add_subdirectory("${khronos}/glslang/glslang" compiler EXCLUDE_FROM_ALL)
add_library(retros_slang SHARED slang.cpp
    "${cross}/spirv_cross.cpp" "${cross}/spirv_parser.cpp" "${cross}/spirv_cross_parsed_ir.cpp"
    "${cross}/spirv_cfg.cpp" "${cross}/spirv_glsl.cpp")
target_include_directories(retros_slang PRIVATE "${cross}")
target_link_libraries(retros_slang PRIVATE glslang glslang-default-resource-limits)
set_target_properties(retros_slang PROPERTIES CXX_VISIBILITY_PRESET hidden VISIBILITY_INLINES_HIDDEN ON)
target_link_options(retros_slang PRIVATE -Wl,--exclude-libs,ALL -Wl,-z,max-page-size=16384)
