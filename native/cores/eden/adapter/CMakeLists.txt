add_library(retros_switch SHARED switch_bridge.cpp "${PROJECT_SOURCE_DIR}/src/android/app/src/main/jni/android_settings.cpp")
target_include_directories(retros_switch PRIVATE "${PROJECT_SOURCE_DIR}/src")
target_link_libraries(retros_switch PRIVATE audio_core common core input_common frontend_common video_core android EGL glad jnigraphics log GLESv2 camera2ndk ${FFmpeg_LIBRARIES} OpenSSL::SSL jacinth::jacinth adrenotools)
target_link_options(retros_switch PRIVATE "-Wl,-Bsymbolic" "-Wl,--no-undefined" "-Wl,-z,max-page-size=16384" "-Wl,--version-script=${CMAKE_CURRENT_SOURCE_DIR}/link.T")
set_target_properties(retros_switch PROPERTIES LIBRARY_OUTPUT_DIRECTORY "${CMAKE_BINARY_DIR}/retros")

add_executable(retros_switch_memory_probe EXCLUDE_FROM_ALL host_memory_probe.cpp)
target_include_directories(retros_switch_memory_probe PRIVATE "${PROJECT_SOURCE_DIR}/src")
target_link_libraries(retros_switch_memory_probe PRIVATE common android log)
