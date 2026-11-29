package com.example.c2monitor;

/** 实车验证的 C2 0x86 状态帧值对象。 */
public final class C2StatusFrame {
    public final int batteryPct;
    public final double speedKmh;
    public final int pulseRaw;
    public final long receivedAtMs;

    public C2StatusFrame(int batteryPct, double speedKmh, int pulseRaw, long receivedAtMs) {
        this.batteryPct = batteryPct;
        this.speedKmh = speedKmh;
        this.pulseRaw = pulseRaw;
        this.receivedAtMs = receivedAtMs;
    }
}
