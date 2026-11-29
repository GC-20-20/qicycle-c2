package com.example.c2monitor.debug;

/** 只用于调试/演示：生成一段虚拟骑行样本，不触碰 BLE 或真实记录。 */
public final class DebugRide {
    private DebugRide() {}

    public static final class Sample {
        public final long tMs;
        public final double speedKmh;
        public final double lat, lng;
        public final int batteryPct, pulseRaw;
        public final boolean moving;
        public Sample(long tMs, double speedKmh, double lat, double lng,
                      int batteryPct, int pulseRaw, boolean moving) {
            this.tMs = tMs; this.speedKmh = speedKmh; this.lat = lat; this.lng = lng;
            this.batteryPct = batteryPct; this.pulseRaw = pulseRaw; this.moving = moving;
        }
    }

    /** 3 分钟示例：起步 -> 巡航 -> 停车 -> 恢复，含 GPS 轨迹。 */
    public static Sample[] samples() {
        int n = 180;
        Sample[] out = new Sample[n];
        double lat = 30.6500, lng = 104.0700;
        for (int i = 0; i < n; i++) {
            double speed;
            if (i < 10) speed = i * 1.2;
            else if (i < 80) speed = 12 + 2 * Math.sin(i / 8.0);
            else if (i < 110) speed = 0;
            else speed = 8 + 4 * Math.sin((i - 110) / 10.0);
            boolean moving = speed > 0.5;
            if (moving) {
                double dKm = speed / 3600.0; // 每秒
                lat += dKm / 111.195;
                lng += dKm / (111.195 * Math.cos(Math.toRadians(lat)));
            }
            int batt = 89 - i / 100;
            int pulse = moving ? (int) (speed * 4) : 0;
            out[i] = new Sample(i * 1000L, speed, lat, lng, batt, pulse, moving);
        }
        return out;
    }
}
