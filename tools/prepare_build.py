#!/usr/bin/env python3
"""Fail early when the Android ARMv7 build or JNI bridge drifts out of sync."""
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[1]


def source(path: str) -> str:
    file_path = ROOT / path
    if not file_path.is_file():
        raise SystemExit(f"Required build source is missing: {path}")
    return file_path.read_text(encoding="utf-8")


gradle = source("app/build.gradle.kts")
cmake = source("app/src/main/cpp/CMakeLists.txt")
kotlin_bridge = source("app/src/main/java/com/arick/androidlocalllmlab/NativeLlmBridge.kt")
native_bridge = source("app/src/main/cpp/bridge.cpp")

checks = [
    ("Android 11 minimum SDK", "minSdk = 30" in gradle),
    ("Android 11 native platform", "-DANDROID_PLATFORM=android-30" in gradle),
    ("32-bit ARM ABI filter", 'abiFilters += "armeabi-v7a"' in gradle),
    ("ARMv7 CPU target", "set(GGML_CPU_ARM_ARCH armv7-a" in cmake),
    ("AArch64 disabled for this build", "set(GGML_CPU_AARCH64 OFF" in cmake),
]
for label, passed in checks:
    if not passed:
        raise SystemExit(f"Build configuration check failed: {label}")

declared = set(re.findall(r"external\s+fun\s+(\w+)\s*\(", kotlin_bridge))
exported = set(re.findall(
    r"Java_com_arick_androidlocalllmlab_NativeLlmBridge_(\w+)\s*\(",
    native_bridge,
))
missing = sorted(declared - exported)
if missing:
    raise SystemExit("JNI declarations missing native implementations: " + ", ".join(missing))

print(
    "Source audit passed: Android API 30+, armeabi-v7a, ARMv7 llama.cpp, "
    f"and {len(declared)} JNI methods are present."
)
