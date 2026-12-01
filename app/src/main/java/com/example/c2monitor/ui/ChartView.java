package com.example.c2monitor.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

import com.example.c2monitor.R;

import java.util.List;
import java.util.Locale;

/** 速度曲线 / 统计柱状图（Canvas 自绘，带数值标注，无第三方依赖）。 */
public class ChartView extends View {
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint batLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint batLabel = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint timeAxis = new Paint(Paint.ANTI_ALIAS_FLAG);
    // 复用绘制缓冲，避免每次 onDraw 都分配数组/Path（审查第 5 项）。
    private final Path scratchSpeedPath = new Path();
    private final Path scratchBatPath = new Path();
    private final Path scratchLinePath = new Path();
    private float[] scratchXs = new float[0], scratchYs = new float[0], scratchBy = new float[0];
    private List<Double> values;
    private boolean barMode;
    private String unit = "km/h";
    private List<Double> battery;
    private List<Long> sampleTimes; // 采样时间戳，用于曲线底部时间轴
    private List<String> timeLabels;

    public ChartView(Context c) { this(c, null); }
    public ChartView(Context c, AttributeSet a) {
        super(c, a);
        line.setColor(0xFF1B6EF3); line.setStrokeWidth(4f); line.setStyle(Paint.Style.STROKE);
        line.setStrokeJoin(Paint.Join.ROUND); line.setStrokeCap(Paint.Cap.ROUND);
        grid.setColor(0xFFE3E8EF); grid.setStrokeWidth(2f);
        bar.setColor(0xFF1B6EF3); bar.setStyle(Paint.Style.FILL);
        label.setColor(0xFF6B7280); label.setTextSize(22f);
        dot.setColor(0xFF1B6EF3); dot.setStyle(Paint.Style.FILL);
        batLine.setColor(0xFF34C759); batLine.setStrokeWidth(3f);
        batLine.setStyle(Paint.Style.STROKE); batLine.setStrokeCap(Paint.Cap.ROUND);
        batLabel.setColor(0xFF34C759); batLabel.setTextSize(20f);
        timeAxis.setColor(0xFF9CA3AF); timeAxis.setStrokeWidth(2f); timeAxis.setTextSize(18f);
    }

    /** 设置曲线纵轴单位，默认 km/h；统计页可传 km。 */
    public void setUnit(String u) { this.unit = u == null ? "" : u; invalidate(); }

    public void setValues(List<Double> v) {
        this.values = v; this.battery = null; this.sampleTimes = null; this.timeLabels = null; this.barMode = false; invalidate();
    }
    public void setBars(List<Double> v) {
        this.values = v; this.battery = null; this.sampleTimes = null; this.timeLabels = null; this.barMode = true; invalidate();
    }

    /** 横向条形图：左侧时间标签，右侧数值，底部时间轴刻度。 */
    public void setHorizontalBars(List<Double> v, List<String> labels) {
        this.values = v; this.timeLabels = labels; this.battery = null; this.sampleTimes = null; this.barMode = true; invalidate();
    }

    /** 双折线：左轴速度（蓝），右轴电量 0..100（绿）。 */
    public void setDual(List<Double> speed, List<Double> batteryPct) {
        setDual(speed, batteryPct, null);
    }

