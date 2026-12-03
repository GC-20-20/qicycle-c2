package com.example.c2monitor.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.PathInterpolator;

import com.example.c2monitor.R;

import java.util.List;
import java.util.Locale;

/** 速度曲线 / 统计柱状图（Canvas 自绘，带数值标注，无第三方依赖）。 */
public class ChartView extends View {
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barTrack = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint valueLabel = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint batLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint batLabel = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint timeAxis = new Paint(Paint.ANTI_ALIAS_FLAG);
    // 轴标签独立画笔：左轴右对齐、右轴左对齐，数值不越过绘图区边界。
    private final Paint axis = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint axisRight = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint legendDot = new Paint(Paint.ANTI_ALIAS_FLAG);
    // 复用绘制缓冲，避免每次 onDraw 都分配数组/Path（审查第 5 项）。
    private final Path scratchSpeedPath = new Path();
    private final Path scratchBatPath = new Path();
    private List<Double> values;
    private boolean barMode;
    private String unit = "km/h";
    private List<Double> battery;
    private List<Long> sampleTimes; // 采样时间戳，用于曲线底部时间轴
    private List<String> timeLabels;
    // 首次显示时按 0→1 展开曲线/柱体，坐标轴与图例保持静止。
    private float reveal = 1f;
    private ValueAnimator revealAnim;
    private int revealDurationRes = R.integer.motion_reveal_chart;
    // 双折线的预处理结果按“数据引用 + 宽度”缓存：onDraw 每帧重算平滑与降采样
    // 会产生上百 KB 垃圾，滚动和展开时直接掉帧。
    private List<Double> cacheValues, cacheBattery;
    private int cacheWidth = -1, cacheHeight = -1;
    private float[] cacheSmoothed = new float[0];
    private int[] cacheIdx = new int[0];
    private float[] cacheXs = new float[0], cacheYs = new float[0], cacheBy = new float[0];
    private double cacheNiceMax = 1;
    private int cachePeak, cacheFirstValid = -1, cacheLastValid = -1;
    private final double[] controlBuf = new double[2];

    public ChartView(Context c) { this(c, null); }
    public ChartView(Context c, AttributeSet a) {
        super(c, a);
        line.setColor(getColor(R.color.chart_speed)); line.setStrokeWidth(dp(2)); line.setStyle(Paint.Style.STROKE);
        line.setStrokeJoin(Paint.Join.ROUND); line.setStrokeCap(Paint.Cap.ROUND);
        grid.setColor(getColor(R.color.chart_grid)); grid.setStrokeWidth(dp(1));
        label.setColor(getColor(R.color.text_secondary)); label.setTextSize(sp(12));
        dot.setColor(getColor(R.color.chart_speed)); dot.setStyle(Paint.Style.FILL);
        // 柱状图：浅色轨道 + 圆角柱 + 末端亮点，避免纯色矩形显得简陋。
        barTrack.setColor(getColor(R.color.chart_grid)); barTrack.setStyle(Paint.Style.FILL);
        // 右侧数值用等宽字体：位数变化时不会让文字宽度跳动，右列始终对齐。
        valueLabel.setColor(getColor(R.color.text_secondary));
        valueLabel.setTextSize(sp(12));
        valueLabel.setTypeface(Typeface.MONOSPACE);
        valueLabel.setTextAlign(Paint.Align.RIGHT);
        batLine.setColor(getColor(R.color.chart_battery)); batLine.setStrokeWidth(dp(1.5f));
        batLine.setStyle(Paint.Style.STROKE); batLine.setStrokeCap(Paint.Cap.ROUND);
        batLabel.setColor(getColor(R.color.chart_battery)); batLabel.setTextSize(sp(11));
        timeAxis.setColor(getColor(R.color.text_secondary)); timeAxis.setStrokeWidth(dp(1)); timeAxis.setTextSize(sp(10));
        timeAxis.setTextAlign(Paint.Align.CENTER);
        axis.setColor(getColor(R.color.text_secondary)); axis.setTextSize(sp(11));
        axis.setTextAlign(Paint.Align.RIGHT);
        axisRight.setColor(getColor(R.color.chart_battery)); axisRight.setTextSize(sp(11));
        axisRight.setTextAlign(Paint.Align.LEFT);
        legendDot.setStyle(Paint.Style.FILL);
    }

