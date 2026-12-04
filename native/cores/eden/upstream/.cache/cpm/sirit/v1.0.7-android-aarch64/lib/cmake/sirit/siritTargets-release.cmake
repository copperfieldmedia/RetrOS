#----------------------------------------------------------------
# Generated CMake target import file for configuration "Release".
#----------------------------------------------------------------

# Commands may need to know the format version.
set(CMAKE_IMPORT_FILE_VERSION 1)

# Import target "sirit::sirit" for configuration "Release"
set_property(TARGET sirit::sirit APPEND PROPERTY IMPORTED_CONFIGURATIONS RELEASE)
set_target_properties(sirit::sirit PROPERTIES
  IMPORTED_LOCATION_RELEASE "${_IMPORT_PREFIX}/lib/libsirit.so"
  IMPORTED_SONAME_RELEASE "libsirit.so"
  )

list(APPEND _cmake_import_check_targets sirit::sirit )
list(APPEND _cmake_import_check_files_for_sirit::sirit "${_IMPORT_PREFIX}/lib/libsirit.so" )

# Import target "sirit::sirit-static" for configuration "Release"
set_property(TARGET sirit::sirit-static APPEND PROPERTY IMPORTED_CONFIGURATIONS RELEASE)
set_target_properties(sirit::sirit-static PROPERTIES
  IMPORTED_LINK_INTERFACE_LANGUAGES_RELEASE "CXX"
  IMPORTED_LOCATION_RELEASE "${_IMPORT_PREFIX}/lib/libsirit.a"
  )

list(APPEND _cmake_import_check_targets sirit::sirit-static )
list(APPEND _cmake_import_check_files_for_sirit::sirit-static "${_IMPORT_PREFIX}/lib/libsirit.a" )

# Commands beyond this point should not need to know the version.
set(CMAKE_IMPORT_FILE_VERSION)
