"""Compares Android Lint's report with the findings that were there before these checks (lint-known.json): a new finding
stops the push, an old one does not. Lint itself still stops on every error, as it does for a release.
  python tools/checks/lint.py            compare
  python tools/checks/lint.py --record   write lint-known.json again; only to take out findings that were fixed"""

import json
import sys
import xml.etree.ElementTree as ET
from collections import Counter
from pathlib import Path

REPORT = Path("app/build/reports/lint-results-debug.xml")
KNOWN = Path("tools/checks/lint-known.json")
# These change when somebody else publishes a new version, not when this code changes.
OUTSIDE = {"GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi"}

found = Counter()
where = {}
for issue in ET.parse(REPORT).getroot().iter("issue"):
    if issue.get("id") in OUTSIDE:
        continue
    location = issue.find("location")
    file = Path(location.get("file")) if location is not None else Path("app")
    if file.is_absolute():
        file = file.relative_to(Path.cwd()) if file.is_relative_to(Path.cwd()) else Path(file.name)
    key = f"{issue.get('id')} {file.as_posix()}"
    found[key] += 1
    line = location.get("line") if location is not None else None
    where.setdefault(key, []).append(f"{file.as_posix()}:{line}: {issue.get('id')}: {issue.get('message')}")

if "--record" in sys.argv:
    KNOWN.write_text(json.dumps(dict(sorted(found.items())), indent=1, ensure_ascii=False) + "\n", encoding="utf-8")
    print(f"recorded {sum(found.values())} findings")
    sys.exit(0)

known = json.loads(KNOWN.read_text(encoding="utf-8"))
new = {k: n for k, n in found.items() if n > known.get(k, 0)}
for key, count in new.items():
    print(f"{key}: {count} now, {known.get(key, 0)} before. All of them:")
    print("\n".join("  " + w for w in where[key]))
print(f"{sum(found.values())} findings, {len(new)} kinds of new ones")
sys.exit(1 if new else 0)
