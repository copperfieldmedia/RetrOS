"""Import pinned PSP, Dreamcast and DS engines and their initialized source dependencies.

Run only against reviewed local upstream checkouts. Application builds never download cores.
"""
from pathlib import Path, PurePosixPath
import hashlib, json, subprocess, tarfile, runpy, shutil

ROOT = Path(__file__).resolve().parents[1]
SOURCES = ROOT / 'artifacts/source-downloads'
PINS = {
    'ppsspp': ('96a3b9134c58dc2760afe3b9f7fe12bd8efe0580', 'https://github.com/hrydgard/ppsspp', 'GPL-2.0-or-later'),
    'flycast': ('12a7f18b81c0c7dc2e52c29b6615c7fe0d496ee5', 'https://github.com/flyinghead/flycast', 'GPL-2.0-or-later'),
    'melonds-ds': ('f394adbacb5722ee97c1b37c8064da9a25818310', 'https://github.com/JesseTG/melonds-ds', 'GPL-3.0-or-later'),
}

def git(source, *args):
    return subprocess.check_output(['git','-C',str(source),*args], text=True, encoding='utf-8').strip()

def archive(source, target, pin):
    assert git(source, 'rev-parse', 'HEAD') == pin
    tarpath = ROOT/'artifacts/native-next'/('source-'+pin+'.tar')
    subprocess.run(['git','-C',str(source),'archive','--format=tar','--output',str(tarpath),'HEAD'],check=True)
    target.mkdir(parents=True,exist_ok=True)
    with tarfile.open(tarpath) as tar:
        links=[]
        for member in tar.getmembers():
            relative=PurePosixPath(member.name)
            assert not relative.is_absolute() and '..' not in relative.parts and '\\' not in member.name and ':' not in member.name
            destination=target.joinpath(*relative.parts)
            assert destination.resolve().is_relative_to(target.resolve())
            if member.isdir(): destination.mkdir(parents=True,exist_ok=True)
            elif member.isfile():
                destination.parent.mkdir(parents=True,exist_ok=True)
                with tar.extractfile(member) as src:
                    data=src.read()
                    if destination.exists():
                        assert destination.read_bytes()==data, 'Existing vendor source was modified: '+str(destination)
                    else: destination.write_bytes(data)
            elif member.issym(): links.append((destination,member.linkname))
            else: raise ValueError('Unsupported source archive member: '+member.name)
        while links:
            pending=[]
            for destination,link in links:
                resolved=(destination.parent/link).resolve()
                if pin=='4ac9952e6a5b3e0846003cb156b4a664178b7549' and destination.relative_to(target).as_posix() in {
                    'samples/tuningfork/prototest/proto/eng_tuningfork.proto','samples/tuningfork/prototest/proto/tuningfork.proto',
                    'samples/tuningfork/prototest/proto/tuningfork_clearcut_log.proto','test/tuningfork/unity_version.script','test/tuningfork/version.script'}:
                    continue
                if not resolved.is_relative_to(target.resolve()) and pin=='4ac9952e6a5b3e0846003cb156b4a664178b7549':
                    assert destination.relative_to(target).as_posix() in {
                        'games-performance-tuner/proto/descriptor.proto',
                        'games-performance-tuner/tools/validation/gradle',
                        'games-performance-tuner/tools/validation/src/test/resources/protoc',
                        'include/third_party/nanopb'}
                    # Unused GameSDK developer-workspace links; never follow them outside the archive.
                    continue
                assert resolved.is_relative_to(target.resolve())
                if resolved.is_file(): shutil.copyfile(resolved,destination)
                elif resolved.is_dir(): shutil.copytree(resolved,destination,dirs_exist_ok=True)
                else: pending.append((destination,link))
            assert len(pending)<len(links), 'Unresolved source archive links'
            links=pending
    return hashlib.sha256(tarpath.read_bytes()).hexdigest()

def patch(path, old, new):
    text=path.read_text(encoding='utf-8'); assert old in text,path
    path.write_text(text.replace(old,new),encoding='utf-8')

def inventory(base):
    (base/'source-files.sha256').write_text(''.join(hashlib.sha256(p.read_bytes()).hexdigest()+'  '+p.relative_to(base).as_posix()+'\n' for p in sorted((base/'upstream').rglob('*')) if p.is_file()),encoding='utf-8')

