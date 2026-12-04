"""SPDX-License-Identifier: Apache-2.0

Create/verify a deterministic, allowlisted corresponding-source candidate.
Never traverses private artifacts, build caches or Git history. Source JARs are
included only through the separately checked public runtime-source inventory.
"""
import argparse
import hashlib
import io
import json
import os
from pathlib import Path, PurePosixPath
import re
import stat
import zipfile
from concurrent.futures import ThreadPoolExecutor

ROOT = Path(__file__).resolve().parents[1]
CORE_NAMES = ("sameboy", "sameboy_previous", "mgba", "mesen", "bsnes", "blastem", "mupen64plus-next", "swanstation", "dolphin", "ppsspp", "flycast", "melonds-ds", "stella2023", "prosystem", "beetle-ngp", "geolith", "play", "armsx2", "mame", "cps2", "eden", "azahar", "gearsystem", "cemu")
PUBLIC_INPUTS = 'native/source-package-public-inputs.json'
ROOT_FILES = {
    ".gitattributes", ".gitignore", "build.gradle.kts", "settings.gradle.kts",
    "gradle.properties", "gradlew", "gradlew.bat", "LICENSE", "README.md",
    "CHANGELOG.md", "CONTRIBUTING.md", "SECURITY.md", "THIRD_PARTY_NOTICES.md",
}
SOURCE_DIRS = ("app", "native", "shared", "display-bridge", "gradle", "windows", "licenses", ".github", "scripts")
DOCS = {
    "ps2-native-handoff.md", "ps2-support.md", "native-install-files.md",
    "library-companion-expansion.md", "native-video-shaders.md",
    "home-studio-core-expansion-plan.md", "home-studio-phase-review.md", "critic-home-studio-final-20261126.md",
    "architecture.md", "adr-unified-emulation.md", "unified-emulation-audit.md", "core-licensing.md",
    "core-licensing-expansion-nes-snes.md", "source-distribution.md", "backup-export-audit.md", "release-signing.md",
    "native-compatibility-matrix.md", "native-release-checklist.md", "user-guide.md",
    "installation.md", "publishing-releases.md", "pc-subsystem.md",
    "controller-touch-controls.md", "external-display-manager.md", "gaming-background.md",
    "native-3d-integration.md", "native-3ds.md", "native-sega-wiiu.md", "native-polish-phase-review.md", "critic-native-polish-final-20261126.md",
    "managed-library-controllers.md", "manual-test-matrix.md", "windows-companion.md", "phase-two-launcher.md",
}
DENIED_PARTS = {".git", ".gradle", ".kotlin", ".cxx", ".idea", "build", "bin", "obj",
                "node_modules", "__pycache__", "artifacts", "local-tools", ".fetchcontent"}
DENIED_NAMES = {"local.properties", "secrets.properties", ".env", "build-validation.json"}
DENIED_SUFFIXES = {".apk", ".aab", ".so", ".dll", ".exe", ".o", ".obj", ".a", ".lib",
    ".class", ".dex", ".pyc", ".pdb", ".jks", ".keystore", ".p12", ".pfx", ".pem", ".key",
    ".pair", ".dpapi", ".gb", ".gbc", ".gba", ".nes", ".fds", ".sfc", ".smc", ".gen", ".mdx",
    ".rom", ".cp2", ".iso", ".chd", ".cue", ".m3u", ".wav", ".sav", ".srm", ".rsave", ".previous",
    ".zip", ".7z", ".rar", ".gz", ".tar", ".bz2", ".xz", ".img", ".dsk", ".pbp", ".cso",
    ".rvz", ".nsp", ".xci", ".nro", ".nca", ".keys", ".a26", ".a78", ".neo", ".ngp", ".ngc",
    ".wad", ".wbfs", ".dol", ".elf", ".smd", ".log", ".sms", ".gg", ".sg", ".mv",
    ".wud", ".wua", ".wux", ".rpx", ".tik", ".tmd"}
SECRET = re.compile(rb"-----BEGIN (?:RSA |EC |OPENSSH |DSA )?PRIVATE KEY-----|\b(?:ghp_|github_pat_)[A-Za-z0-9_]{30,}|\bAKIA[0-9A-Z]{16}\b")
MANIFEST = "source-manifest.json"

def sha(data):
    return hashlib.sha256(data).hexdigest()

