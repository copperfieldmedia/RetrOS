add_library(retros_dolphin SHARED dolphin_bridge.cpp options_export.cpp)
target_compile_features(retros_dolphin PRIVATE cxx_std_23)
target_compile_options(retros_dolphin PRIVATE -fexceptions)
target_compile_definitions(retros_dolphin PRIVATE RETROS_EMBEDDED=1)
target_link_libraries(retros_dolphin PRIVATE core uicommon inputcommon common zstd::zstd android log)
target_link_options(retros_dolphin PRIVATE "-Wl,--no-undefined" "-Wl,-z,max-page-size=16384"
    "-Wl,--version-script=${CMAKE_CURRENT_SOURCE_DIR}/link.T")
set_target_properties(retros_dolphin PROPERTIES LIBRARY_OUTPUT_DIRECTORY "${CMAKE_BINARY_DIR}/retros")
