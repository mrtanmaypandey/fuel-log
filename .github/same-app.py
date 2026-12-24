"""Is a signed app an exact copy of the unsigned one? python3 same-app.py signed.apk unsigned.apk

F-Droid publishes our signed file only if its own build from the source matches it byte for byte.
"""
import struct
import sys


def parts(path):
    data = open(path, "rb").read()
    end = data.rfind(b"PK\5\6")
    directory = files_end = struct.unpack("<I", data[end + 16:end + 20])[0]
    if data[directory - 16:directory] == b"APK Sig Block 42":
        files_end = directory - struct.unpack("<Q", data[directory - 24:directory - 16])[0] - 8
    return data[:files_end], data[directory:end], data[end:end + 16] + data[end + 20:]


signed, unsigned = parts(sys.argv[1]), parts(sys.argv[2])
# Signing fills up the last block of 4096 bytes with zeros.
padded = unsigned[0] + bytes(-len(unsigned[0]) % 4096)
if signed[0] not in (unsigned[0], padded) or signed[1:] != unsigned[1:]:
    sys.exit("DIFFERENT: F-Droid could not publish this file")
print("Exact copy")
