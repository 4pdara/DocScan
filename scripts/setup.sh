#!/usr/bin/env bash
# Prepares a fresh clone: turns the git hooks on and installs what scripts/check.sh needs.
# Safe to run again: what is already installed is skipped.
set -euo pipefail
cd "$(dirname "$0")/.."

git config core.hooksPath .githooks

# install <directory that is filled> <files that decide what is installed> -- <command>
install() {
  local stamp="$1/.setup-stamp" want files=()
  shift
  while [ "$1" != "--" ]; do files+=("$1"); shift; done
  shift
  want="$(git hash-object "${files[@]}" | tr '\n' ' ')"
  [ "$(cat "$stamp" 2>/dev/null || true)" = "$want" ] && return
  echo "setup: ${files[0]}"
  rm -f "$stamp"
  "$@"
  printf '%s' "$want" >"$stamp"
}
node_install() { (cd tools/checks && npm ci --no-audit --no-fund --loglevel=error); }
python_install() {
  local py=python3
  command -v "$py" >/dev/null || py=python
  "$py" -m venv tools/checks/.venv
  local bin=tools/checks/.venv/bin
  [ -d "$bin" ] || bin=tools/checks/.venv/Scripts
  "$bin/python" -m pip install --quiet --disable-pip-version-check -r tools/checks/requirements.txt
}
# The same tools as .github/workflows/scanner-release.yml. Only in a cloud session, whose machine is new every time.
android_install() {
  local sdk="$HOME/android-sdk" zip
  if [ ! -x "$sdk/cmdline-tools/latest/bin/sdkmanager" ]; then
    zip=$(mktemp -d)
    curl -fsS --retry 3 -o "$zip/tools.zip" https://dl.google.com/android/repository/commandlinetools-linux-13114758_latest.zip
    echo "7ec965280a073311c339e571cd5de778b9975026cfcbe79f2b1cdcb1e15317ee  $zip/tools.zip" | sha256sum --check --status
    unzip -q "$zip/tools.zip" -d "$zip"
    mkdir -p "$sdk/cmdline-tools"
    mv "$zip/cmdline-tools" "$sdk/cmdline-tools/latest"
    rm -rf "$zip"
  fi
  if [ ! -f "$sdk/platforms/android-36/android.jar" ] || [ ! -x "$sdk/build-tools/35.0.0/aapt2" ]; then
    echo "setup: Android SDK"
    (set +o pipefail; yes 2>/dev/null | "$sdk/cmdline-tools/latest/bin/sdkmanager" --licenses >/dev/null 2>&1)
    "$sdk/cmdline-tools/latest/bin/sdkmanager" "platform-tools" "platforms;android-36" "build-tools;35.0.0" >/dev/null 2>&1
  fi
  [ -f local.properties ] || echo "sdk.dir=$sdk" >local.properties
  mkdir -p "$HOME/.gradle/init.d"
  cp tools/checks/cloud-mirror.gradle "$HOME/.gradle/init.d/"
}

install tools/checks/node_modules tools/checks/package-lock.json tools/checks/package.json -- node_install
install tools/checks/.venv tools/checks/requirements.txt -- python_install
if [ "${CLAUDE_CODE_REMOTE:-}" = "true" ] && [ -z "${ANDROID_HOME:-}" ]; then android_install; fi
if [ -z "${ANDROID_HOME:-}" ] && [ ! -f local.properties ]; then
  echo "setup: no Android SDK found. Open the project once in Android Studio, or set ANDROID_HOME."
fi
echo "setup: ready, git hooks are on"
