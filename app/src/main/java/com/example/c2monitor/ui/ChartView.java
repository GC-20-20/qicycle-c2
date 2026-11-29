package com.example.c2monitor.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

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
    private List<Double> values;
    private boolean barMode;
    private String unit = "km/h";
    private List<Double> battery;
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
    }

    /** 设置曲线纵轴单位，默认 km/h；统计页可传 km。 */
    public void setUnit(String u) { this.unit = u == null ? "" : u; invalidate(); }

    public void setValues(List<Double> v) {
        this.values = v; this.battery = null; this.timeLabels = null; this.barMode = false; invalidate();
    }
    public void setBars(List<Double> v) {
        this.values = v; this.battery = null; this.timeLabels = null; this.barMode = true; invalidate();
    }

    /** 横向条形图：左侧时间标签，右侧数值，底部时间轴刻度。 */
    public void setHorizontalBars(List<Double> v, List<String> labels) {
        this.values = v; this.timeLabels = labels; this.battery = null; this.barMode = true; invalidate();
    }

    /** 双折线：左轴速度（蓝），右轴电量 0..100（绿）。 */
    public void setDual(List<Double> speed, List<Double> batteryPct) {
        this.values = speed; this.battery = batteryPct; this.timeLabels = null; this.barMode = false; invalidate();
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
            drawDual(canvas, w, h, leftPad, dualRightPad, topPad, plotH);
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
        float prevX = leftPad, prevY = topPad + plotH;
        int maxIdx = 0;
        for (int i = 1; i < values.size(); i++) if (values.get(i) > values.get(maxIdx)) maxIdx = i;
        for (int i = 0; i < values.size(); i++) {
            float x = leftPad + i * step;
            float y = topPad + plotH - (float) (values.get(i) / niceMax) * plotH;
            if (i > 0) canvas.drawLine(prevX, prevY, x, y, line);
            prevX = x; prevY = y;
        }
        // 峰值圆点与数值标注。
        float mx = leftPad + maxIdx * step;
        float my = topPad + plotH - (float) (values.get(maxIdx) / niceMax) * plotH;
        canvas.drawCircle(mx, my, 7f, dot);
        String mtxt = "峰值 " + formatVal(values.get(maxIdx)) + " " + unit;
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
        canvas.drawText("■ 速度", leftPad, 22f, label);
        canvas.drawText("■ 电量", leftPad + 130f, 22f, batLabel);

        int n = Math.min(values.size(), battery.size());
        if (n < 1) return;
        float step = n > 1 ? (w - leftPad - rightPad) / (n - 1) : 0;
        float prevSX = 0, prevSY = 0, prevBX = 0, prevBY = 0;
        int peakIdx = 0;
        for (int i = 1; i < n; i++) if (values.get(i) > values.get(peakIdx)) peakIdx = i;
        for (int i = 0; i < n; i++) {
            float x = leftPad + i * step;
            float sy = com.example.c2monitor.domain.ChartScale.yFor(values.get(i), niceMax, topPad, plotH);
            float by = com.example.c2monitor.domain.ChartScale.yFor(battery.get(i), 100, topPad, plotH);
            if (i > 0) {
                canvas.drawLine(prevSX, prevSY, x, sy, line);
                if (battery.get(i) >= 0 && battery.get(i - 1) >= 0)
                    canvas.drawLine(prevBX, prevBY, x, by, batLine);
            }
            if (i == peakIdx) {
                canvas.drawCircle(x, sy, 7f, dot);
                drawAnnotation(canvas, w, x, sy - 16f,
                        com.example.c2monitor.domain.ChartAnnotations.peakSpeedText(values), label);
            }
            if (i == 0 || i == n - 1) {
                canvas.drawCircle(x, by, 7f, batLine);
                String txt = com.example.c2monitor.domain.ChartAnnotations.batteryText(
                        i == 0 ? "起始电量" : "结束电量", battery.get(i).intValue());
                drawAnnotation(canvas, w, x, by + (i == 0 ? 34f : -14f), txt, batLabel);
            }
            prevSX = x; prevSY = sy; prevBX = x; prevBY = by;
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
        String txt = "暂无数据";
        float tw = label.measureText(txt);
        canvas.drawText(txt, (w - tw) / 2f, h / 2f, label);
    }

    private static String formatVal(double v) {
        return String.format(Locale.US, v >= 10 ? "%.0f" : "%.1f", v);
    }
}
