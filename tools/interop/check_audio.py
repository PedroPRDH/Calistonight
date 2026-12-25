#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Checks the decoded sound: 440 Hz on the front left, 880 Hz on the front right, silence elsewhere."""
import array
import math
import sys


def power(samples, frequency):
    """Goertzel: the strength of one frequency."""
    coefficient = 2 * math.cos(2 * math.pi * frequency / 48000)
    previous = before = 0.0
    for sample in samples:
        previous, before = sample + coefficient * previous - before, previous
    return (previous * previous + before * before - coefficient * previous * before) / len(samples) ** 2


path, channels = sys.argv[1], int(sys.argv[2])
pcm = array.array("h")
with open(path, "rb") as file:
    pcm.frombytes(file.read())
# The middle second, clear of the start and the end of the stream.
frames = len(pcm) // channels
if frames < 2 * 48000:
    sys.exit(f"only {frames / 48000:.2f} s of audio arrived")
start = frames // 2 - 24000
for channel in range(channels):
    samples = pcm[start * channels + channel : (start + 48000) * channels : channels]
    if channel < 2:
        wanted, other = (440, 880) if channel == 0 else (880, 440)
        if power(samples, wanted) < 100 * power(samples, other) or max(samples) < 4000:
            sys.exit(f"channel {channel} does not carry {wanted} Hz")
    elif max(abs(sample) for sample in samples) > 200:
        sys.exit(f"channel {channel} should be silent")
print(f"  {frames / 48000:.2f} s of audio on {channels} channels carry the expected tones")
