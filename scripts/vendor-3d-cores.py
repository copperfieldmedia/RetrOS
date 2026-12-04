"""Import the reviewed source pins and generate a portable N64 CMake source list.

Run after cloning these exact revisions into artifacts/core-sources. No prebuilt
emulator binary is imported; all APK libraries are built from inventoried source.
"""
from pathlib import Path
import hashlib
import json
import shlex
import subprocess
import tarfile

ROOT=Path(__file__).resolve().parents[1]
PINS={
    'mupen64plus-next':('8623e490a8773fcb6c10f424cebbdb0ac44e88ea','3.0','https://github.com/libretro/mupen64plus-libretro-nx','GPL-2.0-or-later'),
    'swanstation':('631f0fb31b809e0f889d7c551fe695788e39c1d3','1.0.0','https://github.com/libretro/swanstation','GPL-3.0-or-later'),
}

def vendor(name):
    pin,version,url,license=PINS[name]
    source=ROOT/'artifacts/core-sources'/name
    actual=subprocess.check_output(['git','-C',str(source),'rev-parse','HEAD'],text=True).strip()
    assert actual==pin,(name,actual)
    dest=ROOT/'native/cores'/name;dest.mkdir(parents=True,exist_ok=True)
    upstream=dest/'upstream'
    if upstream.exists():raise RuntimeError(f'{upstream} already exists; do not overwrite reviewed modifications')
    archive=ROOT/'artifacts/core-sources'/(name+'-source.tar')
    subprocess.run(['git','-C',str(source),'archive','--format=tar','--output',str(archive),pin],check=True)
    with tarfile.open(archive) as tar:tar.extractall(upstream,filter='data')
    provenance={'schemaVersion':1,'id':name,'version':version,'commit':pin,'upstream':url,'license':license,
      'sourceArchive':{'method':'git archive --format=tar '+pin,'sha256':hashlib.sha256(archive.read_bytes()).hexdigest()},
      'sourceModifications':[],'buildAdapter':'RetrOS CMake, ARM64, built from source',
      'auditedDate':'2026-11-26','testedDevices':[]}
    (dest/'provenance.json').write_text(json.dumps(provenance,indent=2)+'\n',encoding='utf-8')
    return source,dest,upstream

def inventory(dest):
    files=sorted(p for p in (dest/'upstream').rglob('*') if p.is_file())
    (dest/'source-files.sha256').write_text(''.join(hashlib.sha256(p.read_bytes()).hexdigest()+'  '+p.relative_to(dest).as_posix()+'\n' for p in files),encoding='utf-8')
    print(dest.name,len(files),'source files')

def n64(source,dest,upstream):
    commands=json.loads((source/'libretro/jni/compile_commands.json').read_text())
    flags=shlex.split(commands[0]['command'])
    files=sorted({(Path(c['directory'])/c['file']).resolve().relative_to(source).as_posix() for c in commands})
    defines=list(dict.fromkeys(t[2:] for t in flags if t.startswith('-D') and not t.startswith(('-D_FORTIFY_SOURCE','-DNDEBUG','-DGIT_VERSION','-DANDROID'))))
    includes=[]
    for t in flags:
        if not t.startswith('-I'):continue
        path=(Path(commands[0]['directory'])/t[2:]).resolve()
        if '/obj/' in path.as_posix():continue
        relative=path.relative_to(source).as_posix()
        includes.append('"${MUPEN_SOURCE}/'+relative+'"')
    offset='mupen64plus-core/src/asm_defines/asm_defines.c'
    cmake='''cmake_minimum_required(VERSION 3.22.1)
if(CMAKE_SOURCE_DIR STREQUAL CMAKE_CURRENT_SOURCE_DIR)
    project(retros_n64_core LANGUAGES C CXX ASM)
else()
    enable_language(ASM)
endif()
include("${CMAKE_CURRENT_LIST_DIR}/../verify-source.cmake")
retros_verify_source("${CMAKE_CURRENT_SOURCE_DIR}")
set(MUPEN_SOURCE "${CMAKE_CURRENT_SOURCE_DIR}/upstream")
set(MUPEN_INCLUDES
    ${CMAKE_CURRENT_BINARY_DIR}/asm-defines
'''+''.join('    '+p+'\n' for p in dict.fromkeys(includes))+')\nset(MUPEN_DEFINES\n'+''.join('    '+d+'\n' for d in defines)+''')
add_library(retros_n64_offsets OBJECT "${MUPEN_SOURCE}/'''+offset+'''")
set_target_properties(retros_n64_offsets PROPERTIES POSITION_INDEPENDENT_CODE ON C_STANDARD 11)
target_include_directories(retros_n64_offsets PRIVATE ${MUPEN_INCLUDES})
target_compile_definitions(retros_n64_offsets PRIVATE ${MUPEN_DEFINES})
target_compile_options(retros_n64_offsets PRIVATE -fno-lto)
add_custom_command(OUTPUT "${CMAKE_CURRENT_BINARY_DIR}/asm-defines/asm_defines_gas.h"
    COMMAND ${CMAKE_COMMAND} "-DINPUT=$<TARGET_OBJECTS:retros_n64_offsets>"
        "-DOUTPUT=${CMAKE_CURRENT_BINARY_DIR}/asm-defines/asm_defines_gas.h"
        -P "${CMAKE_CURRENT_SOURCE_DIR}/generate-offsets.cmake"
    DEPENDS retros_n64_offsets $<TARGET_OBJECTS:retros_n64_offsets> "${CMAKE_CURRENT_SOURCE_DIR}/generate-offsets.cmake"
    VERBATIM)
add_custom_target(retros_n64_asm DEPENDS "${CMAKE_CURRENT_BINARY_DIR}/asm-defines/asm_defines_gas.h")
add_library(retros_n64 SHARED
'''+''.join('    "${MUPEN_SOURCE}/'+f+'"\n' for f in files if f!=offset)+''')
add_dependencies(retros_n64 retros_n64_asm)
target_include_directories(retros_n64 PRIVATE ${MUPEN_INCLUDES})
target_compile_definitions(retros_n64 PRIVATE ${MUPEN_DEFINES} GIT_VERSION=" 8623e49")
set_target_properties(retros_n64 PROPERTIES C_STANDARD 11 CXX_STANDARD 11 CXX_EXTENSIONS ON)
target_compile_options(retros_n64 PRIVATE -O2 -fno-strict-aliasing)
target_link_libraries(retros_n64 PRIVATE log EGL GLESv3 m)
target_link_options(retros_n64 PRIVATE "-Wl,--version-script=${MUPEN_SOURCE}/libretro/link.T" "-Wl,--no-undefined" "-Wl,-z,max-page-size=16384")
set_property(TARGET retros_n64 APPEND PROPERTY LINK_DEPENDS "${MUPEN_SOURCE}/libretro/link.T")
'''
    (dest/'CMakeLists.txt').write_text(cmake,encoding='utf-8')
    (dest/'generate-offsets.cmake').write_text('''file(STRINGS "${INPUT}" OFFSETS REGEX "@ASM_DEFINE offsetof_struct_[a-zA-Z_0-9]+ 0x[0-9a-fA-F]+")
set(HEADER "// Generated from the target ABI's compiled structures. Do not edit.\\n")
set(COUNT 0)
foreach(LINE IN LISTS OFFSETS)
    if(LINE MATCHES "@ASM_DEFINE (offsetof_struct_[a-zA-Z_0-9]+) (0x[0-9a-fA-F]+)")
        string(APPEND HEADER "#define ${CMAKE_MATCH_1} (${CMAKE_MATCH_2})\\n")
        math(EXPR COUNT "${COUNT} + 1")
    endif()
endforeach()
if(COUNT LESS 10)
    message(FATAL_ERROR "N64 structure offsets could not be generated for this target")
endif()
get_filename_component(DIR "${OUTPUT}" DIRECTORY)
file(MAKE_DIRECTORY "${DIR}")
file(WRITE "${OUTPUT}" "${HEADER}")
''',encoding='utf-8')