    /** 双折线 + 底部时间轴：times 为各采样点时间戳（毫秒），可为 null。 */
    public void setDual(List<Double> speed, List<Double> batteryPct, List<Long> times) {
        this.values = speed; this.battery = batteryPct; this.sampleTimes = times;
        this.timeLabels = null; this.barMode = false; invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        canvas.drawColor(Color.WHITE);
        float leftPad = 96f, rightPad = 24f, topPad = 40f, bottomPad = 44f;
        float plotH = h - topPad - bottomPad;
        if (plotH <= 0) return;

        if (values == null || values.isEmpty()) {
            drawEmpty(canvas, w, h);
            return;
        }
        if (battery != null) {
            float dualRightPad = com.example.c2monitor.domain.ChartLayout.rightAxisPad(batLabel.getTextSize());
            float axisH = (sampleTimes != null && sampleTimes.size() >= 2) ? 22f : 0f;
            drawDual(canvas, w, h, leftPad, dualRightPad, topPad, plotH - axisH);
            if (axisH > 0) drawTimeAxis(canvas, w, h, leftPad, dualRightPad, topPad, plotH - axisH);
            return;
        }
        if (barMode && timeLabels != null) {
            drawHorizontalBars(canvas, w, h);
            return;
        }
        double max = 1;
        for (double v : values) max = Math.max(max, v);
        double niceMax = com.example.c2monitor.domain.ChartScale.niceMax(max);

        // 三条水平网格 + 纵轴数值标注：0、半程、满程。
        for (int i = 0; i <= 2; i++) {
            float y = topPad + plotH * i / 2f;
            canvas.drawLine(leftPad, y, w - rightPad, y, grid);
            double val = niceMax * (2 - i) / 2.0;
            String txt = String.format(Locale.US, "%s %s", formatVal(val), unit).trim();
            canvas.drawText(txt, 8f, y + 8f, label);
        }

        if (barMode) {
            float totalW = w - leftPad - rightPad;
            float slot = totalW / values.size();
            float bw = Math.max(8f, Math.min(36f, slot * 0.6f));
            for (int i = 0; i < values.size(); i++) {
                float x = leftPad + i * slot + (slot - bw) / 2f;
                float bh = (float) (values.get(i) / niceMax) * plotH;
                canvas.drawRect(x, topPad + plotH - bh, x + bw, topPad + plotH, bar);
                String txt = formatVal(values.get(i));
                float tw = label.measureText(txt);
                canvas.drawText(txt, Math.max(4f, Math.min(w - tw - 4f, x + (bw - tw) / 2f)),
                        Math.max(16f, topPad + plotH - bh - 8f), label);
            }
            return;
        }

        float step = (w - leftPad - rightPad) / Math.max(1f, values.size() - 1);
        int maxIdx = 0;
        for (int i = 1; i < values.size(); i++) if (values.get(i) > values.get(maxIdx)) maxIdx = i;
        int cnt = values.size();
        ensureScratch(cnt);
        for (int i = 0; i < cnt; i++)
            scratchYs[i] = topPad + plotH - (float) (values.get(i) / niceMax) * plotH;
        scratchLinePath.reset();
        scratchLinePath.moveTo(leftPad, scratchYs[0]);
        for (int i = 0; i < cnt - 1; i++) {
            double[] cy = com.example.c2monitor.domain.ChartSmoothing.controlY(
                    com.example.c2monitor.domain.ChartSmoothing.yAt(scratchYs, i - 1),
                    scratchYs[i], scratchYs[i + 1],
                    com.example.c2monitor.domain.ChartSmoothing.yAt(scratchYs, i + 2));
            float x0 = leftPad + i * step, x1 = x0 + step;
            float[] cx = com.example.c2monitor.domain.ChartTimeAxis.controlX(x0, x1);
            scratchLinePath.cubicTo(cx[0],
                    (float) com.example.c2monitor.domain.ChartSmoothing.clampY(cy[0], topPad, topPad + plotH),
                    cx[1],
                    (float) com.example.c2monitor.domain.ChartSmoothing.clampY(cy[1], topPad, topPad + plotH),
                    x1, scratchYs[i + 1]);
        }
        canvas.drawPath(scratchLinePath, line);
        // 峰值圆点与数值标注。
        float mx = leftPad + maxIdx * step;
        float my = topPad + plotH - (float) (values.get(maxIdx) / niceMax) * plotH;
        canvas.drawCircle(mx, my, 7f, dot);
        String mtxt = getContext().getString(R.string.chart_peak, values.get(maxIdx));
        float mtw = label.measureText(mtxt);
        canvas.drawText(mtxt, Math.max(4f, Math.min(w - mtw - 4f, mx - mtw / 2f)),
                Math.max(20f, my - 14f), label);
    }

