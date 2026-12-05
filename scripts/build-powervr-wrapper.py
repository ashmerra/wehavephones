"""Regenerate the PowerVR single-device library from the pinned guest wrapper (Python 3.14+)."""
from hashlib import sha256
from pathlib import Path
import tarfile

root = Path(__file__).resolve().parents[1] / "app/src/main"
with tarfile.open(root / "assets/graphics_driver/wrapper.tzst") as archive:
    library = bytearray(archive.extractfile("usr/lib/libvulkan_wrapper.so").read())
if sha256(library).hexdigest() != "fd7e6efc219b63017dab830ccfb58f36d141faaa45b81bf128c7a2e85d0de7dd":
    raise ValueError("Review enumerate_physical_device in the new wrapper first")
# enumerate_physical_device passes the device array capacity in w8.
offset = 0xD0C20 - 0x4000
assert library[offset:offset + 4] == bytes.fromhex("08 02 80 52")  # mov w8, #16
library[offset:offset + 4] = bytes.fromhex("28 00 80 52")  # mov w8, #1
(root.parent / "modernWine/jniLibs/arm64-v8a/libwhp_powervr_wrapper.so").write_bytes(library)