def main():
    for name,(pin,url,license) in PINS.items():
        base=ROOT/'native/cores'/name; upstream=base/'upstream'; source=SOURCES/name
        if (base/'provenance.json').exists():
            print('Retained already inventoried core:',name,flush=True)
            continue
        sourcehash=archive(source,upstream,pin); deps=[]
        for line in git(source,'submodule','status','--recursive').splitlines():
            if line.startswith('-'): continue
            fields=line.strip().lstrip('+').split(); commit,path=fields[:2]
            deps.append(dict(path=path,commit=commit,archiveSha256=archive(source/path,upstream/path,commit)))
        modifications=['Materialize internal source symlinks. Omit nine broken legacy GameSDK sample/developer-workspace links; the libretro build does not use them.'] if name=='flycast' else ['Materialize internal source symlinks for Windows builds.']
        if name=='ppsspp':
            patch(upstream/'git-version.cmake','set(GIT_VERSION "unknown")','set(GIT_VERSION "96a3b91")')
            # The host provides EGL/GLES, never Vulkan. Avoid probing a second driver during init.
            patch(upstream/'Common/GPU/Vulkan/VulkanLoader.cpp','bool VulkanMayBeAvailable() {','bool VulkanMayBeAvailable() {\n\t// RetrOS provides GLES only; probing the unrelated Vulkan driver can crash on stock firmware.\n\treturn false;')
            (upstream/'libretro/retros-exports.map').write_text('{\n  global: retro_*;\n  local: *;\n};\n',encoding='utf-8')
            with (upstream/'CMakeLists.txt').open('a',encoding='utf-8') as f:
                f.write('\nset_target_properties(ppsspp_libretro PROPERTIES PREFIX "lib" OUTPUT_NAME "retros_psp" SUFFIX ".so")\ntarget_link_options(ppsspp_libretro PRIVATE "-Wl,--version-script,${CMAKE_CURRENT_SOURCE_DIR}/libretro/retros-exports.map")\n')
            modifications+=['Pin generated core version to the archived commit.','Disable Vulkan availability probing: the embedded host exposes EGL/GLES only.','Set the Android library/SONAME to libretros_psp.so.','Export only the libretro API to prevent core symbols interposing Android drivers.']
        elif name=='flycast':
            patch(upstream/'resources/resources.cmake','cmrc_add_resource_library(flycast-resources ALIAS flycast::res NAMESPACE flycast)\n','cmrc_add_resource_library(flycast-resources ALIAS flycast::res NAMESPACE flycast)\n\n# RetrOS exposes Dreamcast only; arcade cabinet presets and printer fonts are unused.\nif(NOT LIBRETRO)\n')
            patch(upstream/'resources/resources.cmake','if(NOT LIBRETRO)\n    cmrc_add_resources','endif()\n\nif(NOT LIBRETRO)\n    cmrc_add_resources')
            # zlib normally renames this file during configure. Do it before inventorying immutable source.
            zconf=upstream/'core/deps/libchdr/deps/zlib-1.3.1/zconf.h'
            zconf.rename(zconf.with_name('zconf.h.included'))
            patch(upstream/'CMakeLists.txt','set(GIT_VERSION "v0.0.0-0-g000000000")','set(GIT_VERSION "12a7f18")')
            patch(upstream/'CMakeLists.txt','set(GIT_HASH "000000000")','set(GIT_HASH "12a7f18")')
            with (upstream/'CMakeLists.txt').open('a',encoding='utf-8') as f:
                f.write('\nset_target_properties(flycast_libretro PROPERTIES PREFIX "lib" OUTPUT_NAME "retros_dreamcast")\n')
            modifications+=['Pin generated core revision to the archived commit.','Set the Android library/SONAME to libretros_dreamcast.so.','Perform the bundled zlib zconf.h to zconf.h.included rename before source inventorying, keeping subsequent builds immutable.','Exclude unused arcade cabinet NVRAM presets and printer resources from the Dreamcast-only libretro target; retain the source-generated replacement BIOS font.']
        else:
            dependencies=ROOT/'artifacts/native-next/melonds-arm64/_deps'
            names=['melonds','libretro-common','embed-binaries','glm','libslirp','pntr','fmt','yamc','span-lite','date','zlib']
            for dep in names:
                src=dependencies/(dep+'-src'); commit=git(src,'rev-parse','HEAD'); path='dependencies/'+dep
                deps.append(dict(path=path,commit=commit,upstream=git(src,'remote','get-url','origin'),archiveSha256=archive(src,upstream/path,commit)))
            cm=upstream/'cmake/FetchDependencies.cmake'
            patch(cm,'function(fetch_dependency name default_url default_tag)','function(fetch_dependency name default_url default_tag)\n    string(TOUPPER "${name}" source_variable)\n    set(FETCHCONTENT_SOURCE_DIR_${source_variable} "${PROJECT_SOURCE_DIR}/dependencies/${name}" CACHE PATH "Pinned offline source" FORCE)')
            patch(cm,'${FETCHCONTENT_BASE_DIR}/melonds-src/cmake','${PROJECT_SOURCE_DIR}/dependencies/melonds/cmake')
            patch(cm,'${FETCHCONTENT_BASE_DIR}/embed-binaries-src/cmake','${PROJECT_SOURCE_DIR}/dependencies/embed-binaries/cmake')
            patch(upstream/'cmake/GitInfo.cmake','set(GIT_INFO_DONE_${PROJECT_NAME} ON)','set(GIT_INFO_DONE_${PROJECT_NAME} ON)\nset(GIT_REVISION "f394adb")')
            with (upstream/'CMakeLists.txt').open('a',encoding='utf-8') as f:
                f.write('\nset_target_properties(melondsds_libretro PROPERTIES PREFIX "lib" OUTPUT_NAME "retros_nds" SUFFIX ".so")\n')
            modifications+=['Vendor every FetchContent dependency at its resolved commit and use local source paths only.','Pin generated core revision to the archived commit.','Set the Android library/SONAME to libretros_nds.so.']
        record=dict(schemaVersion=1,id=name,version='2026.11.26',commit=pin,upstream=url,license=license,
            sourceArchive=dict(method='git archive --format=tar '+pin,sha256=sourcehash),submodules=deps,
            sourceModifications=modifications,buildAdapter='Source-built ARM64 libretro target with static libc++, 16 KiB ELF alignment',auditedDate='2026-11-26',testedDevices=[])
        (base/'provenance.json').write_text(json.dumps(record,indent=2)+'\n',encoding='utf-8')
        inventory(base)
        runpy.run_path(str(ROOT/'scripts/protect-vendored-source.py'))['protect'](base)
        runpy.run_path(str(ROOT/'scripts/trim-vendored-binaries.py'))['trim'](name)
        runpy.run_path(str(ROOT/'scripts/collect-3d-notices.py'))['collect'](name)
        print(name, len(deps), 'pinned dependencies imported')
    runpy.run_path(str(ROOT/'scripts/trim-expanded-core-inputs.py'))['main']()

if __name__=='__main__': main()
