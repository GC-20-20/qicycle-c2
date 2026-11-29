package com.example.c2monitor;

import java.util.Locale;

/**
 * C2/EC2 协议工具：常量与 SLIP/CRC/HEX 处理。
 * 从 MainActivity 原样搬迁，语义不变（实车 0x86 精简帧已验证）。
 */
public final class C2Protocol {
    public static final String SERVICE_UUID = "aa210001-2a75-43c8-9d6f-d757468c80e9";
    public static final String NOTIFY_UUID = "aa210004-2a75-43c8-9d6f-d757468c80e9";
    public static final String CCCD_UUID = "00002902-0000-1000-8000-00805f9b34fb";
    public static final String TARGET_NAME = "C2";
    public static final int STATUS_CMD = 0x86;

    private C2Protocol() {}

    // CRC-CCITT-FALSE，poly 0x1021 init 0xFFFF，无反射无 xorout
    public static int crc16(byte[] data) {
        int crc = 0xFFFF;
        for (byte bb : data) {
            crc ^= (bb & 0xFF) << 8;
            for (int i = 0; i < 8; i++) {
                crc = ((crc << 1) & 0xFFFF) ^ ((crc & 0x8000) != 0 ? 0x1021 : 0);
            }
        }
        return crc & 0xFFFF;
    }

    /** SLIP 解码：先去尾部 0xC0，再反转义 DB DC / DB DD。 */
    public static byte[] slipDecode(byte[] data) {
        if (data.length == 0) return null;
        int len = data.length;
        if ((data[len - 1] & 0xFF) == 0xC0) len--;
        byte[] out = new byte[len * 2];
        int n = 0;
        boolean esc = false;
        for (int i = 0; i < len; i++) {
            int v = data[i] & 0xFF;
            if (esc) {
                if (v == 0xDC) out[n++] = (byte) 0xC0;
                else if (v == 0xDD) out[n++] = (byte) 0xDB;
                else out[n++] = (byte) v;
                esc = false;
            } else if (v == 0xDB) {
                esc = true;
            } else {
                out[n++] = (byte) v;
            }
        }
        return java.util.Arrays.copyOf(out, n);
    }

    public static boolean crcValid(byte[] decoded) {
        if (decoded == null || decoded.length < 2) return false;
        int got = ((decoded[decoded.length - 2] & 0xFF) << 8) | (decoded[decoded.length - 1] & 0xFF);
        return got == crc16(java.util.Arrays.copyOf(decoded, decoded.length - 2));
    }

    public static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format(Locale.US, "%02x", x & 0xFF));
        return sb.toString();
    }
}
