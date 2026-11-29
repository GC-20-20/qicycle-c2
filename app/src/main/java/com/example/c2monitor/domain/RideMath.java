package com.example.c2monitor.domain;

/** 骑行数学口径：距离积分、GPS 质量、平滑、平均速度、自动暂停迟滞。 */
public final class RideMath {
    public static final double PAUSE_KMH = 0.5;
    public static final long PAUSE_MS = 15_000L;
    public static final double RESUME_KMH = 2.0;
    public static final long RESUME_MS = 5_000L;
    public static final float GPS_ACCURACY_MAX_M = 25f;

    private RideMath() {}

    public static double distanceDeltaKm(double speedKmh, long dtMs) {
        if (dtMs <= 0 || dtMs > 5000) return 0;
        double v = Math.max(0, Math.min(90, speedKmh));
        return v * dtMs / 3_600_000.0;
    }

    public static boolean gpsAcceptable(float accuracyM, float distanceM, double impliedSpeedKmh) {
        return accuracyM <= GPS_ACCURACY_MAX_M && distanceM >= 3f && impliedSpeedKmh <= 90.0;
    }

    public static double ema(double prev, double raw, double alpha) {
        return alpha * raw + (1 - alpha) * prev;
    }

    public static double haversineMeters(double lat1, double lng1, double lat2, double lng2) {
        final double r = 6371000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * r * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    public static double avgMovingKmh(double distanceKm, long movingMs) {
        return movingMs > 0 ? distanceKm * 3_600_000.0 / movingMs : 0;
    }

    /** 经过均速：距离 / wall-clock 经过时间（含暂停）。 */
    public static double avgElapsedKmh(double distanceKm, long elapsedMs) {
        return elapsedMs > 0 ? distanceKm * 3_600_000.0 / elapsedMs : 0;
    }

    /** 暂停态仍需参与 tick，用于检测自动恢复；但不积分、不落库。 */
    public static boolean stateAllowsTick(String state) {
        return "RECORDING".equals(state) || "PAUSED".equals(state);
    }

    public static boolean shouldPause(double speedKmh, long lowSpeedMs) {
        return speedKmh <= PAUSE_KMH && lowSpeedMs >= PAUSE_MS;
    }

    public static boolean shouldResume(double speedKmh, long movingMs) {
        return speedKmh > RESUME_KMH && movingMs >= RESUME_MS;
    }
}