    private void drawDual(Canvas canvas, int w, int h,
                          float leftPad, float rightPad, float topPad, float plotH) {
        double max = 1;
        for (double v : values) max = Math.max(max, v);
        double niceMax = com.example.c2monitor.domain.ChartScale.niceMax(max);

        // 左轴：速度；右轴：电量 0..100。
        for (int i = 0; i <= 2; i++) {
            float y = topPad + plotH * i / 2f;
            canvas.drawLine(leftPad, y, w - rightPad, y, grid);
            double sv = niceMax * (2 - i) / 2.0;
            canvas.drawText(String.format(Locale.US, "%s km/h", formatVal(sv)), 8f, y + 8f, label);
            canvas.drawText(String.format(Locale.US, "%d%%", 100 - i * 50), w - rightPad + 6f, y + 8f, batLabel);
        }
        // 图例。
        canvas.drawText(getContext().getString(R.string.chart_legend_speed), leftPad, 22f, label);
        canvas.drawText(getContext().getString(R.string.chart_legend_battery), leftPad + 130f, 22f, batLabel);

        int n = Math.min(values.size(), battery.size());
        if (n < 1) return;
        float plotW = w - leftPad - rightPad;
        int peakIdx = 0;
        for (int i = 1; i < n; i++) if (values.get(i) > values.get(peakIdx)) peakIdx = i;

        // 曲线与时间轴共用同一套“真实时间 → x”映射（审查第 1 项）。
        ensureScratch(n);
        for (int i = 0; i < n; i++) {
            scratchXs[i] = leftPad + (float) com.example.c2monitor.domain.ChartTimeAxis
                    .timeFraction(sampleTimes, i, n) * plotW;
            scratchYs[i] = com.example.c2monitor.domain.ChartScale.yFor(values.get(i), niceMax, topPad, plotH);
            double b = battery.get(i);
            scratchBy[i] = b >= 0
                    ? com.example.c2monitor.domain.ChartScale.yFor(b, 100, topPad, plotH)
                    : Float.NaN; // -1 未知电量：不连线、不画点（审查第 2 项）
        }

        // Catmull-Rom 平滑：曲线严格经过每个数据点，峰值标注与曲线一致（审查第 3 项）。
        scratchSpeedPath.reset();
        scratchSpeedPath.moveTo(scratchXs[0], scratchYs[0]);
        for (int i = 0; i < n - 1; i++) {
            double[] cy = com.example.c2monitor.domain.ChartSmoothing.controlY(
                    com.example.c2monitor.domain.ChartSmoothing.yAt(scratchYs, i - 1),
                    scratchYs[i], scratchYs[i + 1],
                    com.example.c2monitor.domain.ChartSmoothing.yAt(scratchYs, i + 2));
            float[] cx = com.example.c2monitor.domain.ChartTimeAxis.controlX(scratchXs[i], scratchXs[i + 1]);
            scratchSpeedPath.cubicTo(cx[0],
                    (float) com.example.c2monitor.domain.ChartSmoothing.clampY(cy[0], topPad, topPad + plotH),
                    cx[1],
                    (float) com.example.c2monitor.domain.ChartSmoothing.clampY(cy[1], topPad, topPad + plotH),
                    scratchXs[i + 1], scratchYs[i + 1]);
        }
        canvas.drawPath(scratchSpeedPath, line);

        // 电量曲线：只在相邻两点都有效时连接；无效点断开，绝不画到 0%（审查第 2 项）。
        scratchBatPath.reset();
        for (int i = 0; i < n - 1; i++) {
            if (Float.isNaN(scratchBy[i]) || Float.isNaN(scratchBy[i + 1])) continue;
            // 该段的起点：若前一点无效或这是第一段，需要 moveTo。
            if (i == 0 || Float.isNaN(scratchBy[i - 1]))
                scratchBatPath.moveTo(scratchXs[i], scratchBy[i]);
            double y0 = (i >= 1 && !Float.isNaN(scratchBy[i - 1])) ? scratchBy[i - 1] : scratchBy[i];
            double y3 = (i + 2 < n && !Float.isNaN(scratchBy[i + 2])) ? scratchBy[i + 2] : scratchBy[i + 1];
            double[] cy = com.example.c2monitor.domain.ChartSmoothing.controlY(
                    y0, scratchBy[i], scratchBy[i + 1], y3);
            float[] cx = com.example.c2monitor.domain.ChartTimeAxis.controlX(scratchXs[i], scratchXs[i + 1]);
            scratchBatPath.cubicTo(cx[0],
                    (float) com.example.c2monitor.domain.ChartSmoothing.clampY(cy[0], topPad, topPad + plotH),
                    cx[1],
                    (float) com.example.c2monitor.domain.ChartSmoothing.clampY(cy[1], topPad, topPad + plotH),
                    scratchXs[i + 1], scratchBy[i + 1]);
        }
        canvas.drawPath(scratchBatPath, batLine);

        // 峰值标注落在真实数据点上，平滑后曲线也经过该点。
        canvas.drawCircle(scratchXs[peakIdx], scratchYs[peakIdx], 7f, dot);
        drawAnnotation(canvas, w, scratchXs[peakIdx], scratchYs[peakIdx] - 16f,
                com.example.c2monitor.domain.ChartAnnotations.peakSpeedText(getContext(), values), label);
        // 电量起止标注只画在有效点上，且用真实的首/末有效电量值。
        int firstValid = -1, lastValid = -1;
        for (int i = 0; i < n; i++) if (!Float.isNaN(scratchBy[i])) { if (firstValid < 0) firstValid = i; lastValid = i; }
        if (firstValid == lastValid && firstValid >= 0) {
            // 只有一个有效电量点：画一次，标注为“电量”，避免起止两行重叠。
            int i = firstValid;
            canvas.drawCircle(scratchXs[i], scratchBy[i], 7f, batLine);
            drawAnnotation(canvas, w, scratchXs[i], scratchBy[i] - 14f,
                    com.example.c2monitor.domain.ChartAnnotations.batteryText(getContext().getString(R.string.chart_battery_single), battery.get(i).intValue()), batLabel);
        } else {
            for (int i : new int[]{firstValid, lastValid}) {
                if (i < 0 || Float.isNaN(scratchBy[i])) continue;
                canvas.drawCircle(scratchXs[i], scratchBy[i], 7f, batLine);
                String txt = com.example.c2monitor.domain.ChartAnnotations.batteryText(
                        getContext().getString(i == firstValid ? R.string.chart_battery_start : R.string.chart_battery_end), battery.get(i).intValue());
                drawAnnotation(canvas, w, scratchXs[i], scratchBy[i] + (i == firstValid ? 34f : -14f), txt, batLabel);
            }
        }
    }

