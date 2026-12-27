#!/usr/bin/env python3
"""Check unpacked Android entries without printing keys or payloads."""
import re
import sys
from pathlib import Path
from zipfile import BadZipFile, ZipFile

ROOT = Path(__file__).resolve().parents[1] / "apps/androidApp/build/outputs"
DEBUG_APK = ROOT / "apk/debug/dayfold-android-debug.apk"
RELEASE_AAB = ROOT / "bundle/release/dayfold-android-release.aab"
LOCAL_KEY = b"swip_pub_dayfold_android_dev"
PRODUCTION_KEY = re.compile(rb"swip_pub_[a-zA-Z0-9_-]+_prod")
VENDOR = re.compile(rb"POSTHOG_(?:HOST|PROJECT_KEY)|SENTRY_KOTLIN_EU_DSN|Lio/sentry/|swip_synthetic_canary_")
SWIP_RUNTIME = re.compile(rb"Lworks/sloop/swip/")


def check_archive(path, *, debug):
    found_dex = False
    found_local = False
    with ZipFile(path) as archive:
        for entry in archive.infolist():
            dex = entry.filename.endswith(".dex")
            with archive.open(entry) as stream:
                tail = b""
                while True:
                    block = stream.read(1024 * 1024)
                    if not block:
                        break
                    # Android string resources may be UTF-16. Retain a boundary
                    # window for strings spanning blocks, including in compressed entries.
                    data = tail + block.replace(b"\0", b"")
                    tail = data[-512:]
                    found_dex |= dex
                    found_local |= dex and LOCAL_KEY in data
                    if PRODUCTION_KEY.search(data):
                        raise ValueError("production SWIP source key")
                    if VENDOR.search(data):
                        raise ValueError("SWIP vendor configuration or SDK")
                    if not debug and dex and SWIP_RUNTIME.search(data):
                        raise ValueError("SWIP classes in release DEX")
    if not found_dex:
        raise ValueError("no DEX found")
    if debug and not found_local:
        raise ValueError("missing local debug source")


if __name__ == "__main__":
    try:
        check_archive(DEBUG_APK, debug=True)
        check_archive(RELEASE_AAB, debug=False)
    except (BadZipFile, OSError, ValueError, RuntimeError) as exc:
        sys.exit(f"SWIP artifact check failed: {exc}")
    print("SWIP artifact check passed. Debug uses local provenance. Release DEX is SWIP-free.")