def swan(source,dest,upstream):
    root=upstream/'CMakeLists.txt';text=root.read_text()
    text=text.replace('${CMAKE_SOURCE_DIR}/CMakeModules/','${CMAKE_CURRENT_SOURCE_DIR}/CMakeModules/')
    text=text.replace('string(TIMESTAMP BUILD_TIMESTAMP UTC)','set(GIT_VERSION "631f0fb")\nset(GIT_HASH "631f0fb")\nset(BUILD_TIMESTAMP "2026-11-26")')
    text=text.replace('"${CMAKE_CURRENT_SOURCE_DIR}/src/libretro/version.h" @ONLY','"${CMAKE_CURRENT_BINARY_DIR}/generated/version.h" @ONLY)\ninclude_directories("${CMAKE_CURRENT_BINARY_DIR}/generated"')
    root.write_text(text,encoding='utf-8')
    chdr=upstream/'dep/libchdr/CMakeLists.txt'
    chdr.write_text(chdr.read_text().replace('add_subdirectory(tests)','if(NOT ANDROID)\n  add_subdirectory(tests)\nendif()'),encoding='utf-8')
    provenance=json.loads((dest/'provenance.json').read_text())
    provenance['sourceModifications']=['CMake modules are relative to the subproject; deterministic version header generated in the build directory.','Disable libchdr command-line benchmarks on Android; AGP otherwise tries to package them as native targets.']
    (dest/'provenance.json').write_text(json.dumps(provenance,indent=2)+'\n',encoding='utf-8')
    (dest/'CMakeLists.txt').write_text('''cmake_minimum_required(VERSION 3.22.1)
if(CMAKE_SOURCE_DIR STREQUAL CMAKE_CURRENT_SOURCE_DIR)
    project(retros_ps1_core LANGUAGES C CXX)
endif()
include("${CMAKE_CURRENT_LIST_DIR}/../verify-source.cmake")
retros_verify_source("${CMAKE_CURRENT_SOURCE_DIR}")
add_subdirectory(upstream)
set_target_properties(swanstation_libretro PROPERTIES PREFIX "lib" OUTPUT_NAME "retros_ps1"
    LIBRARY_OUTPUT_DIRECTORY "${CMAKE_LIBRARY_OUTPUT_DIRECTORY}")
target_link_options(swanstation_libretro PRIVATE "-Wl,--version-script=${CMAKE_CURRENT_SOURCE_DIR}/upstream/link.T" "-Wl,--no-undefined" "-Wl,-z,max-page-size=16384")
''',encoding='utf-8')

if __name__=='__main__':
    for name in PINS:
        source,dest,upstream=vendor(name)
        (n64 if name=='mupen64plus-next' else swan)(source,dest,upstream)
        inventory(dest)
        import runpy
        runpy.run_path(str(ROOT/'scripts/protect-vendored-source.py'))['protect'](dest)
        runpy.run_path(str(ROOT/'scripts/trim-vendored-binaries.py'))['trim'](name)
        runpy.run_path(str(ROOT/'scripts/collect-3d-notices.py'))['collect'](name)
