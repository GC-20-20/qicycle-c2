package com.example.c2monitor.domain;

/** 图表刻度纯函数：纵轴上限与数值坐标。 */
public final class ChartScale {
    private ChartScale() {}

    public static double niceMax(double v) {
        if (v <= 5) return 5;
        if (v <= 10) return 10;
        if (v <= 20) return 20;
        if (v <= 50) return 50;
        if (v <= 100) return 100;
        return Math.ceil(v / 50.0) * 50;
    }

    /** 速度面板用更细的刻度，23 km/h 的峰值不会被压到 50 km/h 量程的下半区。 */
    public static double speedMax(double value) {
        if (value <= 5) return 5;
        double step = Math.pow(10, Math.floor(Math.log10(value))) / 2;
        return Math.ceil(value / step) * step;
    }

    /** 数值映射到像素 y：top 为轴顶，top+plotH 为轴底；超出轴范围钳制。 */
    public static float yFor(double value, double axisMax, float top, float plotH) {
        double ratio = value / axisMax;
        if (ratio < 0) ratio = 0;
        if (ratio > 1) ratio = 1;
        return (float) (top + plotH * (1 - ratio));
    }
}
