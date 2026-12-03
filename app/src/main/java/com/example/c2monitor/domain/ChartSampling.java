package com.example.c2monitor.domain;

import java.util.ArrayList;
import java.util.List;

/** 曲线降采样与平滑纯函数：每秒一个采样点时，把画面收敛到可读的点数。 */
public final class ChartSampling {
    private ChartSampling() {}

    /**
     * 居中滑动平均，窗口半径以采样点计（1 秒采样时 radius=2 约等于 5 秒）。
     * 边缘按可用邻居平均，首尾不会被拉向 0。
     */
    public static List<Double> smooth(List<Double> values, int radius) {
        List<Double> out = new ArrayList<>();
        if (values == null) return out;
        int n = values.size();
        if (n == 0) return out;
        int r = Math.max(0, radius);
        for (int i = 0; i < n; i++) {
            int from = Math.max(0, i - r), to = Math.min(n - 1, i + r);
            double sum = 0;
            int cnt = 0;
            for (int k = from; k <= to; k++) {
                double v = values.get(k);
                if (!Double.isNaN(v)) { sum += v; cnt++; }
            }
            out.add(cnt == 0 ? values.get(i) : sum / cnt);
        }
        return out;
    }

    /** float 版本平滑：直接写入基本类型数组，避免逐点装箱与 List 扩容。 */
    public static float[] smooth(float[] values, int radius) {
        if (values == null || values.length == 0) return new float[0];
        int n = values.length;
        int r = Math.max(0, radius);
        float[] out = new float[n];
        for (int i = 0; i < n; i++) {
            int from = Math.max(0, i - r), to = Math.min(n - 1, i + r);
            double sum = 0;
            int cnt = 0;
            for (int k = from; k <= to; k++) {
                float v = values[k];
                if (!Float.isNaN(v)) { sum += v; cnt++; }
            }
            out[i] = cnt == 0 ? values[i] : (float) (sum / cnt);
        }
        return out;
    }

    /** float 版本包络降采样，语义与 List 版本一致。 */
    public static int[] envelopeIndices(float[] values, int maxPoints) {
        int n = values == null ? 0 : values.length;
        if (n <= maxPoints || maxPoints < 4) {
            int[] all = new int[Math.max(0, n)];
            for (int i = 0; i < n; i++) all[i] = i;
            return all;
        }
        int buckets = Math.max(2, maxPoints / 2);
        int[] buf = new int[maxPoints + 4];
        int k = 0;
        buf[k++] = 0;
        for (int b = 0; b < buckets; b++) {
            int start = (int) ((long) b * n / buckets);
            int end = (int) ((long) (b + 1) * n / buckets);
            if (end <= start) continue;
            int minI = start, maxI = start;
            for (int i = start + 1; i < end; i++) {
                if (values[i] < values[minI]) minI = i;
                if (values[i] > values[maxI]) maxI = i;
            }
            int lo = Math.min(minI, maxI), hi = Math.max(minI, maxI);
            if (lo > buf[k - 1]) buf[k++] = lo;
            if (hi > buf[k - 1]) buf[k++] = hi;
        }
        if (n - 1 > buf[k - 1]) buf[k++] = n - 1;
        int[] out = new int[k];
        System.arraycopy(buf, 0, out, 0, k);
        return out;
    }

    /**
     * 按像素预算做 min/max 包络降采样：每个桶保留最小和最大点（按时间顺序），
     * 峰值和谷值都不会被抹掉。返回原始索引，升序且不重复，首尾必含。
     */
    public static int[] envelopeIndices(List<Double> values, int maxPoints) {
        int n = values == null ? 0 : values.size();
        if (n <= maxPoints || maxPoints < 4) {
            int[] all = new int[Math.max(0, n)];
            for (int i = 0; i < n; i++) all[i] = i;
            return all;
        }
        int buckets = Math.max(2, maxPoints / 2);
        int[] buf = new int[maxPoints + 4];
        int k = 0;
        buf[k++] = 0;
        for (int b = 0; b < buckets; b++) {
            int start = (int) ((long) b * n / buckets);
            int end = (int) ((long) (b + 1) * n / buckets);
            if (end <= start) continue;
            int minI = start, maxI = start;
            for (int i = start + 1; i < end; i++) {
                if (values.get(i) < values.get(minI)) minI = i;
                if (values.get(i) > values.get(maxI)) maxI = i;
            }
            int lo = Math.min(minI, maxI), hi = Math.max(minI, maxI);
            if (lo > buf[k - 1]) buf[k++] = lo;
            if (hi > buf[k - 1]) buf[k++] = hi;
        }
        if (n - 1 > buf[k - 1]) buf[k++] = n - 1;
        int[] out = new int[k];
        System.arraycopy(buf, 0, out, 0, k);
        return out;
    }

    /** 峰值（原始数据，不受平滑影响），空序列返回 0。 */
    public static double peak(List<Double> values) {
        double max = 0;
        if (values != null) for (double v : values) if (v > max) max = v;
        return max;
    }
}
