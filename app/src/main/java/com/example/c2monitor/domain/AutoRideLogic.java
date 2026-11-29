package com.example.c2monitor.domain;

/** 自动骑行记录的判定口径：阈值、持续时间、手动优先规则。 */
public final class AutoRideLogic {
    private AutoRideLogic() {}

    public static final double AUTO_START_KMH = 8.0;
    public static final long AUTO_START_MS = 10_000L;
    public static final double AUTO_STOP_KMH = 1.0;
    public static final long AUTO_STOP_MS = 120_000L; // 停稳 2 分钟后进入结束确认
    /** BLE 断开达到该时长即自动结束本次记录（用户确认：不要求停稳）。 */
    public static final long DISCONNECT_FINISH_MS = 20_000L;
    public static final long CONFIRM_WINDOW_MS = 10_000L;
    public static final double AWAY_METERS = 80.0;
    public static final long AWAY_MS = 45_000L;
    public static final int AWAY_MIN_POINTS = 5;
    /** 只有停稳达到该时长后，才把当前位置当作“车辆位置”并开始远离判定。 */
    public static final long AWAY_STOP_ANCHOR_MS = 15_000L;
    public static final long AUTO_FINISH_AFTER_KILL_MS = 60_000L;

    /** 自动开始：只认 BLE、开关开启、速度达标并持续足够时间。 */
    public static boolean shouldAutoStart(double speedKmh, long heldMs,
                                          boolean bleConnected, boolean enabled) {
        return enabled && bleConnected && speedKmh >= AUTO_START_KMH && heldMs >= AUTO_START_MS;
    }

    /** 停稳自动结束：通知前的判定，不含 10 秒确认窗口。 */
    public static boolean shouldAutoStop(double speedKmh, long heldMs) {
        return speedKmh <= AUTO_STOP_KMH && heldMs >= AUTO_STOP_MS;
    }

    /** 远离车辆：连续有效 GPS 点足够、距离和时间达标。 */
    public static boolean isAway(double distanceM, long heldMs, int validPoints, boolean gpsAccurate) {
        return gpsAccurate && validPoints >= AWAY_MIN_POINTS
                && distanceM >= AWAY_METERS && heldMs >= AWAY_MS;
    }

    /** 进程被杀恢复：最后样本过旧则按最后样本结束。 */
    public static boolean shouldFinishOnRecovery(long ageMs) {
        return ageMs >= AUTO_FINISH_AFTER_KILL_MS;
    }

    /** 累计来源位：B=BLE、G=GPS，各记录一次，不受长度限制。 */
    public static String addSource(String bits, String source) {
        String b = bits == null ? "" : bits;
        if ("BLE".equals(source) && !b.contains("B")) b += "B";
        if ("GPS".equals(source) && !b.contains("G")) b += "G";
        return b;
    }

    /** 由来源位（B/G）推导 distance_source，正常结束与进程恢复共用。 */
    public static String sourceLabel(String bits) {
        if (bits == null || bits.isEmpty()) return "NONE";
        boolean ble = bits.contains("B"), gps = bits.contains("G");
        if (ble && gps) return "MIXED";
        return ble ? "BLE" : "GPS";
    }

    /** 手动暂停只能手动继续；自动暂停可自动恢复。 */
    public static boolean canResumeAutomatically(String pauseReason) {
        return "AUTO".equals(pauseReason);
    }

}
