"""Generate chip names, lengths and CRCs from the exact CPS-2 driver in the APK."""
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "native/cores/cps2/upstream/src/mame/drivers/cps2.cpp"
OUTPUT = ROOT / "app/src/main/assets/cps2-catalog.json"


def main():
    text = re.sub(r"/\*.*?\*/|//[^\n]*", "", SOURCE.read_text(encoding="utf-8-sig"), flags=re.S)
    parents = dict(re.findall(r"^GAME\(\s*\d+,\s*(\w+),\s*(\w+)", text, re.M))
    sets = []
    for name, body in re.findall(r"ROM_START\(\s*(\w+)\s*\)(.*?)ROM_END", text, re.S):
        if name not in parents or parents[name] != "0" and parents[name] not in parents or "NO_DUMP" in body:
            continue
        chips = []
        for line in body.splitlines():
            line = line.strip()
            if re.match(r"ROMX?_LOAD", line):
                match = re.search(r'\(\s*"([^"]+)",\s*\w+,\s*(0x[\da-fA-F]+),.*?CRC\(([\da-fA-F]{8})\)', line)
                if not match:
                    raise ValueError(line)
                chip, size, crc = match.groups()
                chips.append([chip, int(size, 16), crc.lower()])
            elif line.startswith(("ROM_CONTINUE", "ROM_IGNORE")):
                chips[-1][1] += int(re.findall(r"0x[\da-fA-F]+", line)[-1], 16)
        if not chips or len({c[0] for c in chips}) != len(chips):
            raise ValueError(name)
        sets.append([name, chips])
    OUTPUT.write_text(json.dumps({"sets": sorted(sets)}, separators=(",", ":")) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
