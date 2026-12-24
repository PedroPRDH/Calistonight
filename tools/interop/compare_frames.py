# SPDX-License-Identifier: GPL-3.0-only
"""Checks that every frame the client received is byte-identical to one the host sent.

With H.264 the client keeps the zeros that pad the last packet of a frame (Annex B decoders
ignore them), so those are allowed, up to one packet. The synthetic frames never end in zero.

Usage: compare_frames.py HOST_RECORD CLIENT_RECORD MINIMUM_FRAMES
"""
import struct
import sys


def records(path, numbered):
    data = open(path, "rb").read()
    offset = 0
    header = 8 if numbered else 4
    while offset + header <= len(data):
        length = struct.unpack_from(">I", data, offset + header - 4)[0]
        if offset + header + length > len(data):
            break  # cut off mid-write when the process was stopped
        yield data[offset + header:offset + header + length]
        offset += header + length


sent = list(records(sys.argv[1], numbered=False))
received = list(records(sys.argv[2], numbered=True))
index = {frame: position for position, frame in enumerate(sent)}
PACKET = 1500

if len(received) < int(sys.argv[3]):
    sys.exit(f"only {len(received)} frames were received")
positions = []
for number, frame in enumerate(received):
    content = frame.rstrip(b"\0")
    if content not in index or len(frame) - len(content) >= PACKET:
        sys.exit(f"received frame {number} ({len(frame)} bytes) differs from everything sent")
    positions.append(index[content])
missing = positions[-1] - positions[0] + 1 - len(positions)
if positions != sorted(positions) or missing:
    sys.exit(f"frames out of order or missing ({missing} missing)")
print(f"  {len(received)} frames match byte for byte, none missing; "
      f"largest {max(map(len, received))} bytes")
