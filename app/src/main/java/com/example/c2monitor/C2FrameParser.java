package com.example.c2monitor;

/** 纯函数：SLIP 解码 + CRC 校验 + 0x86 判帧；其他命令一律不解析。 */
public final class C2FrameParser {
    private String lastHex = null;
    private boolean lastCrcValid;

    public C2StatusFrame parse(byte[] raw, long nowMs) {
        return parseDecoded(C2Protocol.slipDecode(raw), nowMs);
    }

    /** 已解码帧入口：调用方已做 SLIP 解码时可复用，避免重复计算。 */
    public C2StatusFrame parseDecoded(byte[] d, long nowMs) {
        boolean crcOk = d != null && d.length >= 4 && C2Protocol.crcValid(d);
        // 只有 0x86 状态帧才算“数据新鲜”；版本查询等应答帧不能刷新 BLE 新鲜度。
        lastCrcValid = crcOk && (d[1] & 0xFF) == C2Protocol.STATUS_CMD;
        if (!crcOk) return null;

        String h = C2Protocol.hex(d);
        if (h.equals(lastHex)) return null;
        lastHex = h;

        if ((d[1] & 0xFF) != C2Protocol.STATUS_CMD || d.length < 3) return null;
        int pct = d[2] & 0xFF;
        double kmh = d.length > 3 ? (d[3] & 0xFF) / 4.0 : 0;
        int b4 = d.length > 4 ? (d[4] & 0xFF) : 0;
        return new C2StatusFrame(pct, kmh, b4, nowMs);
    }

    /** 新连接/新行程边界清除去重状态，首帧不能被上一段相同数据吞掉。 */
    public void reset() { lastHex = null; lastCrcValid = false; }

    public String lastHex() { return lastHex; }
    /** 最近一次 parseDecoded 的 CRC 结果，供调用方复用，避免重复计算。 */
    public boolean lastCrcValid() { return lastCrcValid; }
}
