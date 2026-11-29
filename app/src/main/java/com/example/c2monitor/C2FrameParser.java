package com.example.c2monitor;

/** 纯函数：SLIP 解码 + CRC 校验 + 0x86 判帧；其他命令一律不解析。 */
public final class C2FrameParser {
    private String lastHex = null;

    public C2StatusFrame parse(byte[] raw, long nowMs) {
        byte[] d = C2Protocol.slipDecode(raw);
        if (d == null || d.length < 4 || !C2Protocol.crcValid(d)) return null;

        String h = C2Protocol.hex(d);
        if (h.equals(lastHex)) return null;
        lastHex = h;

        if ((d[1] & 0xFF) != C2Protocol.STATUS_CMD || d.length < 3) return null;
        int pct = d[2] & 0xFF;
        double kmh = d.length > 3 ? (d[3] & 0xFF) / 4.0 : 0;
        int b4 = d.length > 4 ? (d[4] & 0xFF) : 0;
        return new C2StatusFrame(pct, kmh, b4, nowMs);
    }

    public String lastHex() { return lastHex; }
}