def file_digest(path):
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(4 * 1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest()

def checkout_root(path):
    root = str(path.resolve())
    if os.name == "nt" and not root.startswith("\\\\?\\"):
        root = "\\\\?\\UNC\\" + root[2:] if root.startswith("\\\\") else "\\\\?\\" + root
    return Path(root)


def source_data(paths, transform=lambda data: data):
    """Bound concurrent reads of the large vendored tree; preserve input order."""
    items = list(paths.items())
    def read(item):
        name, path = item
        return name, transform(path.read_bytes())
    with ThreadPoolExecutor(max_workers=8) as workers:
        for offset in range(0, len(items), 256):
            yield from workers.map(read, items[offset:offset + 256])

def json_bytes(value):
    return (json.dumps(value, indent=2, sort_keys=True, ensure_ascii=True) + "\n").encode()

def safe_name(name):
    path = PurePosixPath(name)
    if not name or "\\" in name or ":" in name or path.is_absolute() or ".." in path.parts or "." in path.parts:
        raise ValueError(f"Unsafe archive path: {name}")
    return path

def allowed_source(name,public=()):
    path = safe_name(name)
    if name == "native/cores/cemu/turnip/arm64-v8a/libretros_turnip.so":
        return True
    if name == "native/cores/verify-source.cmake":
        return True
    if len(path.parts)>2 and path.parts[:2]==('native','cores') and path.parts[2] not in CORE_NAMES:
        return False
    if name.startswith('native/cores/stella2023/upstream/test/roms/'):
        return False
    if name.startswith('native/cores/mame/upstream/generated/'):
        return False
    if name in public:return True
    if any(part.lower() in DENIED_PARTS for part in path.parts) or path.name.lower() in DENIED_NAMES:
        return False
    suffix = path.suffix.lower()
    if suffix in DENIED_SUFFIXES:
        return False
    if suffix == ".bin":
        return len(path.parts) == 5 and path.parts[:2] == ("native", "cores") and path.parts[2] in {"sameboy", "sameboy_previous"} and path.parts[3] == "bootroms"
    if suffix == ".jar":
        return name == "gradle/wrapper/gradle-wrapper.jar"
    if suffix == ".db":
        return name == "native/cores/blastem/upstream/rom.db"
    return True

def source_paths(root):
    paths = {root / name for name in ROOT_FILES if (root / name).is_file()}
    for directory in SOURCE_DIRS:
        base = root / directory
        if not base.is_dir():
            raise ValueError(f"Missing source directory: {directory}")
        # Path.walk is not available on the supported Python 3.10.
        import os
        for current, directories, files in os.walk(base, followlinks=False):
            directories[:] = sorted(d for d in directories if d.lower() not in DENIED_PARTS)
            for filename in files:
                path = Path(current) / filename
                name = path.relative_to(root).as_posix()
                if allowed_source(name):
                    if path.is_symlink():
                        raise ValueError(f"Symlink is not a source-package input: {name}")
                    paths.add(path)
    paths.update(root / "docs" / name for name in DOCS if (root / "docs" / name).is_file())
    images = root / "docs/images"
    paths.update(images / name for name in ("companion.png", "console.png"))
    gallery = ("home", "library", "systems", "settings", "achievements", "achievement-badges",
               "game-details", "f-zero-x", "pokemon-ruby", "achievement-connection")
    paths.update(path for name in gallery if (path := images / f"oppo-{name}.webp").is_file())
    paths.add(root / "testing/native/generate-diagnostic.py")
    public=json.loads((root/PUBLIC_INPUTS).read_bytes())
    for record in public['inputs']:
        safe_name(record['path'])
        path=root/record['path']
        if path.is_symlink() or sha(path.read_bytes())!=record['sha256']:raise ValueError('Public source input changed: '+record['path'])
        paths.add(path)
    return sorted(paths, key=lambda path: path.relative_to(root).as_posix())

def check_source_jar(data, name):
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        for entry in archive.infolist():
            safe_name(entry.filename.rstrip("/"))
            if PurePosixPath(entry.filename).suffix.lower() in {".class", ".so", ".dll", ".exe", ".apk", ".dex"}:
                raise ValueError(f"Compiled code inside published source JAR: {name}")
            if entry.file_size > 64 * 1024 * 1024:
                raise ValueError(f"Oversized source JAR entry: {name}")
        if archive.testzip() is not None:
            raise ValueError(f"Corrupt source JAR: {name}")

def check_runtime_sources(files):
    base = "dependency-sources/runtime/"
    index = json.loads(files[base + "source-index.json"])
    runtime = files["app/src/main/assets/licenses/runtime-inventory.json"]
    if index["runtimeInventorySha256"] != sha(runtime):
        raise ValueError("Runtime inventory changed: recollect dependency sources")
    expected = {f"{d['group']}:{d['name']}:{d['version']}" for d in json.loads(runtime)}
    indexed = {base + "source-index.json"}
    if "additionalRuntimeInventory" in index:
        extra = index["additionalRuntimeInventory"]
        safe_name(extra["path"])
        extra_bytes = files[base + extra["path"]]
        if sha(extra_bytes) != extra["sha256"]:
            raise ValueError("Additional runtime dependency inventory hash mismatch")
        expected.update(f"{d['group']}:{d['name']}:{d['version']}" for d in json.loads(extra_bytes))
        indexed.add(base + extra["path"])
    if {d["coordinate"] for d in index["dependencies"]} != expected:
        raise ValueError("Runtime source coordinates do not match the APK inventory")
    for dependency in index["dependencies"]:
        if dependency.get("missing") or len(dependency["files"]) != 2:
            raise ValueError(f"Incomplete runtime source: {dependency['coordinate']}")
        for record in dependency["files"]:
            name = base + record["path"]
            safe_name(name)
            data = files[name]
            if len(data) != record["bytes"] or sha(data) != record["sha256"]:
                raise ValueError(f"Runtime source hash mismatch: {name}")
            if name.endswith("-sources.jar"):
                check_source_jar(data, name)
            elif not name.endswith(".pom"):
                raise ValueError(f"Unexpected runtime source input: {name}")
            indexed.add(name)
    if {name for name in files if name.startswith(base)} != indexed:
        raise ValueError("Unindexed runtime source input")
    return len(expected)

def check_core_sources(files):
    if "native/cores/verify-source.cmake" not in files:
        raise ValueError("Missing shared CMake source-verification helper")
    cores = []
    for core in CORE_NAMES:
        base = f"native/cores/{core}/"
        provenance = json.loads(files[base + "provenance.json"])
        inventory = files[base + "source-files.sha256"].decode()
        for line in inventory.splitlines():
            expected, name = line.split("  ", 1)
            safe_name(name)
            if sha(files[base + name]) != expected:
                raise ValueError(f"Core source hash mismatch: {core}/{name}")
        adapter=base+('adapter/CMakeLists.txt' if core in {'dolphin','eden'} else 'upstream/platforms/android/app/src/main/cpp/CMakeLists.txt' if core=='armsx2' else 'upstream/makefile' if core=='mame' else 'upstream/CMakeLists.txt' if core in {'ppsspp','flycast','melonds-ds','play','azahar','cemu'} else 'CMakeLists.txt')
        if adapter not in files or not any(name.startswith(base + "licenses/") for name in files):
            raise ValueError(f"Missing core build adapter or licence texts: {core}")
        for bootstrap in provenance.get("bootstraps", []):
            data = files[base + "bootroms/" + bootstrap["file"]]
            if sha(data) != bootstrap["sha256"] or len(data) != bootstrap["bytes"]:
                raise ValueError(f"Bootstrap hash mismatch: {core}/{bootstrap['file']}")
        expected_boots = {base + "bootroms/" + boot["file"] for boot in provenance.get("bootstraps", [])}
        if {name for name in files if name.startswith(base + "bootroms/")} != expected_boots:
            raise ValueError(f"Unreviewed bootstrap asset: {core}")
        for notice_inventory in ("notices.sha256", "licenses.sha256"):
            if base + notice_inventory in files:
                for line in files[base + notice_inventory].decode().splitlines():
                    expected, name = line.split("  ", 1)
                    if sha(files[base + name]) != expected:
                        raise ValueError(f"Core notice hash mismatch: {core}/{name}")
        cores.append({"directory": core, "version": provenance["version"], "commit": provenance["commit"],
                      "upstream": provenance["upstream"], "sourceArchive": provenance["sourceArchive"],
                      "license": provenance["license"], "provenanceSha256": sha(files[base + "provenance.json"])})
    return cores

def check_files(files):
    required = {"LICENSE", "THIRD_PARTY_NOTICES.md", "docs/source-distribution.md",
        "native/CMakeLists.txt", "native/host/libretro_host.cpp", "app/build.gradle.kts",
        "licenses/toolchain/android-ndk-r28c-toolchain-NOTICE.txt", "licenses/GPL-3.0.txt",
        "scripts/package-corresponding-source.py", "testing/native/generate-diagnostic.py",
        "native/firmware/spc700/src/assemble.py", "native/firmware/spc700/LICENSE",
        "app/src/main/assets/native-supplies/spc700.hex", "docs/native-install-files.md",
        "app/src/main/java/org/retros/console/emulation/runtime/NativeFirmwareFiles.kt"}
    if required - files.keys():
        raise ValueError(f"Missing mandatory sources/notices: {sorted(required - files.keys())}")
    if len({name.casefold() for name in files}) != len(files):
        raise ValueError("Case-insensitive path collision")
    public={r['path']:r for r in json.loads(files[PUBLIC_INPUTS])['inputs']}
    driver = "native/cores/cemu/turnip/arm64-v8a/libretros_turnip.so"
    expected_driver = json.loads(files["native/cores/cemu/turnip/provenance.json"])["binarySha256"]
    if sha(files[driver]) != expected_driver:
        raise ValueError("Wii U Mesa driver does not match its source receipt")
    for name,record in public.items():
        if not name.startswith('native/cores/') or not any(part in name for part in ('/upstream/','/dependency-sources/')) or sha(files[name])!=record['sha256']:
            raise ValueError('Unverified public source exception: '+name)
    for name, data in files.items():
        safe_name(name)
        if not name.startswith("dependency-sources/runtime/") and not allowed_source(name,public):
            raise ValueError(f"Forbidden private/build/game input: {name}")
        if SECRET.search(data) and not public.get(name,{}).get('publicTestKeyLiteral',False):
            raise ValueError(f"Potential credential in source input: {name}")
    return check_core_sources(files), check_runtime_sources(files)

def create(args):
    root = checkout_root(args.root)
    source_map = {path.relative_to(root).as_posix(): path for path in source_paths(root)}
    print(f"Reading {len(source_map)} source inputs…", flush=True)
    files = dict(source_data(source_map))
    runtime_root = args.runtime_sources or root / "artifacts/source-compliance/runtime-sources"
    index_path = runtime_root / "source-index.json"
    index = json.loads(index_path.read_bytes())
    runtime_paths = ["source-index.json"] + [record["path"] for dependency in index["dependencies"] for record in dependency["files"]]
    if "additionalRuntimeInventory" in index:
        runtime_paths.append(index["additionalRuntimeInventory"]["path"])
    for relative in runtime_paths:
        safe_name(relative)
        files["dependency-sources/runtime/" + relative] = (runtime_root / relative).read_bytes()
    cores, dependencies = check_files(files)
    apk = None
    if args.apk:
        apk = {"sha256": file_digest(args.apk), "bytes": args.apk.stat().st_size,
               "binding": "Publisher supplied APK hash. Confirm build provenance and unchanged source using --check-workspace before distribution."}
    gradle = files["app/build.gradle.kts"].decode()
    version = re.search(r'versionName\s*=\s*"([^"\n]+)"', gradle).group(1)
    manifest = {"schemaVersion": 1, "applicationVersion": version, "status": "prepared-source-candidate",
        "distributionTerms": "GPL-3.0-only obligations for the combined APK; original Apache-2.0 and compatible component licences remain intact.",
        "toolchain": {"androidNdk": "28.2.13676358", "cmake": "3.22.1", "dolphinCmake": "3.31.6", "gradle": "9.3.1", "androidApiMinimum": 26},
        "apk": apk, "cores": cores, "runtimeSourceArtifacts": dependencies,
        "exceptions": ["Hash-pinned open-source replacement bootstraps and Dolphin system resources", "Reviewed upstream source paths and test fixtures in native/source-package-public-inputs.json", "Gradle wrapper build bootstrap", "Verified published source JAR containers"],
        "excluded": ["Git history", "private artifacts and local tool caches", "credentials and signing keys", "build outputs", "user ROMs/firmware/saves", "generated diagnostic game binaries"],
        "files": [{"path": name, "bytes": len(data), "sha256": sha(data)} for name, data in sorted(files.items())]}
    # Fail instead of claiming a coherent snapshot if another worker edited inputs.
    expected = {record["path"]: record["sha256"] for record in manifest["files"]}
    print("Rechecking the workspace snapshot…", flush=True)
    for name, digest in source_data(source_map, sha):
        if digest != expected[name]:
            raise ValueError(f"Workspace changed during snapshot; rerun: {name}")
    files[MANIFEST] = json_bytes(manifest)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    compression = zipfile.ZIP_DEFLATED if args.compress else zipfile.ZIP_STORED
    with zipfile.ZipFile(args.output, "w") as archive:
        for name, data in sorted(files.items()):
            info = zipfile.ZipInfo(name, (1980, 1, 1, 0, 0, 0))
            info.create_system = 3
            mode = 0o755 if name == "gradlew" else 0o644
            info.external_attr = (stat.S_IFREG | mode) << 16
            archive.writestr(info, data, compress_type=compression, compresslevel=5 if args.compress else None)
    digest = file_digest(args.output)
    args.output.with_suffix(args.output.suffix + ".sha256").write_text(f"{digest}  {args.output.name}\n", encoding="ascii")
    args.output.with_suffix(".manifest.json").write_bytes(files[MANIFEST])
    print(f"Created {args.output.name}: {len(manifest['files'])} source inputs, {dependencies} runtime artifacts, SHA256 {digest}")

def verify(args):
    files = {}
    with zipfile.ZipFile(args.archive) as archive:
        total = 0
        for entry in archive.infolist():
            safe_name(entry.filename)
            if entry.filename in files or entry.is_dir() or stat.S_ISLNK(entry.external_attr >> 16):
                raise ValueError("Duplicate, directory or symlink archive entry")
            total += entry.file_size
            if entry.file_size > 64 * 1024 * 1024 or total > 5 * 1024 * 1024 * 1024:
                raise ValueError("Source archive exceeds its verification limit")
            files[entry.filename] = archive.read(entry)
    manifest = json.loads(files.pop(MANIFEST))
    indexed = {record["path"] for record in manifest["files"]}
    if indexed != files.keys() or len(indexed) != len(manifest["files"]):
        raise ValueError("Archive and source manifest entries differ")
    for record in manifest["files"]:
        data = files[record["path"]]
        if len(data) != record["bytes"] or sha(data) != record["sha256"]:
            raise ValueError(f"Source manifest hash mismatch: {record['path']}")
    cores, dependencies = check_files(files)
    if cores != manifest["cores"] or dependencies != manifest["runtimeSourceArtifacts"]:
        raise ValueError("Core/runtime metadata differs from the source manifest")
    if args.apk and (not manifest["apk"] or file_digest(args.apk) != manifest["apk"]["sha256"]):
        raise ValueError("APK does not match the recorded release candidate")
    if args.check_workspace:
        root = checkout_root(args.root)
        current = {path.relative_to(root).as_posix(): path for path in source_paths(root)}
        if current.keys() != {name for name in files if not name.startswith("dependency-sources/")}:
            raise ValueError("Workspace source paths changed since packaging")
        expected = {record["path"]: record["sha256"] for record in manifest["files"]}
        changed = [name for name, digest in source_data(current, sha) if digest != expected[name]]
        if changed:
            raise ValueError(f"Workspace source changed since packaging: {changed}")
    print(f"Verified {len(files)} source inputs, {len(cores)} pinned core trees, {dependencies} runtime source artifacts; APK binding {'present' if manifest['apk'] else 'not yet recorded'}.")

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="command", required=True)
    package = sub.add_parser("create")
    package.add_argument("--root", type=Path, default=ROOT)
    package.add_argument("--runtime-sources", type=Path)
    package.add_argument("--output", type=Path, default=ROOT / "artifacts/source-compliance/retros-corresponding-source.zip")
    package.add_argument("--apk", type=Path)
    package.add_argument("--compress", action="store_true", help="Deflate the source ZIP for a downloadable release.")
    audit = sub.add_parser("verify")
    audit.add_argument("archive", type=Path)
    audit.add_argument("--root", type=Path, default=ROOT)
    audit.add_argument("--check-workspace", action="store_true")
    audit.add_argument("--apk", type=Path)
    args = parser.parse_args()
    try:
        create(args) if args.command == "create" else verify(args)
    except (ValueError, KeyError, OSError, zipfile.BadZipFile) as error:
        parser.exit(2, f"Source package verification failed: {error}\n")

if __name__ == "__main__":
    main()
