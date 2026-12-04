"""Publish an APK, Windows installer and matching source as one verified GitHub Release."""
# SPDX-License-Identifier: Apache-2.0
import argparse
import hashlib
import json
import re
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
APK = "RetrOS.apk"
INSTALLER = "RetrOS-Companion-Setup-x64.exe"
SOURCE = "retros-corresponding-source.zip"


def digest(path):
    value = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(4 * 1024 * 1024), b""):
            value.update(block)
    return value.hexdigest()


def run(*command):
    return subprocess.check_output(command, cwd=ROOT, text=True, encoding="utf-8").strip()


def publish(args):
    if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9_.-]*", args.tag):
        raise ValueError("Use a version tag such as v0.3.0-preview.1")
    if not re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+", args.repo):
        raise ValueError("Use an owner/repository name")
    files = {APK: args.apk.resolve(), INSTALLER: args.installer.resolve(), SOURCE: args.source.resolve()}
    for name, path in files.items():
        if path.name != name or not path.is_file() or not 0 < path.stat().st_size < 2 * 1024**3:
            raise ValueError(f"Expected the release file {name}, smaller than 2 GiB")
    notes = args.notes.resolve(strict=True)
    if run("git", "status", "--porcelain", "--untracked-files=normal"):
        raise ValueError("Publish from a clean checkout of the public release tag")
    base = f"repos/{args.repo}"
    commit = run("git", "rev-parse", "HEAD")
    tag_ref = json.loads(run("gh", "api", f"{base}/git/ref/tags/{args.tag}"))["object"]
    while tag_ref["type"] == "tag":
        tag_ref = json.loads(run("gh", "api", f"{base}/git/tags/{tag_ref['sha']}"))["object"]
    if tag_ref["type"] != "commit" or tag_ref["sha"] != commit:
        raise ValueError("The published Git tag must point at this checkout")

    subprocess.run([sys.executable, str(ROOT / "scripts/package-corresponding-source.py"), "verify",
                    str(files[SOURCE]), "--root", str(ROOT), "--check-workspace", "--apk", str(files[APK])], check=True)
    with tempfile.TemporaryDirectory(prefix="retros-release-") as temporary:
        hashes = {name: digest(path) for name, path in files.items()}
        sums = Path(temporary) / "SHA256SUMS.txt"
        sums.write_bytes("".join(f"{value}  {name}\n" for name, value in hashes.items()).encode("ascii"))
        files[sums.name] = sums
        hashes[sums.name] = digest(sums)

        view = ["gh", "release", "view", args.tag, "--repo", args.repo, "--json", "databaseId,isDraft,url"]
        lookup = subprocess.run(view, cwd=ROOT, capture_output=True, text=True)
        if lookup.returncode:
            if "release not found" not in lookup.stderr.lower() and "404" not in lookup.stderr:
                raise RuntimeError(lookup.stderr.strip())
            run("gh", "release", "create", args.tag, "--repo", args.repo, "--verify-tag", "--draft",
                "--title", args.title or f"RetrOS {args.tag}", "--notes-file", str(notes))
            release = json.loads(run(*view))
        else:
            release = json.loads(lookup.stdout)
        assets_url = f"{base}/releases/{release['databaseId']}/assets"

        def missing_assets():
            remote = json.loads(run("gh", "api", assets_url + "?per_page=100"))
            checked = set()
            for item in remote:
                name = item["name"]
                if name not in hashes:
                    raise ValueError(f"Unexpected asset on this release: {name}")
                if release["isDraft"] and item["state"] == "starter" and item["size"] == 0:
                    run("gh", "api", "--method", "DELETE", f"{base}/releases/assets/{item['id']}")
                    continue
                if (item["state"] != "uploaded" or item["size"] != files[name].stat().st_size
                        or item.get("digest") != "sha256:" + hashes[name]):
                    raise ValueError(f"The existing {name} differs. Inspect the draft or use a new tag for changed files.")
                checked.add(name)
            return [str(path) for name, path in files.items() if name not in checked]

        missing = missing_assets()
        if missing:
            if not release["isDraft"]:
                raise ValueError("The published release is incomplete. Create a new tag for a replacement release.")
            subprocess.run(["gh", "release", "upload", args.tag, "--repo", args.repo, *missing], check=True)
            if missing_assets():
                raise ValueError("GitHub did not confirm all four release files")
        if release["isDraft"]:
            run("gh", "release", "edit", args.tag, "--repo", args.repo, "--draft=false", "--prerelease=false", "--latest")
            release = json.loads(run(*view))
        print(release["url"], flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("tag")
    parser.add_argument("--repo", default="copperfieldmedia/RetrOS")
    parser.add_argument("--title")
    parser.add_argument("--notes", required=True, type=Path)
    parser.add_argument("--apk", required=True, type=Path)
    parser.add_argument("--installer", required=True, type=Path)
    parser.add_argument("--source", required=True, type=Path)
    try:
        publish(parser.parse_args())
    except (ValueError, OSError, RuntimeError, subprocess.CalledProcessError) as error:
        parser.exit(1, f"Release publication stopped: {error}\n")
