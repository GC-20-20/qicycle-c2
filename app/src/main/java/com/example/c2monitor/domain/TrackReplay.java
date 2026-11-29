package com.example.c2monitor.domain;

import java.util.ArrayList;
import java.util.List;

/** 轨迹回放的纯逻辑：帧过滤、均匀回放索引、方向角。 */
public final class TrackReplay {
    private static final long DEFAULT_DURATION_MS = 25_000L;
    private static final double MIN_STEP_M = 3.0;

    private TrackReplay() {}

    public static final class Sample {
        public final Double lat, lng;
        public final double speedKmh;
        public final int batteryPct;
        public Sample(Double lat, Double lng, double speedKmh, int batteryPct) {
            this.lat = lat; this.lng = lng; this.speedKmh = speedKmh; this.batteryPct = batteryPct;
        }
    }

    public static final class Frame {
        public final double lat, lng, speedKmh;
        public final int batteryPct;
        Frame(double lat, double lng, double speedKmh, int batteryPct) {
            this.lat = lat; this.lng = lng; this.speedKmh = speedKmh; this.batteryPct = batteryPct;
        }
    }

    public static List<Frame> frames(List<Sample> raw) {
        List<Frame> out = new ArrayList<>();
        if (raw == null) return out;
        for (Sample s : raw) {
            if (s == null || s.lat == null || s.lng == null) continue;
            if (!out.isEmpty()) {
                Frame prev = out.get(out.size() - 1);
                if (RideMath.haversineMeters(prev.lat, prev.lng, s.lat, s.lng) < MIN_STEP_M) continue;
            }
            out.add(new Frame(s.lat, s.lng, s.speedKmh, s.batteryPct));
        }
        return out;
    }

    /** 均匀回放：elapsed（含倍速）映射到帧下标，末端钳制。 */
    public static int indexAt(long elapsedMs, int frameCount, long durationMs, float speed) {
        if (frameCount <= 0 || durationMs <= 0 || speed <= 0) return 0;
        long scaled = (long) (elapsedMs * speed);
        long idx = scaled * (frameCount - 1) / durationMs;
        if (idx < 0) idx = 0;
        if (idx >= frameCount) idx = frameCount - 1;
        return (int) idx;
    }

    public static long defaultDurationMs() { return DEFAULT_DURATION_MS; }

    /** 方位角：北 0°，东 90°，南 ±180°，西 -90°。 */
    public static float headingDeg(double lat1, double lng1, double lat2, double lng2) {
        double dLng = Math.toRadians(lng2 - lng1);
        double p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2);
        double y = Math.sin(dLng) * Math.cos(p2);
        double x = Math.cos(p1) * Math.sin(p2) - Math.sin(p1) * Math.cos(p2) * Math.cos(dLng);
        return (float) Math.toDegrees(Math.atan2(y, x));
    }
}
