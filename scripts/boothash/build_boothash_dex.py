#!/usr/bin/env python3
"""Reproducibly compile BootHashExtractor.java into app/src/main/assets/module-template/boothash.dex."""

from __future__ import annotations

import hashlib
import os
import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path


REPO_ROOT = Path(__file__).resolve().parents[2]
SRC_FILE = REPO_ROOT / "scripts" / "boothash" / "com" / "kaorios" / "boothash" / "BootHashExtractor.java"
OUT_DEX = REPO_ROOT / "app" / "src" / "main" / "assets" / "module-template" / "boothash.dex"


def find_sdk_root() -> Path:
    for var in ("ANDROID_SDK_ROOT", "ANDROID_HOME"):
        val = os.environ.get(var, "").strip()
        if val and Path(val).is_dir():
            return Path(val)
    local_props = REPO_ROOT / "local.properties"
    if local_props.is_file():
        for line in local_props.read_text(encoding="utf-8").splitlines():
            line = line.strip()
            if line.startswith("sdk.dir="):
                raw = line.split("=", 1)[1].strip()
                raw = raw.replace(r"\:", ":").replace(r"\\", "\\")
                candidate = Path(raw)
                if candidate.is_dir():
                    return candidate
    raise RuntimeError("Android SDK root not found (set ANDROID_SDK_ROOT, ANDROID_HOME, or local.properties)")


def version_key(name: str) -> tuple[int, ...]:
    nums = [int(x) for x in re.findall(r"\d+", name)]
    return tuple(nums) if nums else (0,)


def find_android_jar(sdk_root: Path) -> Path:
    platforms_dir = sdk_root / "platforms"
    candidates = []
    if platforms_dir.is_dir():
        for child in platforms_dir.iterdir():
            jar = child / "android.jar"
            if child.is_dir() and jar.is_file():
                # Prefer official compact android.jar over giant merged jars if present.
                candidates.append((version_key(child.name), jar))
    if not candidates:
        raise RuntimeError(f"No android.jar found under {platforms_dir}")
    # Sort preferring android-37.2 / android-36.1 / highest official API jar (< 100 MB first).
    candidates.sort(key=lambda item: (0 if item[1].stat().st_size < 100 * 1024 * 1024 else 1, -item[0][0], -(item[0][1] if len(item[0]) > 1 else 0)))
    return candidates[0][1]


def find_d8(sdk_root: Path) -> Path:
    bt_dir = sdk_root / "build-tools"
    candidates = []
    if bt_dir.is_dir():
        for child in bt_dir.iterdir():
            if not child.is_dir():
                continue
            for name in ("d8.bat", "d8") if os.name == "nt" else ("d8",):
                tool = child / name
                if tool.is_file():
                    candidates.append((version_key(child.name), tool))
    if not candidates:
        raise RuntimeError(f"No d8 tool found under {bt_dir}")
    candidates.sort(key=lambda item: item[0], reverse=True)
    return candidates[0][1]


def run_checked(cmd: list[str], label: str) -> None:
    print(f"[{label}] {' '.join(cmd)}")
    proc = subprocess.run(cmd, text=True, capture_output=True)
    if proc.returncode != 0:
        raise RuntimeError(f"{label} failed (rc={proc.returncode}):\n{proc.stdout}\n{proc.stderr}".strip())


def main() -> int:
    if not SRC_FILE.is_file():
        raise RuntimeError(f"Missing source file: {SRC_FILE}")
    javac = shutil.which("javac")
    if not javac:
        raise RuntimeError("javac not found on PATH")

    sdk_root = find_sdk_root()
    android_jar = find_android_jar(sdk_root)
    d8 = find_d8(sdk_root)
    print(f"Using SDK={sdk_root}")
    print(f"Using android.jar={android_jar} ({android_jar.stat().st_size} bytes)")
    print(f"Using d8={d8}")

    with tempfile.TemporaryDirectory(prefix="kaorios-boothash-") as tmp_str:
        tmp = Path(tmp_str)
        classes_dir = tmp / "classes"
        dex_dir = tmp / "dex"
        classes_dir.mkdir(parents=True)
        dex_dir.mkdir(parents=True)

        run_checked(
            [
                javac,
                "-source", "8",
                "-target", "8",
                "-Xlint:-options",
                "-bootclasspath", str(android_jar),
                "-d", str(classes_dir),
                str(SRC_FILE),
            ],
            "javac",
        )

        class_files = sorted(str(p) for p in classes_dir.rglob("*.class"))
        if not class_files:
            raise RuntimeError("javac produced no .class files")

        d8_cmd = [str(d8), "--min-api", "26", "--release", "--lib", str(android_jar), "--output", str(dex_dir), *class_files]
        if os.name == "nt" and d8.suffix.lower() == ".bat":
            d8_cmd = ["cmd", "/c", *d8_cmd]
        run_checked(d8_cmd, "d8")

        built_dex = dex_dir / "classes.dex"
        if not built_dex.is_file():
            raise RuntimeError("d8 did not emit classes.dex")
        dex_bytes = built_dex.read_bytes()
        if not dex_bytes.startswith(b"dex\n"):
            raise RuntimeError("Generated file does not have valid DEX magic")
        for needle in (b"Lcom/kaorios/boothash/BootHashExtractor;", b"trickystore_attestation_key"):
            if needle not in dex_bytes:
                raise RuntimeError(f"Generated DEX missing expected marker: {needle!r}")

        OUT_DEX.parent.mkdir(parents=True, exist_ok=True)
        OUT_DEX.write_bytes(dex_bytes)
        sha256 = hashlib.sha256(dex_bytes).hexdigest()
        print(f"Wrote {OUT_DEX} ({len(dex_bytes)} bytes, sha256={sha256})")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
