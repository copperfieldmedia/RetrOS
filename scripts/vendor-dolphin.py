"""Import official Dolphin and the initialized, pinned submodules used by the Android build."""
from pathlib import Path
import hashlib,json,subprocess,tarfile

ROOT=Path(__file__).resolve().parents[1]
SOURCE=ROOT/'artifacts/core-sources/dolphin'
DEST=ROOT/'native/cores/dolphin'
PIN='44a1e006d172b426c489581ee1c362b82438438d'

def run(*args):return subprocess.check_output(list(map(str,args)),text=True).strip()
def archive(source,target,identity):
    file=ROOT/'artifacts/core-sources'/('dolphin-'+identity[:12]+'.tar')
    subprocess.run(['git','-C',str(source),'archive','--format=tar','--output',str(file),'HEAD'],check=True)
    target.mkdir(parents=True,exist_ok=True)
    with tarfile.open(file) as tar:tar.extractall(target,filter='data')
    return hashlib.sha256(file.read_bytes()).hexdigest()

def patch(path,old,new):
    text=path.read_text(encoding='utf-8');assert old in text,path
    path.write_text(text.replace(old,new),encoding='utf-8')

def adapter_patches(upstream):
    patch(upstream/'CMakeLists.txt','project(dolphin-emu)','project(dolphin-emu)\nif(RETROS_EMBEDDED)\n  add_compile_definitions(RETROS_EMBEDDED=1)\nendif()')
    jni=upstream/'Source/Android/jni/CMakeLists.txt'
    jni.write_text('if(RETROS_EMBEDDED)\n  add_subdirectory(AndroidCommon)\n  return()\nendif()\n'+jni.read_text(),encoding='utf-8')
    patch(upstream/'CMake/ScmRevGen.cmake','if(GIT_FOUND)','''if(RETROS_EMBEDDED)
  set(DOLPHIN_WC_REVISION "44a1e006d172b426c489581ee1c362b82438438d")
  set(DOLPHIN_WC_DESCRIBE "2609-retros-44a1e006")
  set(DOLPHIN_WC_BRANCH "master")
  set(DOLPHIN_WC_COMMITS_AHEAD_MASTER 0)
elseif(GIT_FOUND)''')
    patch(upstream/'CMake/ScmRevGen.cmake','string(TIMESTAMP DOLPHIN_WC_BUILD_DATE "%Y-%m-%d" UTC)','if(RETROS_EMBEDDED)\n  set(DOLPHIN_WC_BUILD_DATE "2026-11-26")\nelse()\n  string(TIMESTAMP DOLPHIN_WC_BUILD_DATE "%Y-%m-%d" UTC)\nendif()')

def vendor_cubeb(upstream,source):
    pin='dcd7cddafa4b95776cf5d117549ad58e17f23764'
    assert run('git','-C',source,'rev-parse','HEAD')==pin
    target=upstream/'Externals/cubeb/retros-source'
    checksum=archive(source,target,pin)
    # Keep Dolphin's existing, pinned Ninja patch, without requiring Git/network at build time.
    patch(target/'CMakeLists.txt','    BUILD_ALWAYS ON',
      '    BUILD_BYPRODUCTS "${PROJECT_SOURCE_DIR}/src/cubeb-pulse-rs/target/$<IF:$<CONFIG:Debug>,debug,release>/libcubeb_pulse.a"\n    BUILD_ALWAYS ON')
    return dict(path='Externals/cubeb/retros-source',commit=pin,archiveSha256=checksum,
      upstream='https://github.com/mozilla/cubeb',patch='Externals/cubeb/cubeb.patch')

