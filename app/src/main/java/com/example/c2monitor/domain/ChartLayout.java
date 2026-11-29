package com.example.c2monitor.domain;

/** 图表布局纯函数：右轴留白、时间刻度、横向条宽。 */
public final class ChartLayout {
    private ChartLayout() {}

    /** 右轴留白：容纳最宽标签（≈6 个数字+百分号）并加边距。 */
    public static float rightAxisPad(float labelTextSize) {
        return labelTextSize * 3.4f + 12f;
    }

    /** 时间轴刻度间隔：控制标签数量，首尾都显示。 */
    public static int timeTickStep(int count) {
        if (count <= 5) return 1;
        if (count <= 15) return 2;
        if (count <= 30) return 5;
        if (count <= 60) return 10;
        return Math.max(1, count / 10);
    }

    /** 横向条宽：数值相对轴最大值线性映射并钳制。 */
    public static float barWidth(double value, double axisMax, float maxWidth) {
        if (axisMax <= 0 || maxWidth <= 0) return 0;
        double ratio = value / axisMax;
        if (ratio < 0) ratio = 0;
        if (ratio > 1) ratio = 1;
        return (float) (maxWidth * ratio);
    }
}