    private int getColor(int id) { return getContext().getColor(id); }
    private float dp(float value) { return value * getResources().getDisplayMetrics().density; }
    private float sp(float value) { return value * getResources().getDisplayMetrics().scaledDensity; }

    /** 设置曲线纵轴单位，默认 km/h；统计页可传 km。 */
    public void setUnit(String u) { this.unit = u == null ? "" : u; invalidate(); }

    /** 横向条形图：左侧时间标签，右侧数值，底部时间轴刻度。 */
    public void setHorizontalBars(List<Double> v, List<String> labels) {
        this.values = v; this.timeLabels = labels; this.battery = null; this.sampleTimes = null; this.barMode = true; playReveal(R.integer.motion_reveal_bars);
    }

    /** 双折线：左轴速度（蓝），右轴电量 0..100（绿）。 */
    public void setDual(List<Double> speed, List<Double> batteryPct) {
        setDual(speed, batteryPct, null);
    }

    /** 双折线 + 底部时间轴：times 为各采样点时间戳（毫秒），可为 null。 */
    public void setDual(List<Double> speed, List<Double> batteryPct, List<Long> times) {
        this.values = speed; this.battery = batteryPct; this.sampleTimes = times;
        this.timeLabels = null; this.barMode = false; invalidateCache();
        playReveal(R.integer.motion_reveal_chart);
    }

