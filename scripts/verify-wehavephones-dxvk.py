#!/usr/bin/env python3
"""Verify the native graphics DLLs used by ARM64 WoW before packaging."""

import io
from pathlib import Path
import re
import subprocess
import sys
import tarfile


MAIN = Path(__file__).resolve().parents[1] / "app/src/main"
ARM64 = 0xAA64


def machine(data):
    offset = int.from_bytes(data[60:64], "little")
    if data[:2] != b"MZ" or offset < 64 or data[offset:offset + 4] != b"PE\0\0":
        raise ValueError("invalid PE header")
    return int.from_bytes(data[offset + 4:offset + 6], "little")


def verify_archive(path):
    raw = subprocess.check_output(["zstd", "-dc", str(path)])
    with tarfile.open(fileobj=io.BytesIO(raw)) as archive:
        for dll in ("system32/dxgi.dll", "system32/d3d11.dll"):
            entries = [entry for entry in archive if entry.name.removeprefix("./").lower() == dll]
            if len(entries) != 1 or not entries[0].isfile():
                raise ValueError(f"{path}: expected one {dll}")
            with archive.extractfile(entries[0]) as stream:
                if machine(stream.read()) != ARM64:
                    raise ValueError(f"{path}: {dll} must be ARM64 for WoW")


def verify():
    source = (MAIN / "java/com/wehavephones/core/DefaultVersion.java").read_text(encoding="utf-8")
    constants = dict(re.findall(r'String (DXVK\w*)\s*=\s*"([^"]+)"', source))
    verify_archive(MAIN / "assets/dxwrapper" / f"dxvk-{constants['DXVK']}.tzst")
    verify_archive(MAIN / "assets" / constants["DXVK_ARM64_OVERLAY"])


if __name__ == "__main__":
    try:
        verify()
    except (OSError, ValueError, KeyError, tarfile.TarError, subprocess.CalledProcessError) as error:
        sys.exit(f"[verify-wehavephones-dxvk] FAIL: {error}")
    print("[verify-wehavephones-dxvk] Verified ARM64 DXGI and D3D11 in the default DXVK and overlay")
