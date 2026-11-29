#!/usr/bin/env python3
"""Compute/verify C2 EC2 BLE frames using the CRC16+SLIP scheme extracted from the APK.

No phone required. Run: python src/verify_frames.py
"""
from __future__ import annotations


def crc16(data: bytes, crc: int = 0xFFFF) -> int:
    """CRC-CCITT-FALSE: poly 0x1021, init 0xFFFF, no reflect, no xorout.

    Equivalent to CRCUtil.crc16([B I) in the APK. Verified against the
    standard check vector: b"123456789" -> 0x29B1.
    """
    for b in data:
        crc ^= b << 8
        for _ in range(8):
            crc = ((crc << 1) & 0xFFFF) ^ (0x1021 if crc & 0x8000 else 0)
    return crc & 0xFFFF


def slip_encode(data: bytes) -> bytes:
    out = bytearray()
    for b in data:
        if b == 0xC0:
            out += b"\xdb\xdc"
        elif b == 0xDB:
            out += b"\xdb\xdd"
        else:
            out.append(b)
    out.append(0xC0)
    return bytes(out)


def frame(payload: bytes) -> tuple[bytes, bytes]:
    c = crc16(payload)
    body = payload + bytes([c >> 8, c & 0xFF])
    return body, slip_encode(body)


def main() -> None:
    assert crc16(b"123456789") == 0x29B1, "CRC implementation is wrong"
    commands = {
        "AssemblyVersionQuery": bytes([0x00, 0x22]),
        "ReceiveErrorLog": bytes([0x00, 0x8A, 0x00, 0x01]),
        "SynRunHistory": bytes([0x00, 0x83]),
        "SynRunHistory1": bytes([0x00, 0x84]),
        "SynchroTime request": bytes([0x00, 0x82]),
        "startTransport": bytes([0x00, 0x2E, 0x00, 0x01]),
        "PROBE status (not statically confirmed)": bytes([0x00, 0x24, 0x00, 0x01]),
    }
    print("CRC self-test: PASS (123456789 -> 29B1)\n")
    for name, payload in commands.items():
        body, wire = frame(payload)
        print(f"{name}\n  payload+CRC : {body.hex(' ')}\n  on-wire     : {wire.hex(' ')}")


if __name__ == "__main__":
    main()
