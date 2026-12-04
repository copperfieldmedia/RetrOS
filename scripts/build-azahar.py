"""Build the bundled ARM64 Azahar core from its reviewed, offline source snapshot."""
import argparse
import hashlib
import os
from pathlib import Path
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
BASE = ROOT / "native/cores/azahar"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--sdk", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    for line in (BASE / "source-files.sha256").read_text().splitlines():
        expected, name = line.split("  ", 1)
        if hashlib.sha256((BASE / name).read_bytes()).hexdigest() != expected:
            raise ValueError(f"Azahar source changed: {name}")
    exe = ".exe" if os.name == "nt" else ""
    local = ROOT / "local-tools/cmake-python/cmake/data/bin" / ("cmake" + exe)
    cmake = os.environ.get("RETROS_CORE_CMAKE") or (str(local) if local.is_file() else "cmake")
    ndk = args.sdk / "ndk/28.2.13676358"
    ninja = args.sdk / "cmake/3.22.1/bin" / ("ninja" + exe)
    build = ROOT / "artifacts/core-builds/retros-azahar-arm64"
    flags = ["ANDROID_ABI=arm64-v8a", "ANDROID_PLATFORM=android-26", "ANDROID_STL=c++_static",
             "CMAKE_BUILD_TYPE=Release", "CMAKE_SHARED_LINKER_FLAGS=-Wl,-z,max-page-size=16384",
             "ENABLE_LIBRETRO=ON", "ENABLE_OPENGL=ON", "ENABLE_SOFTWARE_RENDERER=ON", "ENABLE_VULKAN=OFF",
             "ENABLE_BUILTIN_KEYBLOB=OFF", "ENABLE_TESTS=OFF", "ENABLE_LTO=OFF",
             "CITRA_WARNINGS_AS_ERRORS=OFF", "FETCHCONTENT_FULLY_DISCONNECTED=ON"]
    subprocess.run([cmake,"-S",BASE/"upstream","-B",build,"-G","Ninja",f"-DCMAKE_MAKE_PROGRAM={ninja}",
                    f"-DCMAKE_TOOLCHAIN_FILE={ndk}/build/cmake/android.toolchain.cmake",*["-D"+f for f in flags]],check=True)
    subprocess.run([cmake,"--build",build,"--target","citra_libretro","--parallel",str(min(9,os.cpu_count() or 3))],check=True)
    dest = args.output / "jniLibs/arm64-v8a/libretros_3ds.so"
    dest.parent.mkdir(parents=True,exist_ok=True)
    host = "windows" if os.name=="nt" else ("darwin" if sys.platform=="darwin" else "linux")
    strip = ndk / f"toolchains/llvm/prebuilt/{host}-x86_64/bin" / ("llvm-strip"+exe)
    tmp = dest.with_suffix(".tmp")
    subprocess.run([strip,"--strip-unneeded",build/"bin/Release/azahar_libretro.so","-o",tmp],check=True)
    os.replace(tmp,dest)


if __name__ == "__main__":
    main()
