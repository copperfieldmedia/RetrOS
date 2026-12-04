"""Apache-2.0. Collect public Maven source archives/POMs for the pinned APK runtime inventory.

This downloads source material only, into ignored artifacts; it never executes it.
"""
import argparse
from concurrent.futures import ThreadPoolExecutor
import hashlib
import json
from pathlib import Path
import urllib.error
import urllib.request
import zipfile
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument("--output", type=Path, default=ROOT / "artifacts/source-compliance/runtime-sources")
parser.add_argument("--additional-inventory", type=Path, help="Also include resolved debug/runtime dependencies from the Gradle inventory task")
args = parser.parse_args()
inventory_path = ROOT / "app/src/main/assets/licenses/runtime-inventory.json"
inventory_bytes = inventory_path.read_bytes()
inventory = json.loads(inventory_bytes)
args.output.mkdir(parents=True, exist_ok=True)
additional = None
if args.additional_inventory:
    additional_bytes = args.additional_inventory.read_bytes()
    additional = {"path": "additional-runtime-inventory.json", "sha256": hashlib.sha256(additional_bytes).hexdigest()}
    (args.output / additional["path"]).write_bytes(additional_bytes)
    merged = {tuple(entry[k] for k in ("group", "name", "version")): entry for entry in json.loads(additional_bytes)}
    # Retain reviewed licence metadata for coordinates in the bundled release inventory.
    merged.update({tuple(entry[k] for k in ("group", "name", "version")): entry for entry in inventory})
    inventory = list(merged.values())

def sha(data):
    return hashlib.sha256(data).hexdigest()

def fetch(url, destination):
    if destination.is_file():
        return destination.read_bytes()
    request = urllib.request.Request(url, headers={"User-Agent": "RetrOS-source-compliance/1"})
    with urllib.request.urlopen(request, timeout=45) as response:
        data = response.read(64 * 1024 * 1024 + 1)
    if len(data) > 64 * 1024 * 1024:
        raise ValueError("Source archive exceeded size limit")
    destination.parent.mkdir(parents=True, exist_ok=True)
    destination.write_bytes(data)
    return data

def collect(entry):
    group, name, version = (entry[k] for k in ("group", "name", "version"))
    relative = Path(*group.split(".")) / name / version
    repositories = (["https://dl.google.com/dl/android/maven2/"] if group.startswith("androidx.")
                    else ["https://repo.maven.apache.org/maven2/"])
    result = {"coordinate": f"{group}:{name}:{version}", "licenses": entry.get("licenses", []), "files": []}
    for suffix in (".pom", "-sources.jar"):
        filename = f"{name}-{version}{suffix}"
        target = args.output / relative / filename
        failure = None
        for repository in repositories:
            url = repository + relative.as_posix() + "/" + filename
            try:
                data = fetch(url, target)
                if suffix == ".pom" and not result["licenses"]:
                    pom = ET.fromstring(data)
                    namespace = {"m": "http://maven.apache.org/POM/4.0.0"}
                    result["licenses"] = [{"name": item.findtext("m:name", default="", namespaces=namespace),
                                           "url": item.findtext("m:url", default="", namespaces=namespace)}
                                          for item in pom.findall("m:licenses/m:license", namespace)]
                if suffix.endswith(".jar"):
                    with zipfile.ZipFile(target) as archive:
                        for item in archive.infolist():
                            path = Path(item.filename)
                            if path.is_absolute() or ".." in path.parts or path.suffix.lower() in {".class", ".so", ".dll", ".exe", ".apk"}:
                                raise ValueError("Source archive contains an unsafe or executable entry")
                        if archive.testzip() is not None:
                            raise ValueError("Source archive CRC failed")
                result["files"].append({"path": (relative / filename).as_posix(), "url": url, "bytes": len(data), "sha256": sha(data)})
                failure = None
                break
            except urllib.error.HTTPError as error:
                failure = f"HTTP {error.code}"
        if failure:
            result.setdefault("missing", []).append({"artifact": filename, "reason": failure})
    return result

with ThreadPoolExecutor(max_workers=6) as pool:
    results = list(pool.map(collect, inventory))
results.sort(key=lambda item: item["coordinate"])
report = {"schemaVersion": 1, "runtimeInventorySha256": sha(inventory_bytes),
          "scope": "Published preferred source archives and dependency POMs for every pinned runtime Maven artifact; not build-tool binaries.",
          "dependencies": results}
if additional:
    report["additionalRuntimeInventory"] = additional
(args.output / "source-index.json").write_text(json.dumps(report, indent=2, sort_keys=True) + "\n", encoding="utf-8")
missing = [entry for entry in results if entry.get("missing")]
print(f"Collected source metadata for {len(results)} runtime artifacts; {len(missing)} need source review.")
for entry in missing:
    print(entry["coordinate"], ", ".join(item["artifact"] + ": " + item["reason"] for item in entry["missing"]))
if missing:
    raise SystemExit(2)
