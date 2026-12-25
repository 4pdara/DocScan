#!/usr/bin/env bash
# Proves that the hooks stop what they should: breaks a throwaway copy of the repository in one way at a time and tries a
# real commit and a real push to a throwaway remote. Run it after changing .githooks/, scripts/ or tools/checks/.
#   selftest.sh          everything but the app itself (seconds)
#   selftest.sh --app    also a push with a failing unit test and one with a new Lint finding (some minutes)
# Needs scripts/setup.sh first.
set -uo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
with_app=${1:-}
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
export GIT_AUTHOR_NAME=selftest GIT_AUTHOR_EMAIL=selftest@localhost
export GIT_COMMITTER_NAME=selftest GIT_COMMITTER_EMAIL=selftest@localhost

# A copy of the files as they are on disk now, with its own remote.
make_copy() {
  local dir="$tmp/$1"
  git init -q --bare "$dir.git"
  mkdir "$dir"
  (cd "$root" && git ls-files -z --cached --others --exclude-standard | xargs -0 cp --parents -t "$dir")
  cp "$root/local.properties" "$dir/" 2>/dev/null
  cp -R "$root/tools/checks/node_modules" "$dir/tools/checks/node_modules"
  ln -s "$root/tools/checks/.venv" "$dir/tools/checks/.venv"
  cd "$dir" || exit 1
  git init -q -b main && echo /tools/checks/.venv >>.git/info/exclude
  git add -A && git commit -q -m base
  git remote add origin "$dir.git" && git push -q origin main 2>/dev/null
  git config core.hooksPath .githooks
}
# Built here from parts, so this file does not itself look like it holds a key.
fake_key() { printf 'AI%s%s' "za" "$(printf 'Ab3dE%.0s' 1 2 3 4 5 6 7)"; }

failed=0
expect() { # expect <passes|stopped> <what> <command...>
  local want=$1 what=$2 got=passes
  shift 2
  "$@" >>out.log 2>&1 || got=stopped
  if [ "$got" = "$want" ]; then echo "ok    $what: $want"; else
    echo "FAIL  $what: expected $want, got $got"
    tail -n 25 out.log | sed 's/^/      /'
    failed=1
  fi
}
says() { grep -qF -- "$1" out.log; }
commit() { git add -A -- app docs research README.md .github && git commit -m "$1"; }
push() { git push origin "HEAD:${1:-main}"; }
remote_unchanged() { [ "$(git --git-dir="$PWD.git" rev-parse main)" = "$(git rev-parse HEAD~1)" ]; }
app_version() { sed -n 's/.*phoneRelease -> "\([0-9.]*\)".*/\1/p' app/build.gradle.kts; }

case_clean() {
  echo "note" >>docs/note.md
  expect passes "clean change, commit" commit clean
  expect passes "clean change, push" push
}
# One push with a fault for every quick check: each has to be named.
case_broken() {
  printf 'def broken():\n    return missing_name\n' >research/broken.py
  printf 'on: push\njobs:\n  a:\n    runs-on: ubuntu-latest\n    steps: []\n' >.github/workflows/broken.yml
  sed -i "s/$(app_version)/9.9.9/" README.md
  expect passes "broken files, commit" commit broken
  expect stopped "broken files, push" push
  expect passes "broken files, nothing reached the remote" remote_unchanged
  for what in "FAIL  lint: python" "FAIL  workflows" "FAIL  version"; do
    expect passes "broken files, reported: $what" says "$what"
  done
}
case_forbidden() {
  local f
  for f in docs/other.so docs/classes.dex docs/model.tflite docs/scanner-signing.p12; do
    echo x >"$f"
    git add -f "$f"
    expect stopped "forbidden file $f, commit" git commit -m forbidden
    git rm -q --cached "$f"
  done
  git add -f docs/other.so && git commit -q --no-verify -m bypass
  expect stopped "forbidden file, push after a commit that skipped the hook" push
}
case_secret() {
  echo "key: $(fake_key)" >docs/leak.md
  expect stopped "secret, commit" commit secret
  expect stopped "secret, its value is not printed" says "$(fake_key)"
  git add docs && git commit -q --no-verify -m bypass
  expect stopped "secret, push after a commit that skipped the hook" push
  expect stopped "secret, its value is not printed on push" says "$(fake_key)"
}
# A change in the app, pushed to main with a version that is already out.
case_published() {
  git --git-dir="$PWD.git" tag "scanner-v$(app_version)" main
  echo "// a harmless comment" >>app/src/main/java/com/docscan/rebuild/data/ScanSettings.kt
  expect passes "app change with a published version, commit" commit app
  expect stopped "app change with a published version, push to main" push
  expect passes "app change with a published version, the reason is given" says "is already published"
  expect passes "app change with a published version, nothing reached the remote" remote_unchanged
}
# Two pushes to a work branch, one after the other: the second uses what the first compiled.
case_app() {
  local test=app/src/test/java/com/docscan/rebuild/BrokenTest.kt
  printf 'package com.docscan.rebuild\nclass BrokenTest { @org.junit.Test fun breaks() { org.junit.Assert.assertEquals(1, 2) } }\n' >$test
  expect passes "failing unit test, commit" commit test
  expect stopped "failing unit test, push" push work
  expect passes "failing unit test, named" says "BrokenTest"
  git rm -q $test
  printf 'package com.docscan.rebuild\nobject NewFinding { fun time() = java.text.SimpleDateFormat("yyyy") }\n' >app/src/main/java/com/docscan/rebuild/NewFinding.kt
  expect passes "new lint finding, commit" commit lint
  expect stopped "new lint finding, push" push work
  expect passes "new lint finding, named" says "SimpleDateFormat app/src/main/java/com/docscan/rebuild/NewFinding.kt"
}

cases=(clean broken forbidden secret published)
[ "$with_app" = "--app" ] && cases+=(app)
pids=()
for name in "${cases[@]}"; do
  (make_copy "$name" && "case_$name" && exit $failed) &
  pids+=($!)
done
result=0
for pid in "${pids[@]}"; do wait "$pid" || result=1; done
[ $result -eq 0 ] && echo "selftest: all passed" || echo "selftest: failed" >&2
exit $result
