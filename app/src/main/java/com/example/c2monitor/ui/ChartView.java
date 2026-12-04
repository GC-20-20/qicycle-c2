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
    private final Paint barDate = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barDetail = new Paint(Paint.ANTI_ALIAS_FLAG);
    private List<String> barDetails, barValues;
    private final BarsLayout barsLayout = new BarsLayout();
    private final android.graphics.Rect barClip = new android.graphics.Rect();
    private int barsWidth = -1;

    private static final class BarsLayout {
        int count;
        boolean stackValues;
        float inset, detailWidth, headerHeight, detailHeight, rowHeight;
    }
    private final Paint batLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint batLabel = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint speedArea = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint markerSurface = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path scratchSpeedArea = new Path();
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
        // 统计行复用语义字体：日期和里程为主，开始时间为辅。
        barTrack.setColor(getColor(R.color.chart_grid)); barTrack.setStyle(Paint.Style.FILL);
        applyTextAppearance(barDate, R.style.TextAppearance_C2Monitor_Label);
        applyTextAppearance(valueLabel, R.style.TextAppearance_C2Monitor_Label);
        applyTextAppearance(barDetail, R.style.TextAppearance_C2Monitor_Caption);
        barDate.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        valueLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        valueLabel.setFontFeatureSettings("tnum");
        valueLabel.setTextAlign(Paint.Align.RIGHT);
        batLine.setColor(getColor(R.color.chart_battery)); batLine.setStrokeWidth(dp(2));
        batLine.setStyle(Paint.Style.STROKE); batLine.setStrokeCap(Paint.Cap.ROUND);
        batLabel.setColor(getColor(R.color.text_secondary)); batLabel.setTextSize(sp(12));
        speedArea.setStyle(Paint.Style.FILL);
        markerSurface.setColor(getColor(R.color.bg_surface)); markerSurface.setStyle(Paint.Style.FILL);
        timeAxis.setColor(getColor(R.color.text_secondary)); timeAxis.setStrokeWidth(dp(1)); timeAxis.setTextSize(sp(10));
        timeAxis.setTextAlign(Paint.Align.LEFT);
        axis.setColor(getColor(R.color.text_secondary)); axis.setTextSize(sp(11));
        axis.setTextAlign(Paint.Align.RIGHT);
        axisRight.setColor(getColor(R.color.chart_battery)); axisRight.setTextSize(sp(11));
        axisRight.setTextAlign(Paint.Align.LEFT);
        legendDot.setStyle(Paint.Style.FILL);
    }

    private int getColor(int id) { return getContext().getColor(id); }
    private float dp(float value) { return value * getResources().getDisplayMetrics().density; }
    private float sp(float value) { return value * getResources().getDisplayMetrics().scaledDensity; }

    private void applyTextAppearance(Paint paint, int appearance) {
        android.content.res.TypedArray text = getContext().obtainStyledAttributes(appearance,
                new int[]{android.R.attr.textSize, android.R.attr.textColor});
        try {
            paint.setTextSize(text.getDimension(0, sp(14)));
            paint.setColor(text.getColor(1, getColor(R.color.text_primary)));
        } finally { text.recycle(); }
    }

    /** 设置曲线纵轴单位，默认 km/h；统计页可传 km。 */
    public void setUnit(String u) {
        this.unit = u == null ? "" : u;
        if (barMode) refreshBarValues();
        invalidate();
    }

    public void setHorizontalBars(List<Double> v, List<String> labels) {
        setHorizontalBars(v, labels, null);
    }

    /** 每行展示日期 / 里程，再展示开始时间或骑行次数 / 比较条。 */
    public void setHorizontalBars(List<Double> v, List<String> labels, List<String> details) {
        this.values = v; this.timeLabels = labels; this.battery = null; this.sampleTimes = null; this.barMode = true;
        this.barDetails = details;
        refreshBarValues();
        playReveal(R.integer.motion_reveal_bars);
    }

    private void refreshBarValues() {
        barValues = new java.util.ArrayList<>();
        StringBuilder accessible = new StringBuilder();
        int count = values == null || timeLabels == null ? 0 : Math.min(values.size(), timeLabels.size());
        for (int i = 0; i < count; i++) {
            String text = String.format(Locale.US, "%.2f %s", values.get(i), unit);
            barValues.add(text);
            if (i > 0) accessible.append('\n');
            accessible.append(timeLabels.get(i)).append(' ').append(barDetailAt(i)).append(' ').append(text);
        }
        setContentDescription(accessible.toString());
        barsWidth = -1;
        requestLayout();
    }

    private String barDetailAt(int index) {
        return barDetails != null && index < barDetails.size() ? barDetails.get(index) : "";
    }

    private void measureBars(int width) {
        BarsLayout layout = barsLayout;
        layout.count = barValues == null ? 0 : barValues.size();
        layout.inset = dp(16);
        float dateWidth = 0, valueWidth = 0;
        layout.detailWidth = 0;
        for (int i = 0; i < layout.count; i++) {
            dateWidth = Math.max(dateWidth, barDate.measureText(timeLabels.get(i)));
            valueWidth = Math.max(valueWidth, valueLabel.measureText(barValues.get(i)));
            layout.detailWidth = Math.max(layout.detailWidth, barDetail.measureText(barDetailAt(i)));
        }
        layout.stackValues = dateWidth + dp(12) + valueWidth > width - 2 * layout.inset;
        float dateHeight = barDate.descent() - barDate.ascent();
        float valueHeight = valueLabel.descent() - valueLabel.ascent();
        layout.headerHeight = layout.stackValues ? dateHeight + dp(4) + valueHeight : Math.max(dateHeight, valueHeight);
        layout.detailHeight = Math.max(dp(6), barDetail.descent() - barDetail.ascent());
        layout.rowHeight = layout.headerHeight + dp(4) + layout.detailHeight + dp(16);
        barsWidth = width;
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (!barMode) { super.onMeasure(widthMeasureSpec, heightMeasureSpec); return; }
        int width = resolveSize(Math.max(getSuggestedMinimumWidth(), (int) dp(280)), widthMeasureSpec);
        measureBars(width);
        int height = (int) Math.ceil(barsLayout.count == 0 ? dp(120)
                : 2 * barsLayout.inset + barsLayout.count * barsLayout.rowHeight - dp(16));
        setMeasuredDimension(width, resolveSize(Math.max(getSuggestedMinimumHeight(), height), heightMeasureSpec));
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
            float axisH = com.example.c2monitor.domain.ChartTimeAxis.spanMs(sampleTimes) > 0
                    ? dp(16) + timeAxis.descent() - timeAxis.ascent() : 0f;
            // 图例与刻度分别留出空间；窄屏时图例换行，曲线仍叠加在同一绘图区。
            float legendRowH = label.descent() - label.ascent();
            float dualTopPad = dp(24) + legendRowH;
            if (stackLegend(w - leftPad - dualRightPad)) dualTopPad += legendRowH + dp(8);
            float dualPlotH = h - dualTopPad - axisH - dp(12);
            if (dualPlotH <= 0) return;
            drawDual(canvas, w, h, leftPad, dualRightPad, dualTopPad, dualPlotH);
            if (axisH > 0) drawTimeAxis(canvas, w, h, leftPad, dualRightPad, dualTopPad, dualPlotH);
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

        drawLegend(canvas, leftPad, dp(12) - label.ascent(), plotW);
        // 左轴：速度；右轴：电量 0..100。标签分别贴在绘图区两侧，不再压进曲线。
        for (int i = 0; i <= 2; i++) {
            float y = topPad + plotH * i / 2f;
            canvas.drawLine(leftPad, y, w - rightPad, y, grid);
            double sv = cacheNiceMax * (2 - i) / 2.0;
            canvas.drawText(axisVal(sv), leftPad - dp(8),
                    y - (axis.ascent() + axis.descent()) / 2, axis);
            String pct = String.format(Locale.US, "%d%%", 100 - i * 50);
            canvas.drawText(pct, w - rightPad + dp(8),
                    y - (axisRight.ascent() + axisRight.descent()) / 2, axisRight);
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
        // 速度下方轻渐变填充，电量保留清晰的蓝线；两条曲线共用绘图区和展开进度。
        scratchSpeedArea.set(scratchSpeedPath);
        scratchSpeedArea.lineTo(xs[m - 1], topPad + plotH);
        scratchSpeedArea.lineTo(xs[0], topPad + plotH);
        scratchSpeedArea.close();
        canvas.save();
        canvas.clipRect(leftPad - dp(2), topPad - dp(2), leftPad + plotW * reveal + dp(2), topPad + plotH + dp(2));
        canvas.drawPath(scratchSpeedArea, speedArea);
        canvas.drawPath(scratchSpeedPath, line);
        canvas.drawPath(scratchBatPath, batLine);
        canvas.restore();
        if (reveal <= 0.995f) return;

        // 图上只留点、不写字：数值统一放在图下一行固定文案，任何数据量都不会压字。
        canvas.drawCircle(cacheXs[cachePeak], cacheYs[cachePeak], dp(5.5f), markerSurface);
        canvas.drawCircle(cacheXs[cachePeak], cacheYs[cachePeak], dp(3.5f), dot);
        if (cacheFirstValid >= 0) {
            canvas.drawCircle(cacheXs[cacheFirstValid], cacheBy[cacheFirstValid], dp(5), markerSurface);
            canvas.drawCircle(cacheXs[cacheFirstValid], cacheBy[cacheFirstValid], dp(3), batLine);
        }
        if (cacheLastValid >= 0 && cacheLastValid != cacheFirstValid) {
            canvas.drawCircle(cacheXs[cacheLastValid], cacheBy[cacheLastValid], dp(5), markerSurface);
            canvas.drawCircle(cacheXs[cacheLastValid], cacheBy[cacheLastValid], dp(3), batLine);
        }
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

        int areaRgb = getColor(R.color.chart_speed) & 0x00FFFFFF;
        speedArea.setShader(new android.graphics.LinearGradient(0, topPad, 0, topPad + plotH,
                areaRgb | 0x20000000, areaRgb | 0x02000000, android.graphics.Shader.TileMode.CLAMP));
        float[] raw = new float[n];
        for (int i = 0; i < n; i++) raw[i] = values.get(i).floatValue();
        // 1 秒采样、几千个点时，逐点绘制只会变成一片毛刺：
        // 先做约 5 秒居中滑动平均压掉抖动，再按像素预算做 min/max 包络降采样。
        cacheSmoothed = com.example.c2monitor.domain.ChartSampling.smooth(raw, 2);
        int maxPoints = Math.max(48, (int) (plotW / dp(2)));
        cacheIdx = com.example.c2monitor.domain.ChartSampling.envelopeIndices(cacheSmoothed, maxPoints);
        cacheNiceMax = com.example.c2monitor.domain.ChartScale.speedMax(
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

    private boolean stackLegend(float width) {
        return dp(52) + label.measureText(getContext().getString(R.string.chart_legend_speed))
                + batLabel.measureText(getContext().getString(R.string.chart_legend_battery)) > width;
    }

    /** 两种单位分别靠左右刻度对齐；文字统一用正文色，色点区分曲线。 */
    private void drawLegend(Canvas canvas, float x, float y, float width) {
        String speed = getContext().getString(R.string.chart_legend_speed);
        String battery = getContext().getString(R.string.chart_legend_battery);
        float centerOffset = (label.ascent() + label.descent()) / 2;
        legendDot.setColor(getColor(R.color.chart_speed));
        canvas.drawCircle(x + dp(4), y + centerOffset, dp(3), legendDot);
        canvas.drawText(speed, x + dp(16), y, label);
        float x2 = x + width - batLabel.measureText(battery) - dp(16);
        if (stackLegend(width)) {
            x2 = x;
            y += label.descent() - label.ascent() + dp(8);
        }
        legendDot.setColor(getColor(R.color.chart_battery));
        canvas.drawCircle(x2 + dp(4), y + centerOffset, dp(3), legendDot);
        canvas.drawText(battery, x2 + dp(16), y, batLabel);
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
        String endLabel = com.example.c2monitor.domain.ChartTimeAxis.elapsedLabel(totalMin);
        float endWidth = timeAxis.measureText(endLabel);
        float endLeft = x0 + width - endWidth;
        int maxTicks = Math.max(2, (int) (width / (endWidth + dp(18))));
        List<Double> ticks = com.example.c2monitor.domain.ChartTimeAxis.minuteTicks(span, maxTicks);
        float previousRight = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < ticks.size(); i++) {
            double minute = ticks.get(i);
            float x = com.example.c2monitor.domain.ChartTimeAxis.xForMinute(minute, totalMin, x0, width);
            String txt = com.example.c2monitor.domain.ChartTimeAxis.elapsedLabel(minute);
            float tw = timeAxis.measureText(txt);
            float tx = Math.max(x0, Math.min(x0 + width - tw, x - tw / 2f));
            boolean last = i == ticks.size() - 1;
            // 优先保留真实结束时刻，其余标签必须同时避开已绘文字和末尾标签。
            if (!last && (tx < previousRight + dp(8) || tx + tw + dp(8) > endLeft)) continue;
            canvas.drawLine(x, axisY - dp(6), x, axisY - dp(2), timeAxis);
            canvas.drawText(txt, tx, axisY - timeAxis.ascent(), timeAxis);
            previousRight = tx + tw;
        }
    }

    private void drawHorizontalBars(Canvas canvas, int w, int h) {
        if (barsWidth != w) measureBars(w);
        BarsLayout layout = barsLayout;
        int n = layout.count;
        if (n == 0) { drawEmpty(canvas, w, h); return; }
        float right = w - layout.inset;
        float left = layout.inset + (layout.detailWidth > 0 ? layout.detailWidth + dp(12) : 0);
        float plotW = Math.max(0, right - left);
        double max = 1;
        for (double v : values) max = Math.max(max, v);
        double niceMax = com.example.c2monitor.domain.ChartScale.niceMax(max);
        float bh = dp(6);
        // 每一行都有日期和数值；增加行高后不再抽稀或隐藏时间标签。
        canvas.getClipBounds(barClip);
        for (int i = 0; i < n; i++) {
            float top = layout.inset + i * layout.rowHeight;
            if (top > barClip.bottom || top + layout.rowHeight < barClip.top) continue;
            float local = Math.max(0f, Math.min(1f, (reveal * (n + 4) - i) / 4f));
            float eased = 1f - (1f - local) * (1f - local) * (1f - local);
            int alpha = (int) (255 * Math.min(1f, local * 1.6f));
            barDate.setAlpha(alpha); barDetail.setAlpha(alpha); valueLabel.setAlpha(alpha);
            float dateBaseline = top - barDate.ascent();
            float valueBaseline = layout.stackValues
                    ? top + (barDate.descent() - barDate.ascent()) + dp(4) - valueLabel.ascent()
                    : top - valueLabel.ascent();
            canvas.drawText(timeLabels.get(i), layout.inset, dateBaseline, barDate);
            canvas.drawText(barValues.get(i), right, valueBaseline, valueLabel);
            float detailTop = top + layout.headerHeight + dp(4);
            float detailBaseline = detailTop - barDetail.ascent();
            canvas.drawText(barDetailAt(i), layout.inset, detailBaseline, barDetail);
            float center = detailTop + layout.detailHeight / 2f;
            drawBar(canvas, left, center - bh / 2, plotW, bh, barTrack);
            float bw = com.example.c2monitor.domain.ChartLayout.barWidth(values.get(i), niceMax, plotW) * eased;
            drawBar(canvas, left, center - bh / 2, bw, bh, dot);
        }
        barDate.setAlpha(255); barDetail.setAlpha(255); valueLabel.setAlpha(255);
    }

    /** 相同零点、仅数据端圆角，短条也遵循真实比例。 */
    private void drawBar(Canvas canvas, float left, float top, float width, float height, Paint paint) {
        if (width <= 0) return;
        float radius = Math.min(dp(4), width / 2);
        canvas.drawRoundRect(left, top, left + width, top + height, radius, radius, paint);
        canvas.drawRect(left, top, left + radius, top + height, paint);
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
