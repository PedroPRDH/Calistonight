#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Checks that the host read what sendInput() of moonlight_client.c sent."""
import sys

EXPECTED = [
    "MouseMove(dx=5, dy=-3)",
    "MousePosition(x=100, y=200, width=1279, height=719)",
    "MouseButton(button=3, pressed=true)",
    "MouseButton(button=3, pressed=false)",
    "Scroll(amount=120, horizontal=false)",
    "Scroll(amount=-120, horizontal=true)",
    "Key(code=65, pressed=true, modifiers=1)",
    "Key(code=65, pressed=false, modifiers=0)",
    "Text(text=hola)",
    "Touch(action=DOWN, pointerId=7, x=0.25, y=0.5, pressure=1.0)",
    "Touch(action=UP, pointerId=7, x=0.25, y=0.5, pressure=0.0)",
    "Gamepad(index=0, activeMask=1, buttons=4097, leftTrigger=255, rightTrigger=10, "
    "leftX=32767, leftY=-32768, rightX=100, rightY=-100)",
]

with open(sys.argv[1]) as file:
    received = file.read().splitlines()
# Channels are independent, so events of different kinds may arrive reordered.
missing = [event for event in EXPECTED if event not in received]
if missing:
    print("\n".join(received))
    sys.exit(f"input not received: {missing}")
print(f"  {len(EXPECTED)} kinds of input arrived intact")
