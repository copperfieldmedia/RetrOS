"""Key a native bundle by its source, toolchain and build instructions."""
import hashlib
import subprocess


def sha256(text):
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def recipe_id(workflow):
    # The native build precedes Android verification. Cache bookkeeping does not compile code.
    try:
        native = workflow.split("\n  native:\n", 1)[1].split("\n  verify:\n", 1)[0]
        before, cache = native.split("      - name: Identify exact native build inputs\n", 1)
        _, after = cache.split("      - name: Restore this exact native build\n", 1)
    except (IndexError, ValueError):
        return sha256(workflow)
    digest = sha256(before + after)
    # These exact compiler instructions were originally keyed with the whole workflow's Git blob.
    if digest == "81e59fe9cd0b5ef650443f57185e32b565e6ed1886aecc000774b822f8dd3176":
        return "40d59bc287c9c4ae8a317be4b760e1695cd1c2a6"
    return digest


if __name__ == "__main__":
    inputs = ("native", "scripts", "gradle", "app/build.gradle.kts", "gradle.properties",
              "build.gradle.kts", "settings.gradle.kts", "app/src/main/assets/core-manifest.json",
              "app/src/main/assets/arcade-catalog.json")
    objects = subprocess.check_output(["git", "rev-parse", *["HEAD:" + name for name in inputs]], text=True).splitlines()
    workflow = subprocess.check_output(["git", "show", "HEAD:.github/workflows/android.yml"], encoding="utf-8")
    print(sha256(",".join([*objects, recipe_id(workflow)])).upper())
