#!/usr/bin/env bash
# All the quality checks in one command. The pre-push hook runs this same file.
#   scripts/check.sh           secrets, forbidden files, Python bugs, workflow files, and one version everywhere (seconds)
#   scripts/check.sh --app     the same, and the app: compiles, unit tests, Android Lint
#   scripts/check.sh --full    the same, builds the APK and the emulator tests, and looks up the libraries' known problems
# The emulator tests themselves run on GitHub (scanner-release.yml). Nothing here changes a tracked file or publishes.
# Runs every step even after a failure.
set -uo pipefail
cd "$(dirname "$0")/.."

mode=${1:-}
bin=tools/checks/node_modules/.bin
py=$PWD/tools/checks/.venv/bin/python
[ -x "$py" ] || py=$PWD/tools/checks/.venv/Scripts/python.exe
export PYTHONDONTWRITEBYTECODE=1
# Git sets these for a hook; tools started from here must not inherit them.
unset GIT_DIR GIT_INDEX_FILE GIT_WORK_TREE GIT_PREFIX
logs=$(mktemp -d)
trap 'rm -rf "$logs"' EXIT
names=()
pids=()

if [ ! -d tools/checks/node_modules ] || [ ! -x "$py" ]; then
  echo "check: the checks are not installed. Run: bash scripts/setup.sh" >&2
  exit 1
fi

# The steps do not depend on each other, so they run side by side.
step() {
  names+=("$1")
  local log="$logs/$((${#names[@]} - 1))"
  shift
  "$@" >"$log" 2>&1 &
  pids+=($!)
}

secrets() {
  git grep -Ilz '' | xargs -0 "$bin/secretlint" --secretlintrc tools/checks/secretlintrc.json --no-glob --no-gitignore
}
files() { git ls-files -z | "$py" tools/checks/files.py; }
# Without the phone signing key: these builds are never the ones that are published.
gradle() { env -u SCANNER_KEYSTORE -u SCANNER_KEYSTORE_PASSWORD ./gradlew --console=plain -q --continue "$@"; }
app() {
  # Tests and lint do not read the text-recognition models, so a push does not wait for their server (Hugging Face).
  local tasks=(testDebugUnitTest lintDebug -x prepareOcrAssets)
  [ "$mode" = "--full" ] && tasks=(testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest)
  gradle "${tasks[@]}" || return
  "$py" tools/checks/lint.py || return
  [ "$mode" = "--full" ] || return 0
  gradle :app:dependencies --configuration releaseRuntimeClasspath >"$logs/libraries.txt" || return
  "$py" tools/checks/dependencies.py "$logs/libraries.txt"
}

step "secrets" secrets
step "files that must not be in git" files
step "lint: python" "$py" -m ruff check --no-cache --config tools/checks/ruff.toml tools research
step "workflows" "$py" tools/checks/workflows.py
step "version" "$py" tools/checks/version.py
case $mode in
  --app) step "app: unit tests and lint" app ;;
  --full) step "app: unit tests, lint, APK, libraries" app ;;
esac

failed=()
for i in "${!names[@]}"; do
  if wait "${pids[$i]}"; then
    echo "ok    ${names[$i]}"
  else
    echo "FAIL  ${names[$i]}"
    grep -v '^Picked up _\?JAVA' "$logs/$i" | tail -n 60 | sed 's/^/      /'
    failed+=("${names[$i]}")
  fi
done

if [ ${#failed[@]} -gt 0 ]; then
  echo "check: failed: ${failed[*]}" >&2
  exit 1
fi
echo "check: all passed"
