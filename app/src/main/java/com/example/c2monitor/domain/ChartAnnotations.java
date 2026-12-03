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

    /**
     * 图下一行的固定摘要：只写电量起止（峰值速度已在指标区单独展示，避免重复）。
     * 文字不画在图里，数据量、字号和语言变化都不会造成遮挡。
     */
    public static String summaryText(android.content.Context c, java.util.List<Double> speeds,
                                     java.util.List<Integer> battery) {
        int first = -1, last = -1;
        if (battery != null) {
            for (int i = 0; i < battery.size(); i++) {
                Integer b = battery.get(i);
                if (b != null && b >= 0 && b <= 100) { if (first < 0) first = i; last = i; }
            }
        }
        if (first < 0) return c.getString(com.example.c2monitor.R.string.chart_battery_none);
        if (first == last)
            return c.getString(com.example.c2monitor.R.string.chart_battery_only, battery.get(first));
        return c.getString(com.example.c2monitor.R.string.chart_battery_range,
                battery.get(first), battery.get(last));
    }

}
