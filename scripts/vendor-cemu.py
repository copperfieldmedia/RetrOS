"""Snapshot the pinned Cemu libretro Android build inputs and upstream licences."""
import argparse
import hashlib
import importlib.util
import json
from pathlib import Path
import re
import shutil
import subprocess
import struct
import zlib

ROOT=Path(__file__).resolve().parents[1]
BASE=ROOT/"native/cores/cemu"
PIN="a6bcbe6b73b41a4d6b05c0a3622241411acf7602"
URL="https://github.com/WizzardSK/cemu-libretro"
MODULES=["dependencies/ZArchive","dependencies/imgui","dependencies/Vulkan-Headers","dependencies/xbyak_aarch64"]


def git(path,*args):
    return subprocess.check_output(["git","-C",str(path),*args])


def snapshot(src,installed):
    if git(src,"rev-parse","HEAD").decode().strip()!=PIN:raise ValueError("Unexpected Cemu revision")
    fonts=ROOT/"app/src/main/assets/native-supplies/wiiu/sharedFonts"
    fonts.mkdir(parents=True,exist_ok=True)
    for name,digest in json.loads((BASE/"shared-fonts.json").read_text()).items():
        data=git(src,"show",f"{PIN}:bin/resources/sharedFonts/{name}")
        if hashlib.sha256(data).hexdigest()!=digest:raise ValueError("Unexpected shared font: "+name)
        (fonts/name).write_bytes(data)
    spec=importlib.util.spec_from_file_location("source_package",ROOT/"scripts/package-corresponding-source.py")
    package=importlib.util.module_from_spec(spec);spec.loader.exec_module(package)
    listing={}
    def save(name,data):
        target=BASE/name;target.parent.mkdir(parents=True,exist_ok=True)
        target.write_bytes(data);listing[name]=hashlib.sha256(data).hexdigest()
    dependencies=[]
    for prefix in ["",*MODULES,"dependencies/vcpkg"]:
        directory=src/prefix
        if prefix:
            commit=git(src,"ls-tree","HEAD",prefix).decode().split()[2]
            if git(directory,"rev-parse","HEAD").decode().strip()!=commit:raise ValueError(prefix)
            upstream=git(directory,"remote","get-url","origin").decode().strip()
            dependencies.append(dict(path=prefix,commit=commit,upstream=upstream))
        if prefix=="dependencies/vcpkg":continue # pinned build manager is bootstrapped separately
        for raw in git(directory,"ls-files","-z").split(b"\0"):
            if not raw:continue
            name=raw.decode("utf-8");file=directory/name
            if not file.is_file() or file.is_symlink():continue
            relative=(Path(prefix)/name).as_posix()
            if not prefix and not(relative.startswith(("src/","dependencies/","cmake/")) or relative in
                ("CMakeLists.txt","LICENSE.txt","vcpkg.json","cemu_libretro.info")):continue
            if any(p.lower() in {"test","tests","samples","examples","docs","bench","benchmark",".github"}
                   for p in Path(relative).parts):continue
            if prefix and "tools" in (p.lower() for p in Path(name).parts):continue
            dest="upstream/"+relative
            if not package.allowed_source("native/cores/cemu/"+dest):continue
            if file.suffix.lower() in {".ico",".po",".mo",".png",".jpg",".pdf",".bmp"}:continue
            save(dest,file.read_bytes())
            if re.match(r"^(licen[sc]e|copying|notice)(s|[._-].*)?$",file.name,re.I):
                output=BASE/"licenses"/relative;output.parent.mkdir(parents=True,exist_ok=True);shutil.copyfile(file,output)
    save("upstream/GIT-COMMIT",(PIN+"\n").encode())
    (BASE/"source-files.sha256").write_bytes("".join(f"{h}  {n}\n" for n,h in sorted(listing.items())).encode())
    archive=git(src,"archive","--format=tar",PIN)
    provenance=dict(schemaVersion=1,id="cemu",version="2.6.411+a6bcbe6.retros2",commit=PIN,upstream=URL,license="MPL-2.0",
        sourceArchive=dict(method="Pinned Git archive",sha256=hashlib.sha256(archive).hexdigest()),dependencies=dependencies,
        sourceModifications=["ARM64 long-branch handling and graceful interpreter fallback.","Android libretro lifecycle and storage integration."])
    (BASE/"provenance.json").write_text(json.dumps(provenance,indent=2)+"\n")
    (BASE/"retros.patch").write_bytes(git(src,"diff","--no-ext-diff","HEAD","--","src","CMakeLists.txt"))
    if installed:
        destination=BASE/"licenses/vcpkg"
        destination.mkdir(parents=True,exist_ok=True)
        notices=list(installed.glob("share/*/copyright"))
        if not notices:raise ValueError("No vcpkg dependency notices at "+str(installed))
        for notice in notices:shutil.copyfile(notice,destination/(notice.parent.name+".txt"))
    # Preserve the unmodified embedded Lato font's OFL notice from its own name table.
    body=(src/"src/resource/CafeDefaultFont.cpp").read_text()
    font=zlib.decompress(bytes(int(x,16) for x in re.findall(r"0x([0-9a-fA-F]{2})",body)))
    for i in range(struct.unpack_from(">H",font,4)[0]):
        tag,_,off,_=struct.unpack_from(">4sIII",font,12+16*i)
        if tag!=b"name":continue
        _,n,strings=struct.unpack_from(">HHH",font,off)
        for j in range(n):
            platform,_,_,idx,length,pos=struct.unpack_from(">HHHHHH",font,off+6+j*12)
            if idx==13 and platform in (0,3):
                notice=font[off+strings+pos:off+strings+pos+length].decode("utf-16be")
                (BASE/"licenses/Lato.txt").write_text(notice+"\n",encoding="utf-8")
                break
    print(f"Recorded {len(listing)} Cemu source files")


if __name__=="__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("checkout",type=Path)
    parser.add_argument("--vcpkg-install",type=Path)
    args=parser.parse_args()
    snapshot(args.checkout.resolve(),args.vcpkg_install)
