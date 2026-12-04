"""Build the pinned Eden engine with RetrOS's JNI/session adapter.

NDK r28c, CMake 3.31.6, Ninja 1.13.2; ARM64 Android 11+. Windows uses verified
short drive mappings to stay below Clang's path/command limits. CPM may fetch
SHA-512-pinned dependency artifacts on a fresh build; matching source and exact
FFmpeg/OpenSSL CI recipes are in native/cores/eden/dependency-sources.
"""
from pathlib import Path
import argparse,hashlib,json,os,shutil,subprocess,sys,tempfile

ROOT=Path(__file__).resolve().parents[1]
BASE=ROOT/'native/cores/eden'

def run(*args):subprocess.run([str(a) for a in args],check=True)

def mapped(letter,target):
    drive=Path(letter+':/')
    if drive.exists():
        if not os.path.samefile(drive,target):raise RuntimeError(letter+': is occupied. Use an isolated build checkout or free this drive mapping.')
    else:run('subst',letter+':',target)
    return drive

def restore_ci_dependencies(cmake):
    """Source packages exclude .a files; restore only upstream's hash-pinned CI inputs."""
    records=json.loads((BASE/'upstream/cpmfile.json').read_text())
    for identifier in ['openssl-ci','sirit-ci','sdl3-ci']:
        record=records[identifier];version=record['version'];name=record['name'];platform='android-aarch64'
        destination=BASE/'upstream/.cache/cpm'/name/(version+'-'+platform)
        if any(destination.rglob('*.a')):continue
        artifact=f'{name}-{platform}-{version}.tar.zst'
        download=ROOT/'artifacts/core-downloads'/artifact;download.parent.mkdir(parents=True,exist_ok=True)
        if not download.is_file():run('curl.exe','--fail','--location','--retry','3',f'https://github.com/{record["repo"]}/releases/download/{version}/{artifact}','--output',download)
        if hashlib.sha512(download.read_bytes()).hexdigest()!=record['hashes'][platform]:raise RuntimeError('Dependency checksum mismatch: '+identifier)
        listing=subprocess.check_output([str(cmake),'-E','tar','tf',str(download)],text=True).splitlines()
        for member in listing:
            parts=member.replace('\\','/').split('/')
            if member.startswith(('/','\\')) or '..' in parts or ':' in member:raise RuntimeError('Unsafe pinned dependency archive')
        destination.mkdir(parents=True,exist_ok=True)
        subprocess.run([str(cmake),'-E','tar','xf',str(download)],cwd=destination,check=True)

