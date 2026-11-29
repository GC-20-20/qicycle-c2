package com.example.c2monitor.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import java.util.List;

/** 速度曲线（Canvas 自绘，无第三方依赖）。 */
public class ChartView extends View {
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private List<Double> values;
    private boolean barMode;

    public ChartView(Context c) { this(c, null); }
    public ChartView(Context c, AttributeSet a) {
        super(c, a);
        line.setColor(0xFF1B6EF3); line.setStrokeWidth(4f); line.setStyle(Paint.Style.STROKE);
        line.setStrokeJoin(Paint.Join.ROUND); line.setStrokeCap(Paint.Cap.ROUND);
        grid.setColor(0xFFE3E8EF); grid.setStrokeWidth(2f);
        bar.setColor(0xFF1B6EF3); bar.setStyle(Paint.Style.FILL);
    }

    public void setValues(List<Double> v) { this.values = v; this.barMode = false; invalidate(); }
    public void setBars(List<Double> v) { this.values = v; this.barMode = true; invalidate(); }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        canvas.drawColor(Color.WHITE);
        float pad = 16f;
        canvas.drawLine(pad, h - pad, w - pad, h - pad, grid);
        if (values == null || values.isEmpty()) return;
        double max = 1;
        for (double v : values) max = Math.max(max, v);
        if (barMode) {
            float totalW = w - 2 * pad;
            float slot = totalW / values.size();
            float bw = Math.max(4f, slot * 0.6f);
            for (int i = 0; i < values.size(); i++) {
                float x = pad + i * slot + (slot - bw) / 2;
                float bh = (float) (values.get(i) / max) * (h - 2 * pad);
                canvas.drawRect(x, h - pad - bh, x + bw, h - pad, bar);
            }
            return;
        }
        if (values.size() == 1) {
            float cx = w / 2f;
            float cy = h - pad - (float) (values.get(0) / max) * (h - 2 * pad);
            canvas.drawCircle(cx, cy, 10f, bar);
            return;
        }
        float step = (w - 2 * pad) / (values.size() - 1);
        float prevX = pad, prevY = h - pad;
        for (int i = 0; i < values.size(); i++) {
            float x = pad + i * step;
            float y = h - pad - (float) (values.get(i) / max) * (h - 2 * pad);
            if (i > 0) canvas.drawLine(prevX, prevY, x, y, line);
            prevX = x; prevY = y;
        }
    }
}
