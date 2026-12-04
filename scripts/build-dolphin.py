"""Rebuild the pinned ARM64 Dolphin adapter and package its system resources offline.

Requires Python 3.10+, CMake 3.30+ (tested 3.31.6), Android NDK r28c and SDK Ninja.
No emulator binaries or system resources are fetched during an application build.
"""
from pathlib import Path
import argparse, hashlib, json, os, shutil, subprocess, sys, zipfile

ROOT = Path(__file__).resolve().parents[1]
CORE = ROOT / 'native/cores/dolphin'
PIN = '44a1e006d172b426c489581ee1c362b82438438d'

def run(*args):
    subprocess.run(list(map(str, args)), check=True)

def build(sdk, output, jobs):
    windows = sys.platform == 'win32'
    suffix = '.exe' if windows else ''
    local_cmake = ROOT / 'local-tools/cmake-python/cmake/data/bin' / ('cmake'+suffix)
    cmake = os.environ.get('RETROS_DOLPHIN_CMAKE') or (str(local_cmake) if local_cmake.is_file() else shutil.which('cmake'))
    if not cmake:
        raise RuntimeError('Install CMake 3.31.6 and set RETROS_DOLPHIN_CMAKE to its executable.')
    ndk = sdk / 'ndk/28.2.13676358'
    ninja = sdk / ('cmake/3.22.1/bin/ninja'+suffix)
    if not ninja.is_file() or not ndk.is_dir():
        raise RuntimeError('Install Android NDK 28.2.13676358 and SDK CMake 3.22.1 (Ninja).')
    for line in (CORE/'source-files.sha256').read_text(encoding='utf-8').splitlines():
        expected, relative = line.split('  ',1)
        file = CORE/relative
        if hashlib.sha256(file.read_bytes()).hexdigest() != expected:
            raise RuntimeError('Inventoried Dolphin source changed: '+relative)
    build_dir = ROOT/'artifacts/core-builds/retros-dolphin-arm64'
    run(cmake, '-S', CORE/'upstream', '-B', build_dir, '-G', 'Ninja',
        '-DCMAKE_MAKE_PROGRAM='+str(ninja), '-DCMAKE_TOOLCHAIN_FILE='+str(ndk/'build/cmake/android.toolchain.cmake'),
        '-DANDROID_ABI=arm64-v8a', '-DANDROID_PLATFORM=android-26', '-DANDROID_STL=c++_static',
        '-DCMAKE_BUILD_TYPE=Release', '-DRETROS_EMBEDDED=ON', '-DRETROS_ADAPTER_DIR='+str(CORE/'adapter'),
        '-DENABLE_QT=OFF', '-DENABLE_TESTS=OFF', '-DENABLE_SDL=OFF', '-DUSE_MGBA=OFF',
        '-DUSE_RETRO_ACHIEVEMENTS=OFF', '-DUSE_UPNP=OFF', '-DUSE_DISCORD_PRESENCE=OFF',
        '-DENABLE_AUTOUPDATE=OFF', '-DENABLE_ANALYTICS=OFF', '-DDISTRIBUTOR=RetrOS', '-DUSE_SYSTEM_LIBS=OFF',
        '-DFETCHCONTENT_SOURCE_DIR_CUBEB='+str(CORE/'upstream/Externals/cubeb/retros-source'),
        '-DFETCHCONTENT_FULLY_DISCONNECTED=ON', '-DFETCHCONTENT_UPDATES_DISCONNECTED=ON')
    run(cmake, '--build', build_dir, '--target', 'retros_dolphin', '--parallel', jobs)
    jni = output/'jniLibs/arm64-v8a'; jni.mkdir(parents=True, exist_ok=True)
    library = jni/'libretros_dolphin.so'
    shutil.copyfile(build_dir/'retros/libretros_dolphin.so', library)
    host = 'windows-x86_64' if windows else ('darwin-x86_64' if sys.platform=='darwin' else 'linux-x86_64')
    run(ndk/'toolchains/llvm/prebuilt'/host/'bin'/('llvm-strip'+suffix), '--strip-unneeded', library)
    assets = output/'assets'; assets.mkdir(parents=True, exist_ok=True)
    inventory = {}
    system = CORE/'upstream/Data/Sys'
    with zipfile.ZipFile(assets/'dolphin-system.zip', 'w', zipfile.ZIP_DEFLATED, compresslevel=6) as archive:
        for file in sorted(system.rglob('*')):
            if not file.is_file(): continue
            relative = file.relative_to(system).as_posix(); data = file.read_bytes()
            inventory[relative] = hashlib.sha256(data).hexdigest()
            entry = zipfile.ZipInfo(relative, (2026,11,26,0,0,0)); entry.compress_type=zipfile.ZIP_DEFLATED
            archive.writestr(entry, data)
    (assets/'dolphin-system-manifest.json').write_text(json.dumps({'commit':PIN,'files':inventory},sort_keys=True),encoding='utf-8')
    print('Packaged Dolphin:', library.stat().st_size, 'bytes;', len(inventory), 'system resources')

if __name__ == '__main__':
    parser=argparse.ArgumentParser()
    parser.add_argument('--sdk',type=Path,required=True)
    parser.add_argument('--output',type=Path,required=True)
    parser.add_argument('--jobs',type=int,default=3,choices=range(1,33))
    args=parser.parse_args();build(args.sdk,args.output,args.jobs)
