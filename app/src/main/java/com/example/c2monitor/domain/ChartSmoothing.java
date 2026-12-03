package com.example.c2monitor.domain;

/**
 * 曲线平滑纯函数：Catmull-Rom 转三次贝塞尔控制点。
 * 曲线严格经过每个数据点，因此峰值标注与曲线一致（审查第 3 项）。
 */
public final class ChartSmoothing {
    private ChartSmoothing() {}

    /**
     * 用 Catmull-Rom 张力 0.5 计算 i→i+1 段的两个贝塞尔控制点纵坐标。
     * 横坐标等分时控制点 x 位于 [x_i, x_{i+1}] 的 1/3、2/3 处；
     * 这里只返回 y，x 由调用方按实际时间比例插入。
     */
    public static double[] controlY(double y0, double y1, double y2, double y3) {
        // Catmull-Rom (tension 0.5) → Bezier:
        // c1 = y1 + (y2 - y0)/6, c2 = y2 - (y3 - y1)/6
        return new double[]{
                y1 + (y2 - y0) / 6.0,
                y2 - (y3 - y1) / 6.0
        };
    }

    /**
     * 不分配数组的版本：把两个控制点写进调用方复用的 out[0..1]。
     * onDraw 每帧要算上千段，避免逐段 new double[] 造成 GC 抖动。
     */
    public static void controlY(double y0, double y1, double y2, double y3, double[] out) {
        out[0] = y1 + (y2 - y0) / 6.0;
        out[1] = y2 - (y3 - y1) / 6.0;
    }

    /** 端点钳制：首段用 y0 代替不存在的 y[-1]，末段用 yn 代替不存在的 y[n+1]。 */
    public static double yAt(double[] ys, int i) {
        if (i < 0) return ys[0];
        if (i >= ys.length) return ys[ys.length - 1];
        return ys[i];
    }

    /** float 版本，供 Canvas 绘制缓冲区使用。 */
    public static double yAt(float[] ys, int i) {
        if (i < 0) return ys[0];
        if (i >= ys.length) return ys[ys.length - 1];
        return ys[i];
    }

    /** 把控制点纵坐标钳制在绘图区内，避免尖峰过冲画出顶部盖住图例。 */
    public static double clampY(double y, double minY, double maxY) {
        return Math.max(minY, Math.min(maxY, y));
    }
}
