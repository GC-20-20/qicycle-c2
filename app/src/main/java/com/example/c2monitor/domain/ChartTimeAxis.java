package com.example.c2monitor.domain;

import java.util.ArrayList;
import java.util.List;

/** 图表底部时间轴纯函数：相对分钟刻度，尽量少而整齐。 */
public final class ChartTimeAxis {
    private ChartTimeAxis() {}

    /** 从采样时间戳算出总时长（毫秒），至少返回 0。 */
    public static long spanMs(List<Long> timesMs) {
        if (timesMs == null || timesMs.size() < 2) return 0;
        long first = timesMs.get(0), last = timesMs.get(timesMs.size() - 1);
        return Math.max(0, last - first);
    }

    /**
     * 生成分钟刻度：选一个整齐的步长（1/2/5/10…），使刻度数不超过 maxTicks。
     * 返回相对起点的分钟数（含 0 和末尾），供绘制时转成 x 位置。
     */
    public static List<Double> minuteTicks(long spanMs, int maxTicks) {
        List<Double> out = new ArrayList<>();
        if (spanMs <= 0) return out;
        double totalMin = spanMs / 60000.0;
        double[] steps = {1, 2, 5, 10, 15, 30, 60, 120, 300};
        double step = steps[steps.length - 1];
        for (double s : steps) {
            if (totalMin / s <= maxTicks) { step = s; break; }
        }
        out.add(0.0);
        for (double m = step; m < totalMin - step * 0.25; m += step) out.add(m);
        // 末尾刻度用实际时长，保证时间轴右端到真实结束时间。
        out.add(totalMin);
        return out;
    }

    /** 相对时间统一显示为分:秒，末尾保留真实结束时刻，不把 8:55 舍入成 9 分。 */
    public static String elapsedLabel(double minute) {
        long seconds = Math.max(0, Math.round(minute * 60));
        return String.format(java.util.Locale.US, "%d:%02d", seconds / 60, seconds % 60);
    }

    /** 单个刻度文本的绘制位置（像素）；x 由调用方按 x0 + min/total*width 算。 */
    public static float xForMinute(double minute, double totalMin, float x0, float width) {
        if (totalMin <= 0) return x0;
        return x0 + (float) (minute / totalMin) * width;
    }

    /**
     * 采样点的时间比例（0..1），供曲线点与时间轴共用同一套时间映射。
     * times 为 null 或不足两点时退回按索引等分，保证旧调用方仍可用。
     */
    public static double timeFraction(java.util.List<Long> times, int index, int count) {
        if (times == null || times.size() < 2 || count <= 1) {
            return index / (double) Math.max(1, count - 1);
        }
        long span = spanMs(times);
        if (span <= 0) return 0;
        int n = Math.min(times.size(), count);
        double f = (times.get(Math.min(index, n - 1)) - times.get(0)) / (double) span;
        return Math.max(0.0, Math.min(1.0, f));
    }

    /** 贝塞尔控制点横坐标：段两端 x 的 1/3、2/3 处（按真实时间比例）。 */
    public static float[] controlX(float x0, float x1) {
        return new float[]{
                x0 + (x1 - x0) / 3f,
                x1 - (x1 - x0) / 3f
        };
    }
}
