"""Files that must never be in this repository (AGENTS.md): other people's apps and decompiled code, native libraries,
signing keys, and models that were not made here. Reads the paths from stdin, separated by zero bytes, so that the
pre-commit hook can ask about the staged files alone."""

import re
import sys
from pathlib import PurePosixPath

# Made in this project, and the build checks its fingerprint (app/build.gradle.kts).
ALLOWED = {"app/src/main/assets/pagenet/pagenet-v1.onnx", "gradle/wrapper/gradle-wrapper.jar"}
KINDS = {
    "an app package": r"\.(apk|apks|apkm|xapk|aab|idsig)$",
    "decompiled or compiled app code": r"\.(dex|odex|vdex|smali|jar|aar|class)$",
    "a native library": r"\.(so|dll|dylib|a)$|\.so\.\d",
    "a signing key": r"\.(jks|keystore|p12|pfx|pem|key|pk8)$",
    "a model or its weights": r"\.(onnx|tflite|pt|pth|ckpt|safetensors|mnn|ncnn|param|traineddata|h5)$",
    "a file of secrets": r"(^|/)(\.env(\..+)?|local\.properties|google-services\.json|service-account.*\.json)$",
}

problems = []
paths = [p for p in sys.stdin.buffer.read().decode("utf-8").split("\0") if p]
for path in paths:
    if path in ALLOWED or PurePosixPath(path).name == ".env.example":
        continue
    for what, pattern in KINDS.items():
        if re.search(pattern, path, re.IGNORECASE):
            problems.append(f"{path}: {what} does not go into git (AGENTS.md)")
            break
print("\n".join(problems) or f"{len(paths)} files, none of a forbidden kind")
sys.exit(1 if problems else 0)