def main():
    assert run('git','-C',SOURCE,'rev-parse','HEAD')==PIN
    upstream=DEST/'upstream'
    assert not upstream.exists(),'Do not overwrite reviewed source modifications.'
    source_hash=archive(SOURCE,upstream,PIN)
    modules=[]
    for line in run('git','-C',SOURCE,'submodule','status','--recursive').splitlines():
        if line.startswith('-'):continue
        fields=line.strip().lstrip('+').split();commit,path=fields[:2]
        actual=run('git','-C',SOURCE/path,'rev-parse','HEAD');assert actual==commit
        modules.append(dict(path=path,commit=commit,archiveSha256=archive(SOURCE/path,upstream/path,commit)))
    patch(upstream/'Source/Core/DiscIO/VolumeWad.h','#include <memory>','#include <memory>\n#include "DiscIO/Blob.h"')
    patch(upstream/'Source/Core/Core/DSP/DSPCaptureLogger.h','#include "Common/CommonTypes.h"','#include "Common/CommonTypes.h"\n#include "Common/PcapFile.h"')
    patch(upstream/'Source/Core/InputCommon/CMakeLists.txt','if(ANDROID)\n  target_compile_definitions(inputcommon PRIVATE -DCIFACE_USE_ANDROID)','if(ANDROID AND NOT RETROS_EMBEDDED)\n  target_compile_definitions(inputcommon PRIVATE -DCIFACE_USE_ANDROID)')
    # A dedicated host owns these process APIs. No Dolphin Android UI/JNI classes are used.
    with (upstream/'CMakeLists.txt').open('a',encoding='utf-8') as f:f.write('\nif(RETROS_EMBEDDED)\n  add_compile_definitions(RETROS_EMBEDDED=1)\n  add_subdirectory("${RETROS_ADAPTER_DIR}" retros-adapter)\nendif()\n')
    patch(upstream/'Source/Core/Core/State.h','#include <type_traits>','#include <type_traits>\n#include <vector>\n#include <span>')
    patch(upstream/'Source/Core/Core/State.h','void Init(Core::System& system);','''#ifdef RETROS_EMBEDDED
std::vector<u8> SaveFrontendBuffer(Core::System& system);
// 1: loaded, 0: rejected with the previous state intact, -1: rollback failed.
int LoadFrontendBuffer(Core::System& system, std::span<u8> bytes);
#endif
void Init(Core::System& system);''')
    state=upstream/'Source/Core/Core/State.cpp'
    patch(state,'#include "Core/State.h"','#include "Core/State.h"\n#include <stdexcept>')
    text=state.read_text();at=text.index('\nnamespace\n{',text.index('static std::size_t SaveToBuffer'))
    extension='''
#ifdef RETROS_EMBEDDED
std::vector<u8> SaveFrontendBuffer(Core::System& system)
{
  const Core::CPUThreadGuard guard(system);
  Common::UniqueBuffer<u8> buffer;
  const auto size = SaveToBuffer(system, buffer);
  if (!size || size > 128u * 1024u * 1024u)
    return {};
  return {buffer.data(), buffer.data() + size};
}
int LoadFrontendBuffer(Core::System& system, std::span<u8> bytes)
{
  const Core::CPUThreadGuard guard(system);
  if (!CheckIfStateLoadIsAllowed(system) || bytes.empty() || bytes.size() > 128u * 1024u * 1024u)
    return false;
  Common::UniqueBuffer<u8> previous;
  const auto previous_size = SaveToBuffer(system, previous);
  if (!previous_size) return false;
  if (LoadFromBuffer(system, bytes)) return true;
  if (!LoadFromBuffer(system, {previous.data(), previous_size}))
    return -1;
  return false;
}
#endif
'''
    state.write_text(text[:at]+extension+text[at:],encoding='utf-8')
    adapter_patches(upstream)
    modules.append(vendor_cubeb(upstream,SOURCE/'.FetchContent/cubeb'))
    provenance=dict(schemaVersion=1,id='dolphin',version='2026.11.26',commit=PIN,upstream='https://github.com/dolphin-emu/dolphin',license='GPL-2.0-or-later',sourceArchive=dict(method='git archive --format=tar '+PIN,sha256=source_hash),submodules=modules,
      sourceModifications=['Complete BlobReader/PCAP types in owning headers for NDK 28 libc++ C++23.','Disable the standalone Android controller backend; RetrOS owns controller profiles.','Expose bounded transactional state buffers through the existing Dolphin serialization implementation.','Register the separate RetrOS adapter target.','Skip standalone Android application JNI/assets and pin generated SCM revision/date to the embedded source.','Vendor the pinned Cubeb FetchContent dependency with Dolphin upstream patch for offline builds.'],
      buildAdapter='Dedicated JNI adapter, official Dolphin core libraries, ARM64',auditedDate='2026-11-26',testedDevices=[])
    (DEST/'provenance.json').write_text(json.dumps(provenance,indent=2)+'\n',encoding='utf-8')
    files=sorted(p for p in upstream.rglob('*') if p.is_file())
    with (DEST/'source-files.sha256').open('w',encoding='utf-8') as out:
        for file in files:out.write(hashlib.sha256(file.read_bytes()).hexdigest()+'  '+file.relative_to(DEST).as_posix()+'\n')
    print('Dolphin:',len(files),'source files;',len(modules),'pinned submodules')
    import runpy
    runpy.run_path(str(ROOT/'scripts/protect-vendored-source.py'))['protect'](DEST)
    runpy.run_path(str(ROOT/'scripts/trim-vendored-binaries.py'))['trim']('dolphin')
    runpy.run_path(str(ROOT/'scripts/collect-3d-notices.py'))['collect']('dolphin')

if __name__=='__main__':main()
