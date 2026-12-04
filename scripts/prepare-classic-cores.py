"""Generate explicit CMake inputs from the pinned upstream libretro make manifests.

Provisioning only: ordinary Gradle/CMake builds use the generated, hashed inputs
without downloading sources or evaluating upstream makefiles.
"""
from pathlib import Path
import hashlib,importlib.util,json,os,re,subprocess

ROOT=Path(__file__).resolve().parents[1]
package_spec=importlib.util.spec_from_file_location('source_package',ROOT/'scripts/package-corresponding-source.py')
package=importlib.util.module_from_spec(package_spec);package_spec.loader.exec_module(package)
SDK=Path(os.environ.get('ANDROID_HOME',Path.home()/'AppData/Local/Android/Sdk'))
MAKE=SDK/'ndk/28.2.13676358/prebuilt/windows-x86_64/bin/make.exe'
SPECS={
 'stella2023':dict(pin='ba52c43b9eda950eb0c0eec69cda9b17dee8c39b',url='https://github.com/libretro/stella2023',license='GPL-2.0-or-later',core='src',make='src/os/libretro/Makefile.common',target='retros_atari2600',link='src/os/libretro/link.T',definitions=['__LIB_RETRO__','HAVE_STRINGS_H','SOUND_SUPPORT']),
 'prosystem':dict(pin='8a88014287c7a01cd568067e5a557d0a2b2a051f',url='https://github.com/libretro/prosystem-libretro',license='GPL-2.0-or-later',core='core',make='Makefile.common',target='retros_atari7800',link='link.T',definitions=['__LIBRETRO__']),
 'beetle-ngp':dict(pin='a50d5ac288a81f2104ddf43195a4efdd15c72227',url='https://github.com/libretro/beetle-ngp-libretro',license='GPL-2.0-or-later',core='.',make='Makefile.common',target='retros_ngp',link='link.T',definitions=['MEDNAFEN_VERSION_NUMERIC=926','__LIBRETRO__','INLINE=inline','WANT_NGP_EMU','LOAD_FROM_MEMORY'],variables={'NEED_BLIP':'1','NEED_BPP':'16','FRONTEND_SUPPORTS_RGB565':'1'}),
 'geolith':dict(pin='f91bfdee1e821c4078cea68187f72d7ee0f59d1b',url='https://github.com/libretro/geolith-libretro',license='BSD-3-Clause',core='.',make='libretro/Makefile.common',target='retros_neogeo',link='libretro/link.T',definitions=['__LIBRETRO__','Z7_ST']),
}

for name,spec in SPECS.items():
 base=ROOT/'native/cores'/name;upstream=base/'upstream'
 actual=subprocess.check_output(['git','rev-parse','HEAD'],cwd=upstream,text=True).strip()
 if actual!=spec['pin']:raise RuntimeError('Unexpected source pin: '+name)
 make='CORE_DIR := '+spec['core']+'\nplatform := android\n'
 make+=''.join(k+' := '+v+'\n' for k,v in spec.get('variables',{}).items())
 make+='include '+spec['make']+'\n'
 for key in ['SOURCES_C','SOURCES_CXX','INCFLAGS','FLAGS']:make+='$(info '+key+'=$('+key+'))\n'
 make+='all: ;\n'
 output=subprocess.check_output([str(MAKE),'-s','-f','-'],input=make,cwd=upstream,text=True)
 values=dict(line.split('=',1) for line in output.splitlines() if '=' in line)
 sources=[]
 for value in (values['SOURCES_C']+' '+values['SOURCES_CXX']).split():
  path=(upstream/value).resolve();relative=path.relative_to(upstream).as_posix()
  if not path.is_file():raise RuntimeError('Missing source: '+str(path))
  sources.append(relative)
 includes=[]
 for value in values['INCFLAGS'].split():
  if value.startswith('-I'):includes.append((upstream/value[2:]).resolve().relative_to(upstream).as_posix())
 definitions=spec['definitions']+[flag[2:] for flag in values['FLAGS'].split() if flag.startswith('-D')]
 target=spec['target'];quoted=lambda value:'"'+value+'"'
 cmake='''cmake_minimum_required(VERSION 3.22.1)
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
'''
 cmake+=f'add_library({target} SHARED ${{CORE_SOURCES}})\n'
 cmake+=f'set_target_properties({target} PROPERTIES C_STANDARD 99 CXX_STANDARD 17 CXX_STANDARD_REQUIRED YES)\n'
 cmake+=f'target_include_directories({target} PRIVATE\n'+''.join('    '+quoted('${CORE_SOURCE_DIR}/'+p)+'\n' for p in dict.fromkeys(includes))+')\n'
 cmake+=f'target_compile_definitions({target} PRIVATE '+ ' '.join(quoted(v) for v in definitions)+' "GIT_VERSION=\\\" '+spec['pin'][:7]+'\\\"")\n'
 cmake+=f'target_compile_options({target} PRIVATE "$<$<CONFIG:Debug>:-O2>")\n'
 cmake+=f'target_link_libraries({target} PRIVATE z m)\n'
 cmake+=f'target_link_options({target} PRIVATE "-Wl,--version-script=${{CORE_SOURCE_DIR}}/{spec["link"]}" "-Wl,--no-undefined" "-Wl,-z,max-page-size=16384")\n'
 (base/'CMakeLists.txt').write_text(cmake,encoding='utf-8')
 (base/'sources.cmake').write_text('set(CORE_SOURCES\n'+''.join('    '+quoted('${CORE_SOURCE_DIR}/'+p)+'\n' for p in sources)+')\n',encoding='utf-8')
 (base/'provenance.json').write_text(json.dumps(dict(schemaVersion=1,id=name,commit=actual,upstream=spec['url'],license=spec['license'],auditedDate='2026-11-26',sourcePolicy='Pinned Git source with per-file SHA-256 inventory; no binaries downloaded.',build='CMake Android NDK r28c, arm64-v8a, API 26, 16 KB load-page alignment'),indent=2)+'\n',encoding='utf-8')
 paths=sorted(p for p in upstream.rglob('*') if p.is_file() and package.allowed_source(p.relative_to(ROOT).as_posix()))
 (base/'source-files.sha256').write_text(''.join(hashlib.sha256(p.read_bytes()).hexdigest()+'  '+p.relative_to(base).as_posix()+'\n' for p in paths),encoding='utf-8')
 print(name,len(sources),'compile units;',len(paths),'pinned source files')
