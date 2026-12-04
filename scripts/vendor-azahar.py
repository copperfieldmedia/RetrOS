"""Snapshot a pinned Azahar checkout and the dependencies used by the Android libretro target."""
import argparse
import hashlib
import json
from pathlib import Path, PurePosixPath
import re
import shutil
import subprocess

ROOT=Path(__file__).resolve().parents[1]
BASE=ROOT/"native/cores/azahar"
PIN="3089b1996be9c78f21e05370a59f587383a253ee"
DEPS="boost cryptopp dds-ktx dynarmic dynarmic/externals/mcl dynarmic/externals/robin-map enet faad2/faad2 fmt inih/inih libressl libretro-common/libretro-common libyuv lodepng/lodepng microtar nihstro oaknut soundtouch teakra xxHash zstd".split()
SKIP={"test","tests","testing","bench","benchmark","benchmarks","doc","docs","example","examples","samples",".github",".gitlab","fuzz","fuzzing","man","man3","regress","testvectors","testdata","testfiles"}
DENIED={".bin",".exe",".dll",".so",".a",".o",".apk",".jar",".key",".pem",".crt",".der",".pfx",".zip",".gz",".xz",".bz2",".7z",".pdf",".png",".jpg",".webp",".wav",".rom",".sav",".3ds",".ds",".nds"}

def git(p,*args):
    return subprocess.check_output(["git","-C",str(p),*args])

def sha(data):return hashlib.sha256(data).hexdigest()

