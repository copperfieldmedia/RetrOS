"""Refresh the ARM64 CPS-2 source subset from a built, pinned MAME 2016 GENie tree."""
from pathlib import Path
import argparse
import hashlib
import re
import shutil
import subprocess

ROOT = Path(__file__).resolve().parents[1]
PIN = "ae07c2f88ff2482ba9f50ffc8c9e7e6fbfe97d0a"
DEST = ROOT / "native/cores/cps2"


def generate(source):
    revision = subprocess.check_output(["git", "-C", source, "rev-parse", "HEAD"], text=True).strip()
    if revision != PIN:
        raise ValueError("Unexpected MAME 2016 revision")
    project = source / "build/projects/retro/mamecps2/gmake-linux"
    inputs = set()
    inventory = {}
    output = ["# Generated from the pinned CPS-2 GENie target by scripts/vendor-cps2.py."]

    def relative(path):
        name = path.resolve().relative_to(source).as_posix()
        return name.removeprefix("build/") if name.startswith("build/generated/") else name

    for make in sorted(project.glob("*.make")):
        if make.stem == "precompile":
            continue
        text = make.read_text()
        config = text.split("ifeq ($(config),libretro)\n")[1].split("\nendif")[0]
        flags = dict(re.findall(r"^[ \t]*(\w+)[ \t]*\+=[ \t]*([^\n]*)", config, re.M))
        target = "retros_cps2" if make.stem == "cps2" else "cps2_" + make.stem
        sources = []
        for path in re.findall(r"^\$\(OBJDIR\)/[^:\n]+\.o:\s+(\S+)", text, re.M):
            file = (project / path).resolve()
            inputs.add(file)
            sources.append(relative(file))
        output.append("\ncps2_target(" + target + " " + ("SHARED" if make.stem == "cps2" else "STATIC"))
        output.extend("    upstream/" + name for name in sorted(set(sources)))
        output.append(")")
        for path, recipe in re.findall(r"^\$\(OBJDIR\)/[^:\n]+\.o:\s+(\S+\.c)\s+[^\n]*\n((?:\t[^\n]*\n)+)", text, re.M):
            if "$(CXX)" in recipe:
                output.append("set_source_files_properties(upstream/" + relative(project / path) + " PROPERTIES LANGUAGE CXX)")
        defines = [item.replace('\\"', '"') for item in re.split(r'(?:^| )-D', flags.get("DEFINES", "")) if item]
        defines = ["[=["+item+"]=]" if '"' in item or " " in item else item for item in defines]
        output.append("target_compile_definitions(" + target + " PRIVATE " + " ".join(defines) + ")")
        includes = [relative(project / n) for n in re.findall(r'-I"([^"]+)"', flags.get("INCLUDES", ""))]
        if includes:
            output.append("target_include_directories(" + target + " PRIVATE")
            output.extend("    upstream/" + n for n in includes)
            output.append(")")
        # GENie also builds and force-includes emu.h for these C++ libraries.
        if "PCH                 =" in config:
            output.append("target_precompile_headers(" + target + ' PRIVATE "$<$<COMPILE_LANGUAGE:CXX>:${CMAKE_CURRENT_SOURCE_DIR}/upstream/src/emu/emu.h>")')
        if make.stem == "cps2":
            links = [Path(n).stem.removeprefix("lib") for n in flags["LDDEPS"].split()]

    output.append("\ntarget_link_libraries(retros_cps2 PRIVATE " + " ".join("cps2_" + n for n in links) + " dl m)")
    DEST.mkdir(parents=True, exist_ok=True)
    (DEST / "sources.cmake").write_text("\n".join(output) + "\n", encoding="utf-8")
    for dep in (source / "build/gmake/libretro/obj/libretro").rglob("*.d"):
        words = dep.read_text().replace("\\\n", " ").split(": ", 1)[-1].split()
        for word in words:
            path = (project / word).resolve()
            if path.is_relative_to(source) and path.is_file() and path.suffix not in (".gch", ".o"):
                if not path.is_relative_to(source / "build") or path.is_relative_to(source / "build/generated"):
                    inputs.add(path)
    inputs.update(source / n for n in (
        "LICENSE.md", "src/osd/retro/link.T", "src/osd/retro/retroprefix.h",
        "src/devices/cpu/m68000/m68kmake.cpp", "src/devices/cpu/m68000/m68k_in.cpp",
        "src/mame/mame.lst", "src/mame/drivers/cps2.cpp", "uismall.bdf",
    ))
    for layout in list(inputs):
        if layout.suffix == ".lh":
            original = source / "src" / layout.relative_to(source / "build/generated").with_suffix(".lay")
            if original.is_file():
                inputs.add(original)
    for file in sorted(inputs):
        name = "upstream/" + relative(file)
        dst = DEST / name
        dst.parent.mkdir(parents=True, exist_ok=True)
        data = file.read_bytes()
        if name.endswith("/mame/cps2/drivlist.cpp"):
            # Three Mega Man clones refer to a CPS-1 parent outside this CPS-2-only build.
            drivers = (source / "src/mame/drivers/cps2.cpp").read_text(encoding="utf-8-sig")
            parents = dict(re.findall(r"^GAME\(\s*\d+,\s*(\w+),\s*(\w+)", drivers, re.M))
            excluded = {n for n, parent in parents.items() if parent != "0" and parent not in parents}
            listing = data.decode()
            listing = "".join(line for line in listing.splitlines(keepends=True)
                              if not any("(" + n + ")" in line for n in excluded))
            count = listing.count("&GAME_NAME(")
            data = re.sub(r"(s_driver_count = )\d+", lambda m: m[1] + str(count), listing).encode()
        checksum = hashlib.sha256(data).hexdigest()
        if not dst.is_file() or hashlib.sha256(dst.read_bytes()).hexdigest() != checksum:
            dst.write_bytes(data)
        inventory[name] = checksum
    for name in ("complay.py", "makelist.py", "makedep.py", "file2str.py"):
        dst = DEST / "generators" / name
        dst.parent.mkdir(exist_ok=True)
        shutil.copyfile(source / "scripts/build" / name, dst)
        inventory["generators/" + name] = hashlib.sha256(dst.read_bytes()).hexdigest()
    (DEST / "source-files.sha256").write_text("".join(f"{digest}  {name}\n" for name, digest in sorted(inventory.items())), encoding="utf-8")
    tracked = subprocess.check_output(["git", "-C", source, "ls-files"], text=True).splitlines()
    libraries = {relative(file).split("/")[1] for file in inputs if relative(file).startswith("3rdparty/")}
    for name in ["LICENSE.md"] + [n for n in tracked if n.startswith("3rdparty/") and n.split("/")[1] in libraries
                                 and re.match(r"^(licen[sc]e|copying|copyright|notice)(\.|$)", Path(n).name, re.I)]:
        dst = DEST / "licenses" / name
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(source / name, dst)
    patch = subprocess.check_output(["git", "-C", source, "diff", "--", "src/devices/sound/qsound.cpp",
                                     "src/devices/sound/qsound.h", "src/osd/retro/libretro.cpp", "src/osd/retro/retromain.cpp",
                                     "src/emu/ioport.cpp"])
    (DEST / "retros.patch").write_bytes(patch)
    print(f"Vendored {len(inventory)} source inputs")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    generate(parser.parse_args().source.resolve())
