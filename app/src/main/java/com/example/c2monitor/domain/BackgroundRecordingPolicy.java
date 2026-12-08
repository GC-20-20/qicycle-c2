package com.example.c2monitor.domain;

/** 后台恢复策略；GPS 重试使用 elapsedRealtime，跨午夜和校时不影响重试。 */
public final class BackgroundRecordingPolicy {
    private BackgroundRecordingPolicy() {}

    public static final long GPS_RETRY_MS = 30_000L;
    public static final long GPS_ACQUISITION_MS = 120_000L;

    public static boolean shouldRestartGps(long now, long lastRequest, long lastFix,
                                           boolean subscribed, boolean needed) {
        if (!needed) return false;
        if (lastRequest < 0) return true;
        // 注册失败 30 秒后重试；成功注册后给冷启动搜星完整窗口。
        // 重新注册后仍保留的旧 fix 不能缩短这次搜星窗口。
        long retryMs = subscribed && lastFix < lastRequest ? GPS_ACQUISITION_MS : GPS_RETRY_MS;
        if (now - lastRequest < retryMs) return false;
        return !subscribed || lastFix < 0 || now - lastFix >= GPS_RETRY_MS;
    }

    public static boolean needsCpu(String state, String pauseReason, boolean autoEnabled,
                                   boolean finishPending, boolean connected,
                                   double speedKmh, long frameAgeMs) {
        if ("RECORDING".equals(state) || finishPending) return true;
        boolean fresh = connected && frameAgeMs >= 0 && frameAgeMs <= 5000;
        if ("PAUSED".equals(state)) {
            // 手动暂停无需计时；自动暂停仍有停稳收尾或 >2 km/h 持续 5 秒的恢复任务。
            return "AUTO".equals(pauseReason) && (autoEnabled || (fresh && speedKmh > RideMath.RESUME_KMH));
        }
        return "IDLE".equals(state) && autoEnabled && fresh && speedKmh >= AutoRideLogic.AUTO_START_KMH;
    }

    public static boolean needsGps(String state, long nowElapsed, long preparationUntilElapsed) {
        return RideMath.stateAllowsTick(state) || nowElapsed < preparationUntilElapsed;
    }

    public static long monitorDelayMs(String state, boolean connected, double speedKmh,
                                      long frameAgeMs, boolean gpsNeeded) {
        if (RideMath.stateAllowsTick(state) || (connected && frameAgeMs >= 0 && frameAgeMs <= 5000
                && speedKmh > RideMath.PAUSE_KMH)) return 1000;
        return gpsNeeded ? 10_000 : 60_000;
    }

    public static boolean canStartLocation(int sdk, boolean fineGranted,
                                          boolean backgroundGranted, boolean visibleActivity) {
        return fineGranted && (sdk < 30 || backgroundGranted || visibleActivity);
    }
}
