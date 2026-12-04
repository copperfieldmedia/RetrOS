"""Render the searchable in-app catalogue as the GitHub user guide."""
import argparse
import json
from pathlib import Path

root = Path(__file__).resolve().parents[1]
catalogue = json.loads((root / "shared/help-guide.json").read_text(encoding="utf-8"))
topics = catalogue["topics"]
by_id = {t["id"]: t for t in topics}
assert len(by_id) == len(topics)
lines = ["# RetrOS user guide", "", "Open **Settings → Help** on Android or press **F1** in the Windows companion to read this guide offline.", "", "## First-time setup", ""]
for index, topic_id in enumerate(catalogue["setup"], 1):
    topic = by_id[topic_id]
    lines.append(f"{index}. [{topic['title']}](#{topic_id})")
lines += ["", "## Index", ""]
for section in dict.fromkeys(t["section"] for t in topics):
    entries = [f"[{t['title']}](#{t['id']})" for t in topics if t["section"] == section]
    lines += [f"**{section}**", "", " · ".join(entries), ""]
for t in topics:
    lines += [f'<a id="{t["id"]}"></a>', "", "## " + t["title"], ""]
    lines += [f"{i}. {text}" for i, text in enumerate(t["steps"], 1)]
    if t["links"]:
        lines += ["", " · ".join(f"[{link['label']}]({link['url']})" for link in t["links"])]
    if t["related"]:
        lines += ["", "Related guides  " + " · ".join(f"[{by_id[k]['title']}](#{k})" for k in t["related"])]
    lines += [""]
content = "\n".join(lines)
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--check", action="store_true")
args = parser.parse_args()
target = root / "docs/user-guide.md"
if args.check:
    if target.read_text(encoding="utf-8") != content:
        raise SystemExit("Refresh docs/user-guide.md using scripts/render-user-guide.py")
else:
    target.write_bytes(content.encode("utf-8"))
