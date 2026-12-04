"""Apache-2.0: deterministic host-side wrapper for the pinned BlastEm generator."""
import argparse
import os
from pathlib import Path
import subprocess
import sys

parser = argparse.ArgumentParser()
parser.add_argument("source", type=Path)
parser.add_argument("output", type=Path)
args = parser.parse_args()
source, output = args.source.resolve(), args.output.resolve()
output.mkdir(parents=True, exist_ok=True)
generator_environment = os.environ.copy()
# Upstream emits flag assignments by iterating Python sets. Pin their order.
generator_environment["PYTHONHASHSEED"] = "0"

def write_if_changed(path, data):
    if not path.exists() or path.read_bytes() != data:
        path.write_bytes(data)

for cpu, dispatch in (("m68k", "call"), ("z80", "call"), ("sh2", "call"), ("upd78k2", "call")):
    header = output / f"{cpu}.h"
    previous_header = header.read_bytes() if header.exists() else None
    previous_stat = header.stat() if header.exists() else None
    result = subprocess.run(
        [sys.executable, str(source / "cpu_dsl.py"), "-d", dispatch, str(source / f"{cpu}.cpu")],
        cwd=output, check=True, stdout=subprocess.PIPE, env=generator_environment,
    )
    write_if_changed(output / f"{cpu}.c", result.stdout.replace(b"\r\n", b"\n"))
    # The upstream generator writes its header into cwd; normalize text newlines.
    write_if_changed(header, header.read_bytes().replace(b"\r\n", b"\n"))
    if previous_stat and previous_header == header.read_bytes():
        os.utime(header, ns=(previous_stat.st_atime_ns, previous_stat.st_mtime_ns))
for name in ("rom.db", "systems.cfg"):
    data = (source / name).read_bytes() + b"\0"
    symbol = name.replace(".", "_") + "_data"
    lines = [f"const char {symbol}[] = {{"]
    lines.extend("  " + ",".join(f"0x{byte:02x}" for byte in data[i:i+32]) + "," for i in range(0, len(data), 32))
    lines.append("};\n")
    write_if_changed(output / f"{name}.c", "\n".join(lines).encode("utf-8"))

# Preserve the original source unchanged; produce a clearly marked build copy.
system = (source / "system.c").read_text(encoding="utf-8")
old_include = '#include "laseractive.h"'
old_case = '\tcase SYSTEM_LASERACTIVE:\n\t\treturn &(alloc_laseractive(media, opts))->header;'
if system.count(old_include) != 1 or system.count(old_case) != 1:
    raise RuntimeError("Pinned LaserActive exclusion no longer matches; re-audit source")
system = system.replace(old_include, "/* RetrOS: LaserActive and its unaudited OSD font are excluded. */")
system = system.replace(old_case, '\tcase SYSTEM_LASERACTIVE:\n\t\treturn NULL; /* RetrOS: unsupported system, no font dependency. */')
system = "/* Modified by RetrOS contributors on 2026-11-20: exclude LaserActive.\n * This derivative retains upstream GPL-3.0-or-later terms. */\n" + system
write_if_changed(output / "system.c", system.encode("utf-8"))