    /** 数据变化时展开一次；系统关闭动画时 ValueAnimator 会直接落到终值。 */
    private void playReveal(int durationRes) {
        revealDurationRes = durationRes;
        if (revealAnim != null) revealAnim.cancel();
        reveal = 0f;
        revealAnim = ValueAnimator.ofFloat(0f, 1f);
        revealAnim.setDuration(getResources().getInteger(durationRes));
        // Material 标准缓动：起步快、收尾长，观感更顺。
        revealAnim.setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f));
        revealAnim.addUpdateListener(a -> { reveal = (float) a.getAnimatedValue(); invalidate(); });
        revealAnim.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (revealAnim != null) revealAnim.cancel();
        super.onDetachedFromWindow();
    }

    /**
     * 切 Tab 会 detach 视图；若动画被打断，重新挂载时补一次展开，
     * 否则会永久停在半截（曲线只画一部分、峰值点不出现）。
     */
    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (reveal < 0.995f) playReveal(revealDurationRes);
    }

    private void invalidateCache() {
        cacheValues = null;
        cacheBattery = null;
        cacheWidth = -1;
        cacheHeight = -1;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        // 背景交给布局里的圆角卡片，画布本身不铺色，避免直角盖住圆角。
        // 双折线的单位在图例里，左轴只留数值宽度。
        float leftPad = axis.measureText("000") + dp(14);
        float rightPad = dp(16), topPad = dp(14), bottomPad = dp(10);
        float plotH = h - topPad - bottomPad;
        if (plotH <= 0) return;

        if (values == null || values.isEmpty()) {
            drawEmpty(canvas, w, h);
            return;
        }
        if (battery != null) {
            float dualRightPad = Math.max(
                    com.example.c2monitor.domain.ChartLayout.rightAxisPad(batLabel.getTextSize()) * 0.55f,
                    axisRight.measureText("100%") + dp(12));
            float axisH = (sampleTimes != null && sampleTimes.size() >= 2) ? dp(24) : 0f;
            // 双折线压缩上下留白，矮卡片里也能保留足够的绘图高度。
            float dualTopPad = dp(22);
            drawDual(canvas, w, h, leftPad, dualRightPad, dualTopPad, plotH - axisH - (dualTopPad - topPad));
            if (axisH > 0) drawTimeAxis(canvas, w, h, leftPad, dualRightPad, dualTopPad,
                    plotH - axisH - (dualTopPad - topPad));
            return;
        }
        if (barMode && timeLabels != null) {
            drawHorizontalBars(canvas, w, h);
            return;
        }
        // 只剩双折线与横向条形图两种形态，其余情况按空态处理。
        drawEmpty(canvas, w, h);
    }

    private void drawDual(Canvas canvas, int w, int h,
                          float leftPad, float rightPad, float topPad, float plotH) {
        float plotW = w - leftPad - rightPad;
        if (plotW <= 0) return;
        int n = Math.min(values.size(), battery.size());
        if (n < 1) return;
        prepareDual(n, leftPad, plotW, topPad, plotH);

        drawLegend(canvas, leftPad, dp(13));
        // 左轴：速度；右轴：电量 0..100。标签分别贴在绘图区两侧，不再压进曲线。
        for (int i = 0; i <= 2; i++) {
            float y = topPad + plotH * i / 2f;
            canvas.drawLine(leftPad, y, w - rightPad, y, grid);
            double sv = cacheNiceMax * (2 - i) / 2.0;
            canvas.drawText(axisVal(sv), leftPad - dp(8), y + dp(4), axis);
            String pct = String.format(Locale.US, "%d%%", 100 - i * 50);
            canvas.drawText(pct, w - rightPad + dp(8), y + dp(4), axisRight);
        }

        int m = cacheIdx.length;
        float[] xs = cacheXs, ys = cacheYs, by = cacheBy;

        // Catmull-Rom 平滑：曲线严格经过每个数据点，峰值标注与曲线一致（审查第 3 项）。
        scratchSpeedPath.reset();
        scratchSpeedPath.moveTo(xs[0], ys[0]);
        for (int i = 0; i < m - 1; i++) {
            com.example.c2monitor.domain.ChartSmoothing.controlY(
                    com.example.c2monitor.domain.ChartSmoothing.yAt(ys, i - 1),
                    ys[i], ys[i + 1],
                    com.example.c2monitor.domain.ChartSmoothing.yAt(ys, i + 2), controlBuf);
            float x0 = xs[i], x1 = xs[i + 1];
            scratchSpeedPath.cubicTo(
                    x0 + (x1 - x0) / 3f,
                    (float) com.example.c2monitor.domain.ChartSmoothing.clampY(controlBuf[0], topPad, topPad + plotH),
                    x1 - (x1 - x0) / 3f,
                    (float) com.example.c2monitor.domain.ChartSmoothing.clampY(controlBuf[1], topPad, topPad + plotH),
                    x1, ys[i + 1]);
        }

        // 电量曲线：只在相邻两点都有效时连接；无效点断开，绝不画到 0%（审查第 2 项）。
        scratchBatPath.reset();
        for (int i = 0; i < m - 1; i++) {
            if (Float.isNaN(by[i]) || Float.isNaN(by[i + 1])) continue;
            if (i == 0 || Float.isNaN(by[i - 1])) scratchBatPath.moveTo(xs[i], by[i]);
            double y0 = (i >= 1 && !Float.isNaN(by[i - 1])) ? by[i - 1] : by[i];
            double y3 = (i + 2 < m && !Float.isNaN(by[i + 2])) ? by[i + 2] : by[i + 1];
            com.example.c2monitor.domain.ChartSmoothing.controlY(y0, by[i], by[i + 1], y3, controlBuf);
            float x0 = xs[i], x1 = xs[i + 1];
            scratchBatPath.cubicTo(
                    x0 + (x1 - x0) / 3f,
                    (float) com.example.c2monitor.domain.ChartSmoothing.clampY(controlBuf[0], topPad, topPad + plotH),
                    x1 - (x1 - x0) / 3f,
                    (float) com.example.c2monitor.domain.ChartSmoothing.clampY(controlBuf[1], topPad, topPad + plotH),
                    x1, by[i + 1]);
        }
        // 两条曲线一起从左向右展开。
        canvas.save();
        canvas.clipRect(leftPad, topPad - dp(2), leftPad + plotW * reveal, topPad + plotH + dp(2));
        canvas.drawPath(scratchSpeedPath, line);
        canvas.drawPath(scratchBatPath, batLine);
        canvas.restore();
        if (reveal <= 0.995f) return;

        // 图上只留点、不写字：数值统一放在图下一行固定文案，任何数据量都不会压字。
        canvas.drawCircle(cacheXs[cachePeak], cacheYs[cachePeak], dp(3.5f), dot);
        if (cacheFirstValid >= 0)
            canvas.drawCircle(cacheXs[cacheFirstValid], cacheBy[cacheFirstValid], dp(3), batLine);
        if (cacheLastValid >= 0 && cacheLastValid != cacheFirstValid)
            canvas.drawCircle(cacheXs[cacheLastValid], cacheBy[cacheLastValid], dp(3), batLine);
    }

    /**
     * 双折线的预处理：平滑 → 包络降采样 → 坐标映射 → 峰值/电量端点索引。
     * 只在数据或宽度变化时重算一次，动画每帧只做绘制。
     */
    private void prepareDual(int n, float leftPad, float plotW, float topPad, float plotH) {
        // 缓存里存的是像素坐标，高度变化同样要重算（分屏/折叠屏只改高度不改宽度）。
        if (cacheValues == values && cacheBattery == battery
                && cacheWidth == getWidth() && cacheHeight == getHeight()
                && cacheSmoothed.length > 0) return;

        float[] raw = new float[n];
        for (int i = 0; i < n; i++) raw[i] = values.get(i).floatValue();
        // 1 秒采样、几千个点时，逐点绘制只会变成一片毛刺：
        // 先做约 5 秒居中滑动平均压掉抖动，再按像素预算做 min/max 包络降采样。
        cacheSmoothed = com.example.c2monitor.domain.ChartSampling.smooth(raw, 2);
        int maxPoints = Math.max(48, (int) (plotW / dp(2)));
        cacheIdx = com.example.c2monitor.domain.ChartSampling.envelopeIndices(cacheSmoothed, maxPoints);
        cacheNiceMax = com.example.c2monitor.domain.ChartScale.niceMax(
                com.example.c2monitor.domain.ChartSampling.peak(values));

        int m = cacheIdx.length;
        if (cacheXs.length < m) {
            cacheXs = new float[m];
            cacheYs = new float[m];
            cacheBy = new float[m];
        }
        cachePeak = 0;
        cacheFirstValid = -1;
        cacheLastValid = -1;
        for (int i = 0; i < m; i++) {
            int k = cacheIdx[i];
            // k 一定 < n（n = min(speed, battery)），battery 短于 speed 时也不会越界。
            cacheXs[i] = leftPad + (float) (plotW * com.example.c2monitor.domain.ChartTimeAxis
                    .timeFraction(sampleTimes, k, n));
            cacheYs[i] = com.example.c2monitor.domain.ChartScale.yFor(
                    cacheSmoothed[k], cacheNiceMax, topPad, plotH);
            double b = battery.get(k);
            cacheBy[i] = b >= 0
                    ? com.example.c2monitor.domain.ChartScale.yFor(b, 100, topPad, plotH)
                    : Float.NaN; // -1 未知电量：不连线、不画点（审查第 2 项）
            if (cacheSmoothed[k] > cacheSmoothed[cacheIdx[cachePeak]]) cachePeak = i;
            if (!Float.isNaN(cacheBy[i])) {
                if (cacheFirstValid < 0) cacheFirstValid = i;
                cacheLastValid = i;
            }
        }
        cacheValues = values;
        cacheBattery = battery;
        cacheWidth = getWidth();
        cacheHeight = getHeight();
    }

    /** 图例：彩色圆点 + 名称与单位，独占一行，不压轴标签。 */
    private void drawLegend(Canvas canvas, float x, float y) {
        String speed = getContext().getString(R.string.chart_legend_speed);
        String battery = getContext().getString(R.string.chart_legend_battery);
        legendDot.setColor(getColor(R.color.chart_speed));
        canvas.drawCircle(x + dp(4), y - dp(4), dp(4), legendDot);
        canvas.drawText(speed, x + dp(14), y, label);
        float x2 = x + dp(14) + label.measureText(speed) + dp(24);
        legendDot.setColor(getColor(R.color.chart_battery));
        canvas.drawCircle(x2, y - dp(4), dp(4), legendDot);
        canvas.drawText(battery, x2 + dp(10), y, batLabel);
    }

    /** 曲线底部的极简时间轴：浅灰基线 + 少量分钟刻度，不遮挡曲线。 */
    private void drawTimeAxis(Canvas canvas, int w, int h, float leftPad, float rightPad,
                              float topPad, float plotH) {
        long span = com.example.c2monitor.domain.ChartTimeAxis.spanMs(sampleTimes);
        if (span <= 0) return;
        double totalMin = span / 60000.0;
        float axisY = topPad + plotH + dp(12);
        float x0 = leftPad, width = w - leftPad - rightPad;
        canvas.drawLine(x0, axisY - dp(4), x0 + width, axisY - dp(4), timeAxis);
        // 标签变宽后减少刻度数量，避免相邻刻度文字重叠。
        float sampleW = timeAxis.measureText(getContext().getString(R.string.chart_minute_short, 99.0));
        int maxTicks = Math.max(2, (int) (width / (sampleW + dp(18))));
        for (double m : com.example.c2monitor.domain.ChartTimeAxis.minuteTicks(span, maxTicks)) {
            float x = com.example.c2monitor.domain.ChartTimeAxis.xForMinute(m, totalMin, x0, width);
            canvas.drawLine(x, axisY - dp(6), x, axisY - dp(2), timeAxis);
            String txt = m >= 10 ? getContext().getString(R.string.chart_minute_short, m)
                    : getContext().getString(R.string.chart_minute, m);
            float tw = timeAxis.measureText(txt);
            float tx = Math.max(leftPad, Math.min(w - rightPad - tw, x - tw / 2f));
            canvas.drawText(txt, tx, axisY + dp(13), timeAxis);
        }
    }

    private void drawHorizontalBars(Canvas canvas, int w, int h) {
        // 三栏布局：左侧日期右对齐成一列，中间柱子，右侧数值右对齐成一列。
        // 左右两列文字各自成一条直线，中间只留柱子，不会一边贴着柱尾一边参差不齐。
        float dateW = 0f;
        for (String t : timeLabels) dateW = Math.max(dateW, label.measureText(t));
        float valueW = valueLabel.measureText("0000.0 " + unit);
        float leftPad = Math.max(dp(48), dateW + dp(12));
        float rightPad = valueW + dp(16);
        float topPad = dp(12), bottomPad = dp(36);
        float plotW = w - leftPad - rightPad;
        float plotH = h - topPad - bottomPad;
        if (plotW <= 0 || plotH <= 0 || values.isEmpty()) { drawEmpty(canvas, w, h); return; }

        double max = 1;
        for (double v : values) max = Math.max(max, v);
        double niceMax = com.example.c2monitor.domain.ChartScale.niceMax(max);
        int n = Math.min(values.size(), timeLabels.size());
        float slot = plotH / n;
        float bh = Math.max(dp(6), Math.min(dp(20), slot * 0.62f));

        int tick = com.example.c2monitor.domain.ChartLayout.dateLabelStep(n);
        // 逐条错开生长：每条柱子自己从 0 长到目标长度，数值和日期随柱子淡入。
        int savedAlpha = label.getAlpha();
        float radius = bh / 2f;
        Paint.Align savedAlign = label.getTextAlign();
        for (int i = 0; i < n; i++) {
            float local = Math.max(0f, Math.min(1f, (reveal * (n + 4) - i) / 4f));
            float eased = 1f - (1f - local) * (1f - local) * (1f - local);
            float y = topPad + i * slot + (slot - bh) / 2f;
            double v = values.get(i);
            // 轨道给出满量程参照，柱子叠加其上；短柱也有可见底。
            canvas.drawRoundRect(leftPad, y, leftPad + plotW, y + bh, radius, radius, barTrack);
            float bw = Math.max(v > 0 ? dp(2) : 0f,
                    com.example.c2monitor.domain.ChartLayout.barWidth(v, niceMax, plotW) * eased);
            if (bw > 0f) canvas.drawRoundRect(leftPad, y, leftPad + bw, y + bh, radius, radius, dot);
            if (local > 0f) {
                label.setAlpha((int) (savedAlpha * Math.min(1f, local * 1.6f)));
                float baseline = y + bh - dp(2);
                // 左列：日期右对齐到柱子起点前 12dp，不与柱尾相贴。
                label.setTextAlign(Paint.Align.RIGHT);
                if (i % tick == 0 || i == n - 1) {
                    canvas.drawText(timeLabels.get(i), leftPad - dp(12), baseline, label);
                }
                // 右列：等宽字体 + 固定一位小数，右对齐成一条直线。
                canvas.drawText(String.format(Locale.US, "%.1f %s", v, unit),
                        w - dp(12), baseline, valueLabel);
            }
        }
        label.setTextAlign(savedAlign);
        label.setAlpha(savedAlpha);
    }

    private void drawEmpty(Canvas canvas, int w, int h) {
        String txt = getContext().getString(R.string.chart_empty);
        float tw = label.measureText(txt);
        canvas.drawText(txt, (w - tw) / 2f, h / 2f, label);
    }

    private static String formatVal(double v) {
        return String.format(Locale.US, v >= 10 ? "%.0f" : "%.1f", v);
    }

    /** 轴刻度：整数不带小数，避免 0.0 / 5.0 与 10 / 20 混排。 */
    private static String axisVal(double v) {
        return Math.abs(v - Math.rint(v)) < 0.001
                ? String.format(Locale.US, "%.0f", v)
                : String.format(Locale.US, "%.1f", v);
    }
}