def capture(checkout,dest):
    if git(checkout,"rev-parse","HEAD").decode().strip()!=PIN:raise ValueError("Wrong Azahar revision")
    listing={}
    dependencies=[]
    notices={}
    for prefix in [""]+["externals/"+d for d in DEPS]:
        src=checkout/prefix
        rev=git(src,"rev-parse","HEAD").decode().strip()
        if prefix:
            parent=checkout/"externals/dynarmic" if prefix.startswith("externals/dynarmic/") else checkout
            relative=src.relative_to(parent).as_posix()
            if git(parent,"ls-tree","HEAD",relative).decode().split()[2]!=rev:raise ValueError("Unpinned dependency "+prefix)
            dependencies.append(dict(path=prefix,commit=rev,upstream=git(src,"remote","get-url","origin").decode().strip()))
        entries=git(src,"ls-files","--stage","-z").decode().split("\0")
        for entry in entries:
            if not entry:continue
            info,name=entry.split("\t",1)
            if info.startswith("160000"):continue
            path=PurePosixPath(name);parts=path.parts
            license_file=bool(re.fullmatch(r"(copying|licen[cs]e|copyright|notice)([._-].*)?",path.name,re.I))
            if not prefix and parts[0] not in {"src","externals","misc","CMakeModules","CMakeLists.txt","LICENSE.txt","README.md"}:continue
            if not prefix and name.startswith(("src/android/","src/citra_qt/","src/citra_cli/","src/citra_room","src/citra_meta/","src/web_service/","src/installer/","misc/")) and not (name.startswith("misc/licenses/") or license_file):continue
            if name=="src/core/hw/default_keys.h" or (prefix=="externals/soundtouch" and name.startswith("bin/")):continue
            # Most nested tests and samples are unused. Keep build descriptions because
            # several upstream projects configure test directories even with BUILD_TESTING off.
            if any(p.lower() in SKIP for p in parts) and not (license_file or path.name=="CMakeLists.txt" or path.suffix==".cmake"):continue
            if path.suffix.lower() in DENIED or path.name==".git" or any(p.lower() in {".github",".gitlab"} for p in parts):continue
            if "build" in [p.lower() for p in parts] and not (prefix=="externals/zstd" and name.startswith("build/cmake/")):continue
            if prefix=="externals/boost" and parts[0] not in {"boost","libs","LICENSE_1_0.txt"}:continue
            if prefix=="externals/boost" and parts[0]=="libs" and len(parts)>1 and parts[1] not in {"iostreams","serialization"}:continue
            source=src/name
            if not source.is_file():continue
            rel=(PurePosixPath(prefix)/path).as_posix()
            data=source.read_bytes()
            if info.startswith("120000"):
                resolved=(source if source.is_symlink() else source.parent/data.decode()).resolve()
                if not resolved.is_relative_to(src.resolve()) or not resolved.is_file():continue
                data=resolved.read_bytes()
            # Upstream dev/test fixtures with embedded example credentials are not runtime inputs.
            if re.search(rb"-----BEGIN (?:RSA |EC |OPENSSH |DSA )?PRIVATE KEY-----",data) and prefix!="externals/libressl":continue
            if prefix=="externals/libressl" and name.startswith(("apps/","tests/")) and path.name!="CMakeLists.txt":continue
            out=dest/rel;out.parent.mkdir(parents=True,exist_ok=True);out.write_bytes(data)
            listing["upstream/"+rel]=sha(data)
            if license_file or name.startswith("misc/licenses/"):
                if len(data)>500000 or b"\0" in data:continue
                notice="licenses/"+rel
                notice_path=BASE/notice;notice_path.parent.mkdir(parents=True,exist_ok=True);notice_path.write_bytes(data)
                notices[notice]=sha(data)
    for name in ("GIT-COMMIT","GIT-TAG"):
        data=((PIN if name=="GIT-COMMIT" else PIN[:7])+"\r\n").encode();(dest/name).write_bytes(data);listing["upstream/"+name]=sha(data)
    for name,records in [("source-files.sha256",listing),("notices.sha256",notices)]:
        lines="".join(f"{records[p]}  {p}\n" for p in sorted(records))
        (BASE/name).write_bytes((lines if name=="source-files.sha256" else lines.replace("\n","\r\n")).encode())
    record=dict(schemaVersion=1,id="azahar",version="2026.12.4+"+PIN[:7],commit=PIN,upstream="https://github.com/azahar-emu/azahar",
        license="GPL-3.0-or-later",sourceArchive=dict(method="Pinned Git tree with an individually hashed Android source snapshot",
        tree=git(checkout,"rev-parse","HEAD^{tree}").decode().strip(),sha256=sha((BASE/"source-files.sha256").read_bytes())),
        dependencies=dependencies,sourceModifications=["Embedded EGL/GLES and software renderers; no built-in key blob.",
        "Pinned archive build identity, Android libc compatibility, sandboxed storage choices and title-ID lookup for patches.",
        "Omit unused frontends, firmware keys, binaries and development fixtures.",
        "Compose a touch-aware picture-in-picture viewport and resolve only the visible 3DS LCDs and stereo eyes."])
    (BASE/"provenance.json").write_text(json.dumps(record,indent=2)+"\n")
    # The source exporter deliberately skips build directories. These are only Zstd's
    # upstream source CMake scripts, not objects or build outputs.
    public_path=ROOT/"native/source-package-public-inputs.json"
    public=json.loads(public_path.read_bytes());prefix="native/cores/azahar/"
    public["inputs"]=[e for e in public["inputs"] if not e["path"].startswith(prefix)]
    for name,checksum in listing.items():
        if name.startswith("upstream/externals/zstd/build/cmake/"):
            public["inputs"].append(dict(path=prefix+name,sha256=checksum,reason="Pinned Zstandard CMake build source."))
    public_path.write_text(json.dumps(public,indent=2)+"\n")
    print(f"{len(listing)} source inputs; {len(dependencies)} dependencies; {len(notices)} notices")

if __name__=="__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("checkout",type=Path)
    parser.add_argument("--destination",type=Path,default=BASE/"upstream")
    args=parser.parse_args()
    if args.checkout.resolve()==args.destination.resolve():raise ValueError("Use a separate checkout for vendoring.")
    capture(args.checkout,args.destination)
