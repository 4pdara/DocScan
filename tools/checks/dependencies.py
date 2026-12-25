"""Asks the public OSV database whether the libraries that go into the phone app have known security problems. Only the
names and versions of public libraries are sent. Needs the list that Gradle writes:
  ./gradlew -q :app:dependencies --configuration releaseRuntimeClasspath > <file>; python tools/checks/dependencies.py <file>"""

import json
import re
import sys
import urllib.request
from pathlib import Path

text = Path(sys.argv[1]).read_text(encoding="utf-8")
libraries = set()
for group, name, asked, chosen in re.findall(r"--- ([\w.-]+):([\w.-]+)(?::([\w.+-]+))?(?: -> ([\w.+-]+))?", text):
    if chosen or asked:
        libraries.add((f"{group}:{name}", chosen or asked))
libraries = sorted(libraries)
if len(libraries) < 20:
    sys.exit(f"only {len(libraries)} libraries in the list; Gradle did not write it as expected")
body = json.dumps({"queries": [{"package": {"ecosystem": "Maven", "name": n}, "version": v} for n, v in libraries]}).encode()
request = urllib.request.Request("https://api.osv.dev/v1/querybatch", body, {"Content-Type": "application/json"})
with urllib.request.urlopen(request, timeout=30) as answer:
    results = json.load(answer)["results"]
bad = [(n, v, [x["id"] for x in r["vulns"]]) for (n, v), r in zip(libraries, results, strict=True) if r.get("vulns")]
for name, version, ids in bad:
    print(f"{name} {version}: {', '.join('https://osv.dev/' + i for i in ids)}")
print(f"{len(libraries)} libraries, {len(bad)} with a known security problem")
sys.exit(1 if bad else 0)
