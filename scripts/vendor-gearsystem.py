"""Import the files used by Gearsystem's Android libretro makefile from the pinned checkout."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import shutil
import subprocess

ROOT = Path(__file__).resolve().parents[1]
PIN = "d89cf70d6fb58fbe1cc1b06ba3db00994b8a7e18"
URL = "https://github.com/drhelius/Gearsystem"
BASE = ROOT / "native/cores/gearsystem"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("checkout", type=Path)
    source = parser.parse_args().checkout.resolve()
    def git(*args):
        return subprocess.check_output(["git", "-C", str(source), *args])
    if git("rev-parse", "HEAD").decode().strip() != PIN:
        raise ValueError("Unexpected Gearsystem revision")
    core = "platforms/libretro"
    deps = "platforms/shared/dependencies"
    files = ["LICENSE", core + "/Makefile.common", core + "/link.T"]
    files += [name for name in git("ls-files").decode().splitlines()
              if name.endswith((".h", ".inl", ".cpp", ".c", ".inc"))
              and (name.startswith(("src/", deps + "/miniz/")) or Path(name).parent.as_posix() == core)]
    for name in files:
        dest = BASE / "upstream" / name
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(source / name, dest)
    units = re.findall(r"\$\((CORE_DIR|SOURCE_DIR|DEPS_DIR)\)/([\w./]+\.(?:cpp|c))\b",
                       (source / core / "Makefile.common").read_text())
    dirs = {"CORE_DIR": core, "SOURCE_DIR": "src", "DEPS_DIR": deps}
    assert units and all(f"{dirs[var]}/{name}" in files for var, name in units)
    (BASE / "sources.cmake").write_text("set(GEARSYSTEM_SOURCES\n" + "".join(
        f'    "upstream/{dirs[var]}/{name}"\n' for var, name in units) + ")\n")
    (BASE / "upstream/GIT-COMMIT").write_bytes((PIN + "\n").encode())
    notices = BASE / "licenses"
    notices.mkdir(exist_ok=True)
    shutil.copyfile(source / "LICENSE", notices / "Gearsystem.txt")
    shutil.copyfile(ROOT / "native/cores/mgba/licenses/blip_buf-LGPL-2.1.txt", notices / "LGPL-2.1.txt")
    for file, title in [(deps + "/miniz/miniz.c", "miniz"), (core + "/libretro.h", "libretro"),
                        ("src/audio/Blip_Buffer.cpp","Blip_Buffer"),("src/audio/emu2413/emu2413.c","YM2413")]:
        body = (source / file).read_text(encoding="utf-8")
        first = re.search(r"/\*.*?\*/", body, re.S)
        (notices / (title + ".txt")).write_text(first.group() + "\n", encoding="utf-8")
    files.append("GIT-COMMIT")
    (BASE / "source-files.sha256").write_text("".join(
        hashlib.sha256((BASE / "upstream" / name).read_bytes()).hexdigest() + "  upstream/" + name + "\n"
        for name in sorted(files)),encoding="utf-8")
    archive = git("archive","--format=tar", PIN)
    provenance = dict(schemaVersion=1,id="gearsystem",version="2026.12.4+d89cf70",commit=PIN,
                      upstream=URL,license="GPL-3.0-or-later",
                      sourceArchive=dict(method="Pinned Git archive",sha256=hashlib.sha256(archive).hexdigest()))
    (BASE / "provenance.json").write_text(json.dumps(provenance,indent=2)+"\n")


if __name__ == "__main__":
    main()
