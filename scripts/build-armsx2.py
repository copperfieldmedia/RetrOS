"""Build the pinned Android ARM64 PS2 engine from the distributed source tree."""
import argparse
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
CORE = ROOT / 'native/cores/armsx2'

def build(sdk, output, jobs):
    os.environ['PYTHONDONTWRITEBYTECODE'] = '1'
    suffix = '.exe' if os.name == 'nt' else ''
    ndk = sdk / 'ndk/28.2.13676358'
    ninja = sdk / ('cmake/3.22.1/bin/ninja' + suffix)
    cmake = ROOT / ('local-tools/cmake-python/cmake/data/bin/cmake' + suffix)
    cmake = os.environ.get('RETROS_ARMSX2_CMAKE') or (str(cmake) if cmake.is_file() else shutil.which('cmake'))
    if not cmake:
        raise RuntimeError('Install CMake 3.31 or set RETROS_ARMSX2_CMAKE.')
    for line in (CORE/'source-files.sha256').read_text('utf-8').splitlines():
        expected, name = line.split('  ', 1)
        if hashlib.sha256((CORE/name).read_bytes()).hexdigest() != expected:
            raise ValueError('ARMSX2 source changed: ' + name)
    out = ROOT/'artifacts/core-builds/armsx2-arm64'
    source = CORE/'upstream/platforms/android/app/src/main/cpp'
    subprocess.run([cmake,'-S',source,'-B',out,'-G','Ninja',f'-DCMAKE_MAKE_PROGRAM={ninja.as_posix()}',
        f'-DCMAKE_TOOLCHAIN_FILE={(ndk/"build/cmake/android.toolchain.cmake").as_posix()}',
        '-DANDROID_ABI=arm64-v8a','-DANDROID_PLATFORM=android-29','-DANDROID_STL=c++_static',
        '-DCMAKE_BUILD_TYPE=Release','-DENABLE_LIBRETRO=ON','-DUSE_OPENGL=ON','-DUSE_VULKAN=ON',
        '-DARMSX2_EMBED_PATCHES=OFF','-DPLUTOVG_BUILD_EXAMPLES=OFF','-DPLUTOSVG_BUILD_EXAMPLES=OFF',
        '-DCMAKE_SHARED_LINKER_FLAGS=-Wl,-z,max-page-size=16384'],check=True)
    subprocess.run([cmake,'--build',out,'--target','pcsx2-libretro','-j',str(jobs)],check=True)
    library = output/'jniLibs/arm64-v8a/libretros_armsx2.so'
    library.parent.mkdir(parents=True,exist_ok=True)
    strip = next((ndk/'toolchains/llvm/prebuilt').glob('*/bin/llvm-strip' + suffix))
    subprocess.run([strip,'--strip-unneeded','-o',library,out/'pcsx2-libretro/armsx2_libretro.so'],check=True)
    assets = output/'assets/armsx2'
    assets.mkdir(parents=True,exist_ok=True)
    shutil.copyfile(CORE/'upstream/bin/resources/fonts/Roboto-Regular.ttf', assets/'Roboto-Regular.ttf')

if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--sdk',type=Path,required=True)
    parser.add_argument('--output',type=Path,required=True)
    parser.add_argument('--jobs',type=int,default=5)
    args = parser.parse_args()
    build(args.sdk,args.output,args.jobs)
