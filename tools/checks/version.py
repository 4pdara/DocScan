"""The version is written in several places, and a release goes out only when they agree. With --publish, also: is this
push to main one that GitHub would build, test on five emulators and then refuse, because that version is already out?
That happened on 27 November 2026 (1.4.1), and it uses about 35 of the month's minutes."""

import re
import subprocess
import sys
from pathlib import Path

import yaml

RELEASE = Path(".github/workflows/scanner-release.yml")
gradle = Path("app/build.gradle.kts").read_text(encoding="utf-8")
workflow = RELEASE.read_text(encoding="utf-8")
name = re.search(r'phoneRelease -> "([\d.]+)"', gradle).group(1)
code = re.search(r"versionCode = (\d+)", gradle).group(1)

if len(sys.argv) > 1 and sys.argv[1] == "--publish":
    there, sha = sys.argv[2:]
    settings = yaml.safe_load(workflow)
    paths = (settings.get("on") or settings[True])["push"]["paths"]
    changed = subprocess.run(["git", "diff", "--name-only", there, sha], capture_output=True, text=True, check=True).stdout.split()
    starts = [f for f in changed if any(f == p or (p.endswith("/**") and f.startswith(p[:-2])) for p in paths)]
    if not starts:
        sys.exit(0)
    found = subprocess.run(["git", "ls-remote", "--tags", "origin", f"refs/tags/scanner-v{name}"], capture_output=True, text=True)
    if found.returncode:
        sys.exit("version: could not ask the remote which versions are out")
    if found.stdout.strip():
        sys.exit(f"version: {name} is already published. Pushing {starts[0]} to main would build and test for about 35 minutes\n"
                 "and then refuse to publish. Give the app a new version first, or push to a work branch.")
    print(f"note: this push to main publishes version {name} for phones")
    sys.exit(0)

problems = []


def same(where, found, wanted):
    if set(found) != {wanted}:
        problems.append(f"{where}: {', '.join(sorted(set(found))) or 'nothing'}, and the app is {wanted}")


same("app/build.gradle.kts, versionName", re.findall(r'"([\d.]+)(?:-[a-z-]+)?"', re.search(r"versionName = when \{(.*?)\}", gradle, re.S).group(1)), name)
# Comments tell of older versions.
lines = re.sub(r"(?m)^\s*#.*$", "", workflow)
same("scanner-release.yml, versions", re.findall(r"(?:DocScan |DocScan-|scanner-v|RELEASE_|versionName='|version_name=')(\d+\.\d+\.\d+)", lines), name)
same("scanner-release.yml, version code", re.findall(r"(?:versionCode='|version_code=)(\d+)", lines), code)
device = re.sub(r"(?m)^\s*#.*$", "", Path(".github/scanner-device-check.sh").read_text(encoding="utf-8"))
same("scanner-device-check.sh, versions", re.findall(r"(?:DocScan-|versionName=)(\d+\.\d+\.\d+)", device), name)
if not Path(f"docs/RELEASE_{name}_HE.md").is_file():
    problems.append(f"docs/RELEASE_{name}_HE.md is missing, and the release uses it as its notes")
if f"**הגרסה הנוכחית: {name}.**" not in Path("README.md").read_text(encoding="utf-8"):
    problems.append(f"README.md does not say that the current version is {name}")
print("\n".join(problems) or f"version {name} ({code}) is the same everywhere")
sys.exit(1 if problems else 0)
