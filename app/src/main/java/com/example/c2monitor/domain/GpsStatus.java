package com.example.c2monitor.domain;

import java.util.Locale;

/** GPS 口径：显示宽松（拿到就显示），轨迹严格（防漂移）。 */
public final class GpsStatus {
    private GpsStatus() {}

    /** 最大显示陈旧度：超过则不再声称位置数据正常。 */
    public static final long MAX_DISPLAY_AGE_MS = 15_000L;

    public static String display(Double lat, Double lng, float accuracyM) {
        if (lat == null || lng == null || accuracyM < 0) return "GPS：等待定位…";
        return String.format(Locale.US, "%.5f, %.5f (±%.0fm)", lat, lng, accuracyM);
    }

    /** 本地化版本：使用 strings.xml 中的“等待定位”与坐标格式。 */
    public static String display(android.content.Context c, Double lat, Double lng, float accuracyM) {
        if (lat == null || lng == null || accuracyM < 0) return c.getString(com.example.c2monitor.R.string.gps_waiting);
        return c.getString(com.example.c2monitor.R.string.gps_format, lat, lng, accuracyM);
    }

    /** 带陈旧度的显示：只影响是否显示，不影响精度门槛。 */
    public static String displayFresh(Double lat, Double lng, float accuracyM, long ageMs) {
        if (ageMs < 0 || ageMs > MAX_DISPLAY_AGE_MS) return "GPS：等待定位…";
        return display(lat, lng, accuracyM);
    }

    /** 本地化版本。 */
    public static String displayFresh(android.content.Context c, Double lat, Double lng, float accuracyM, long ageMs) {
        if (ageMs < 0 || ageMs > MAX_DISPLAY_AGE_MS) return c.getString(com.example.c2monitor.R.string.gps_waiting);
        return display(c, lat, lng, accuracyM);
    }

    public static boolean trackAcceptable(float accuracyM, float distanceM, double impliedSpeedKmh) {
        return RideMath.gpsAcceptable(accuracyM, distanceM, impliedSpeedKmh);
    }

    public static boolean trackFresh(long ageMs) {
        return ageMs >= 0 && ageMs <= 10_000L;
    }
}
