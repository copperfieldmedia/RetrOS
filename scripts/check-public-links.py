"""Check relative links and heading fragments in the published GitHub guides."""
import re
import subprocess
from functools import lru_cache
from pathlib import Path
from posixpath import dirname, normpath, join
from urllib.parse import unquote, urlsplit

ROOT = Path(__file__).resolve().parents[1]
LINK = re.compile(r"\]\(([^\s()]+)\)")


@lru_cache(maxsize=None)
def anchors(path):
    body = (ROOT / path).read_text(encoding="utf-8")
    result = set(re.findall(r'(?:id|name)="([^"]+)"', body))
    for heading in re.findall(r"^#{1,6}\s+(.+)$", body, re.MULTILINE):
        base = re.sub(r"[^\w -]", "", heading.strip().lower()).replace(" ", "-")
        slug, suffix = base, 0
        while slug in result:
            suffix += 1
            slug = f"{base}-{suffix}"
        result.add(slug)
    return result


def main():
    tracked = set(subprocess.check_output(["git", "ls-files", "-z"], cwd=ROOT).decode().split("\0"))
    guides = sorted(p for p in tracked if p.endswith(".md") and ("/" not in p or dirname(p) == "docs"))
    errors = []
    count = 0
    for guide in guides:
        for line_no, line in enumerate((ROOT / guide).read_text(encoding="utf-8").splitlines(), 1):
            for match in LINK.finditer(line):
                link = urlsplit(match.group(1))
                if link.scheme or link.netloc:
                    continue
                count += 1
                target = normpath(join(dirname(guide), unquote(link.path))) if link.path else guide
                if target not in tracked or (target.endswith(".md") and link.fragment and unquote(link.fragment) not in anchors(target)):
                    errors.append(f"{guide}:{line_no}  {match.group(1)}")
    if errors:
        raise SystemExit("\n".join(errors))
    print(f"Verified {count} local links across {len(guides)} public guides.")


if __name__ == "__main__":
    main()