def main():
    parser=argparse.ArgumentParser();parser.add_argument('--sdk',type=Path,required=True);parser.add_argument('--output',type=Path,required=True);parser.add_argument('--jobs',type=int,default=int(os.environ.get('RETROS_NATIVE_JOBS','2')),choices=range(1,33));args=parser.parse_args()
    windows=sys.platform=='win32';suffix='.exe' if windows else '';host='windows-x86_64' if windows else 'darwin-x86_64' if sys.platform=='darwin' else 'linux-x86_64'
    for line in (BASE/'source-files.sha256').read_text(encoding='utf-8').splitlines():
        expected,relative=line.split('  ',1)
        if hashlib.sha256((BASE/relative).read_bytes()).hexdigest()!=expected:raise RuntimeError('Inventoried Eden source changed: '+relative)
    build=ROOT/'artifacts/core-builds/retros-eden-short';build.mkdir(parents=True,exist_ok=True)
    root=mapped('R',ROOT) if windows else ROOT
    source=mapped('S',BASE/'upstream') if windows else BASE/'upstream'
    build=mapped('T',build)/'b' if windows else build/'b'
    cmake=os.environ.get('RETROS_EDEN_CMAKE') or str(root/'local-tools/cmake-python/cmake/data/bin'/('cmake'+suffix))
    ninja=os.environ.get('RETROS_NINJA') or str(root/'local-tools/ninja-1.13.2'/('ninja'+suffix))
    glslang=os.environ.get('RETROS_GLSLANG') or str(root/'artifacts/core-builds/retros-host-tools/glslang/StandAlone'/('glslang'+suffix))
    for tool in [cmake,ninja,glslang]:
        if not Path(tool).is_file():raise RuntimeError('Required build tool is missing: '+tool+' (see scripts/build-host-tools.cmd).')
    restore_ci_dependencies(cmake)
    ndk=args.sdk/'ndk/28.2.13676358'
    if not windows:raise RuntimeError('This tested FFmpeg bootstrap currently needs Git Bash and MSYS make on Windows. See scripts/build-eden-ffmpeg.sh for the exact cross-build flags.')
    ffmpeg_script=ROOT/'scripts/build-eden-ffmpeg.sh'
    ffmpeg_key=hashlib.sha256(ffmpeg_script.read_bytes()+(BASE/'dependency-sources/provenance.json').read_bytes()).hexdigest()
    ffmpeg_dir=ROOT/'artifacts/core-builds/retros-ffmpeg-arm64'
    ffmpeg_stamp=ffmpeg_dir/'retros-build.sha256'
    if not ffmpeg_stamp.is_file() or ffmpeg_stamp.read_text().strip()!=ffmpeg_key or not (ffmpeg_dir/'out/lib/libavcodec.a').is_file():
        bash=os.environ.get('RETROS_BASH',r'C:\Program Files\Git\bin\bash.exe')
        make=os.environ.get('RETROS_MAKE',str(root/'local-tools/msys-make/usr/bin/make.exe'))
        if not Path(make).is_file():raise RuntimeError('Install MSYS GNU Make (tested 4.4.1) and set RETROS_MAKE. It uses Git for Windows MSYS runtime.')
        run(root/'scripts/build-eden-ffmpeg.cmd',root,ndk,make)
        ffmpeg_stamp.write_text(ffmpeg_key+'\n')
    definitions={'CMAKE_MAKE_PROGRAM':ninja,'CMAKE_TOOLCHAIN_FILE':str(ndk/'build/cmake/android.toolchain.cmake'),
        'ANDROID_ABI':'arm64-v8a','ANDROID_PLATFORM':'android-30','ANDROID_STL':'c++_static','CMAKE_BUILD_TYPE':'Release',
        'CMAKE_CXX_FLAGS':'-fsized-deallocation','CMAKE_SHARED_LINKER_FLAGS':'-Wl,-z,max-page-size=16384',
        'RETROS_SHORT_PATH_BUILD':'ON','RETROS_EMBEDDED':'ON','RETROS_ADAPTER_DIR':str(root/'native/cores/eden/adapter'),
        'CPM_SOURCE_CACHE':str(source/'.cache/cpm'),'GLSLANGVALIDATOR':glslang,
        'RETROS_FFMPEG':str(root/'artifacts/core-builds/retros-ffmpeg-arm64/out')}
    for key in ['ENABLE_QT','ENABLE_QT_TRANSLATION','ENABLE_LSFG','ENABLE_RESHADE','ENABLE_UPDATE_CHECKER','ENABLE_WEB_SERVICE','ENABLE_WERROR','ENABLE_WIFI_SCAN','ENABLE_DEBUG_TOOLS','ENABLE_LTO','YUZU_TESTS','YUZU_DOWNLOAD_ANDROID_VVL','YUZU_CMD','YUZU_ROOM']:definitions[key]='OFF'
    for key in ['YUZU_USE_BUNDLED_FFMPEG','YUZU_USE_BUNDLED_OPENSSL','YUZU_USE_BUNDLED_SDL3','YUZU_USE_BUNDLED_SIRIT','YUZU_DOWNLOAD_TIME_ZONE_DATA']:definitions[key]='ON'
    run(cmake,'-S',source,'-B',build,'-G','Ninja',*[f'-D{k}={v}' for k,v in definitions.items()])
    run(cmake,'--build',build,'--target','retros_switch','--parallel',args.jobs)
    destination=args.output/'jniLibs/arm64-v8a/libretros_switch.so';destination.parent.mkdir(parents=True,exist_ok=True)
    run(ndk/'toolchains/llvm/prebuilt'/host/'bin'/('llvm-strip'+suffix),'--strip-unneeded','-o',destination,build/'retros/libretros_switch.so')
    if destination.read_bytes()[:4]!=b'\x7fELF':raise RuntimeError('Expected an Android ELF library.')
    print('Packaged embedded Switch engine:',destination.stat().st_size,'bytes',flush=True)

if __name__=='__main__':main()
