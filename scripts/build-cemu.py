"""Build Cemu from RetrOS's audited sources with its pinned vcpkg ports and Android NDK."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile

ROOT=Path(__file__).resolve().parents[1]
BASE=ROOT/"native/cores/cemu"


def run(*args,env=None):
    subprocess.run([str(a) for a in args],check=True,env=env)


def main():
    parser=argparse.ArgumentParser()
    parser.add_argument("--sdk",type=Path,required=True)
    parser.add_argument("--output",type=Path,required=True)
    args=parser.parse_args()
    win=os.name=="nt";exe=".exe" if win else ""
    cache=ROOT/"artifacts/core-builds/retros-cemu-arm64";cache.mkdir(parents=True,exist_ok=True)
    # OpenSSL's upstream configure does not quote its SDK/build paths on Windows.
    paths=cache/"work-paths.json"
    if paths.exists():source,build=map(Path,json.loads(paths.read_text()))
    else:
        family=hashlib.sha256(str(ROOT).encode()).hexdigest()[:12]
        work=Path(os.environ.get("RETROS_CEMU_WORK",Path(tempfile.gettempdir())/("retros-cemu-"+family)))
        source=work/"src";build=work/"build"
    source.mkdir(parents=True,exist_ok=True)
    info=json.loads((BASE/"provenance.json").read_text())
    for line in (BASE/"source-files.sha256").read_text().splitlines():
        sha,name=line.split("  ",1);original=BASE/name
        if hashlib.sha256(original.read_bytes()).hexdigest()!=sha:raise ValueError("Unrecorded Cemu source change: "+name)
        dest=source/Path(name).relative_to("upstream")
        if not dest.is_file() or hashlib.sha256(dest.read_bytes()).hexdigest()!=sha:
            dest.parent.mkdir(parents=True,exist_ok=True);shutil.copyfile(original,dest)
    dependency=next(v for v in info["dependencies"] if v["path"]=="dependencies/vcpkg")
    manager=source/dependency["path"]
    if not (manager/".git").exists():
        # vcpkg reads historical port trees in its isolated build environment.
        run("git","clone","--no-checkout","--no-tags","--single-branch",dependency["upstream"],manager)
        run("git","-C",manager,"checkout","--detach",dependency["commit"])
    actual=subprocess.check_output(["git","-C",str(manager),"rev-parse","HEAD"],text=True).strip()
    if actual!=dependency["commit"]:raise ValueError("Unexpected Cemu vcpkg revision")
    git=["git","-C",str(manager)]
    if subprocess.run([*git,"config","--get","remote.origin.partialclonefilter"],stdout=subprocess.DEVNULL).returncode==0:
        run(*git,"fetch","--refetch","--no-filter","--no-tags","origin",actual)
        run(*git,"config","--unset-all","remote.origin.partialclonefilter")
    ndk=args.sdk/"ndk/28.2.13676358";env=os.environ.copy()
    env.update(ANDROID_NDK_HOME=str(ndk),VCPKG_DISABLE_METRICS="1")
    env.setdefault("VCPKG_MAX_CONCURRENCY","9")
    if not (manager/("vcpkg"+exe)).exists():
        if win:run("cmd","/d","/c",manager/"bootstrap-vcpkg.bat","-disableMetrics",env=env)
        else:run("sh",manager/"bootstrap-vcpkg.sh","-disableMetrics",env=env)
    pinnedCmake=ROOT/"local-tools/cmake-python/cmake/data/bin"/("cmake"+exe)
    cmake=os.environ.get("RETROS_CORE_CMAKE") or (str(pinnedCmake) if pinnedCmake.exists() else "cmake")
    flags=["ANDROID_ABI=arm64-v8a","ANDROID_PLATFORM=android-28","ANDROID_STL=c++_static","CMAKE_BUILD_TYPE=Release",
           "ENABLE_LIBRETRO=ON","ENABLE_OPENGL=OFF","ENABLE_VULKAN=ON","ENABLE_WAYLAND=OFF","ENABLE_BLUEZ=OFF","ENABLE_LIBUSB=OFF",
           "VCPKG_TARGET_TRIPLET=arm64-android","VCPKG_HOST_TRIPLET="+("x64-windows" if win else ("arm64-osx" if sys.platform=="darwin" and os.uname().machine=="arm64" else "x64-osx" if sys.platform=="darwin" else "x64-linux")),
           "CMAKE_SHARED_LINKER_FLAGS=-Wl,-z,max-page-size=16384"]
    run(cmake,"-S",source,"-B",build,"-G","Ninja","-DCMAKE_MAKE_PROGRAM="+str(args.sdk/"cmake/3.22.1/bin"/("ninja"+exe)),
        "-DCMAKE_TOOLCHAIN_FILE="+str(ndk/"build/cmake/android.toolchain.cmake"),*["-D"+flag for flag in flags],env=env)
    run(cmake,"--build",build,"--target","cemu_libretro","--parallel",str(min(10,os.cpu_count() or 2)),env=env)
    dest=args.output/"jniLibs/arm64-v8a/libretros_wiiu.so";dest.parent.mkdir(parents=True,exist_ok=True)
    host="windows" if win else "darwin" if sys.platform=="darwin" else "linux"
    strip=ndk/f"toolchains/llvm/prebuilt/{host}-x86_64/bin"/("llvm-strip"+exe)
    tmp=dest.with_suffix(".tmp");run(strip,"--strip-unneeded",source/"bin/cemu_libretro.so","-o",tmp);os.replace(tmp,dest)
    driver=BASE/"turnip/arm64-v8a/libretros_turnip.so"
    driver_info=json.loads((BASE/"turnip/provenance.json").read_text(encoding="utf-8"))
    if hashlib.sha256(driver.read_bytes()).hexdigest()!=driver_info["binarySha256"]:
        raise ValueError("Wii U Turnip driver does not match its build receipt")
    shutil.copyfile(driver,dest.with_name(driver.name))


if __name__=="__main__":
    main()
