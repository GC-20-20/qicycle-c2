package com.example.c2monitor.domain;

import java.util.List;
import java.util.Locale;

/** 图表标注文本纯函数：峰值速度与起止电量。 */
public final class ChartAnnotations {
    private ChartAnnotations() {}

    public static String peakSpeedText(List<Double> speeds) {
        double max = 0;
        if (speeds != null) for (double v : speeds) max = Math.max(max, v);
        return String.format(Locale.US, "峰值 %.1f km/h", max);
    }

    /** 本地化峰值标注。 */
    public static String peakSpeedText(android.content.Context c, List<Double> speeds) {
        double max = 0;
        if (speeds != null) for (double v : speeds) max = Math.max(max, v);
        return c.getString(com.example.c2monitor.R.string.chart_peak, max);
    }

    public static String batteryText(String prefix, int pct) {
        if (pct < 0 || pct > 100) return prefix + " --";
        return String.format(Locale.US, "%s %d%%", prefix, pct);
    }
}
