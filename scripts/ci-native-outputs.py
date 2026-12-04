"""Join this workflow's native builds and check the resulting Android package."""
import argparse
import json
import shutil
import tarfile
import zipfile
from pathlib import Path, PurePosixPath

ROOT = Path(__file__).resolve().parents[1]
BUNDLES = {
    "arcade-core": "buildEmbeddedArcade",
    "eden-core": "buildEmbeddedSwitch",
    "expanded-cores": "buildExpandedNativeCores",
    "armsx2": "buildEmbeddedArmsx2",
    "azahar-core": "buildEmbeddedAzahar",
    "cemu-core": "buildEmbeddedCemu",
    "dolphin": "buildEmbeddedDolphin",
}
FLYCAST_VERSION = PurePosixPath("native/cores/flycast/upstream/core/version.h")


def restore():
    incoming = ROOT / "artifacts/ci-native"
    if {p.stem for p in incoming.glob("*.tar")} != set(BUNDLES):
        raise ValueError("A native build artifact is missing or unexpected")
    exclusions = []
    for bundle, task in BUNDLES.items():
        prefix = PurePosixPath("app/build/generated", bundle)
        libraries = 0
        seen = set()
        with tarfile.open(incoming / f"{bundle}.tar") as archive:
            for member in archive:
                path = PurePosixPath(member.name)
                header = bundle == "expanded-cores" and path == FLYCAST_VERSION
                if (path.is_absolute() or ".." in path.parts or "\\" in member.name or ":" in member.name
                        or not (path.is_relative_to(prefix) or header) or path in seen):
                    raise ValueError(f"Unexpected member in {bundle}: {member.name}")
                seen.add(path)
                if member.isdir():
                    continue
                if not member.isfile():
                    raise ValueError(f"Expected a regular file: {member.name}")
                dest = ROOT.joinpath(*path.parts)
                dest.parent.mkdir(parents=True, exist_ok=True)
                with archive.extractfile(member) as source, dest.open("wb") as output:
                    shutil.copyfileobj(source, output)
                if path.parent == prefix / "jniLibs/arm64-v8a" and path.suffix == ".so":
                    with dest.open("rb") as binary:
                        if binary.read(4) != b"\x7fELF":
                            raise ValueError(f"Invalid Android library in {bundle}: {path.name}")
                    libraries += 1
        if not libraries or (bundle == "expanded-cores" and FLYCAST_VERSION not in seen):
            raise ValueError(f"Incomplete native build: {bundle}")
        exclusions.extend(["-x", ":app:" + task])
        print(f"{bundle}: restored {libraries} ARM64 libraries")
    (incoming / "gradle-exclusions.txt").write_text("\n".join(exclusions) + "\n", encoding="utf-8")


def check_apk(apk):
    with zipfile.ZipFile(apk) as package:
        cores = json.loads(package.read("assets/core-manifest.json"))["cores"]
        expected = {f"lib/{abi}/{core['libraryName']}" for core in cores for abi in core["abis"]}
        for name in sorted(expected):
            with package.open(name) as binary:
                if binary.read(4) != b"\x7fELF":
                    raise ValueError(f"Invalid packaged library: {name}")
    print(f"Verified {len(expected)} core libraries against the packaged manifest.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("restore")
    commands.add_parser("check-apk").add_argument("apk", type=Path)
    args = parser.parse_args()
    if args.command == "restore":
        restore()
    else:
        check_apk(args.apk)
