"""Normalize the supplied, straight-line SVG artwork for both native path renderers."""
from pathlib import Path
import argparse
import re
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("source_directory", type=Path, help="Folder containing n64.svg and gamecube.svg")
options = parser.parse_args()
for name in ("n64", "gamecube"):
    source = options.source_directory / (name + ".svg")
    svg = ET.parse(source).getroot()
    x, y, width, height = map(float, svg.attrib["viewBox"].split())
    scale = 100 / max(width, height)
    ox, oy = (100 - width * scale) / 2, (100 - height * scale) / 2
    paths = []
    for path in svg.findall("{http://www.w3.org/2000/svg}path"):
        assert path.attrib["transform"] == "matrix(1,0,0,-1,0,0)"
        tokens = re.findall(r"[MLZmlz]|-?(?:\d+\.?\d*|\.\d+)", path.attrib["d"])
        out, i = [], 0
        while i < len(tokens):
            token = tokens[i]
            if token.upper() in ("M", "L", "Z"):
                out.append(token.upper()); i += 1
            else:
                px, py = float(token), -float(tokens[i + 1])
                out.append(f"{(px-x)*scale+ox:.5f},{(py-y)*scale+oy:.5f}"); i += 2
        paths.append('  <path d="' + " ".join(out) + '"/>')
    output = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round">\n' + "\n".join(paths) + "\n</svg>\n"
    (root / "shared/gaming-background" / (name + ".svg")).write_text(output, encoding="utf-8")
    print(f"Normalized {name}: {len(paths)} original paths")