    private void ensureScratch(int n) {
        if (scratchXs.length < n) {
            scratchXs = new float[n];
            scratchYs = new float[n];
            scratchBy = new float[n];
        }
    }

    /** 曲线底部的极简时间轴：浅灰基线 + 少量分钟刻度，不遮挡曲线。 */
    private void drawTimeAxis(Canvas canvas, int w, int h, float leftPad, float rightPad,
                              float topPad, float plotH) {
        long span = com.example.c2monitor.domain.ChartTimeAxis.spanMs(sampleTimes);
        if (span <= 0) return;
        double totalMin = span / 60000.0;
        float axisY = topPad + plotH + 14f;
        float x0 = leftPad, width = w - leftPad - rightPad;
        canvas.drawLine(x0, axisY - 4f, x0 + width, axisY - 4f, timeAxis);
        int maxTicks = Math.max(2, (int) (width / 70f));
        for (double m : com.example.c2monitor.domain.ChartTimeAxis.minuteTicks(span, maxTicks)) {
            float x = com.example.c2monitor.domain.ChartTimeAxis.xForMinute(m, totalMin, x0, width);
            canvas.drawLine(x, axisY - 6f, x, axisY - 2f, timeAxis);
            String txt = m >= 10 ? getContext().getString(R.string.chart_minute_short, m)
                    : getContext().getString(R.string.chart_minute, m);
            float tw = timeAxis.measureText(txt);
            float tx = Math.max(2f, Math.min(w - tw - 2f, x - tw / 2f));
            canvas.drawText(txt, tx, axisY + 14f, timeAxis);
        }
    }

    private static void drawAnnotation(Canvas canvas, int w, float x, float y,
                                       String text, Paint paint) {
        float tw = paint.measureText(text);
        float tx = Math.max(4f, Math.min(w - tw - 4f, x - tw / 2f));
        canvas.drawText(text, tx, Math.max(16f, y), paint);
    }

    private void drawHorizontalBars(Canvas canvas, int w, int h) {
        float leftPad = 96f, rightPad = 64f, topPad = 16f, bottomPad = 52f;
        float plotW = w - leftPad - rightPad;
        float plotH = h - topPad - bottomPad;
        if (plotW <= 0 || plotH <= 0 || values.isEmpty()) { drawEmpty(canvas, w, h); return; }

        double max = 1;
        for (double v : values) max = Math.max(max, v);
        double niceMax = com.example.c2monitor.domain.ChartScale.niceMax(max);
        int n = Math.min(values.size(), timeLabels.size());
        float slot = plotH / n;
        float bh = Math.max(8f, Math.min(28f, slot * 0.62f));

        // 纵向网格 + 横轴数值刻度。
        for (int i = 0; i <= 2; i++) {
            float x = leftPad + plotW * i / 2f;
            canvas.drawLine(x, topPad, x, topPad + plotH, grid);
            String txt = String.format(Locale.US, "%s %s", formatVal(niceMax * i / 2.0), unit).trim();
            canvas.drawText(txt, Math.max(4f, x - label.measureText(txt) / 2), h - 28f, label);
        }

        int tick = com.example.c2monitor.domain.ChartLayout.timeTickStep(n);
        for (int i = 0; i < n; i++) {
            float y = topPad + i * slot + (slot - bh) / 2f;
            float bw = com.example.c2monitor.domain.ChartLayout.barWidth(values.get(i), niceMax, plotW);
            canvas.drawRect(leftPad, y, leftPad + bw, y + bh, bar);
            String val = formatVal(values.get(i));
            canvas.drawText(val, Math.min(w - rightPad + 8f, leftPad + bw + 8f), y + bh - 2f, label);
            if (i % tick == 0 || i == n - 1) {
                String t = timeLabels.get(i);
                canvas.drawText(t, 6f, y + bh - 2f, label);
                canvas.drawLine(leftPad - 4f, y + bh, leftPad, y + bh, grid);
            }
        }
    }

    private void drawEmpty(Canvas canvas, int w, int h) {
        String txt = getContext().getString(R.string.chart_empty);
        float tw = label.measureText(txt);
        canvas.drawText(txt, (w - tw) / 2f, h / 2f, label);
    }

    private static String formatVal(double v) {
        return String.format(Locale.US, v >= 10 ? "%.0f" : "%.1f", v);
    }
}
