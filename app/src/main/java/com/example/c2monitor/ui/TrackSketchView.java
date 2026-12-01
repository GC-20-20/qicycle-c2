package com.example.c2monitor.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import com.example.c2monitor.R;

import com.example.c2monitor.data.RideRepository;
import com.example.c2monitor.domain.TrackReplay;

import java.util.ArrayList;
import java.util.List;

/** 离线轨迹示意：方向箭头 + 起终点；支持按采样点回放，亮点带拖尾。 */
public class TrackSketchView extends View {
    private static final int ARROW_COUNT = 8;
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trail = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint startDot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint endDot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arrow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint head = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint faint = new Paint(line);
    private List<TrackReplay.Frame> frames = new ArrayList<>();
    private List<RideViewData.Point> cachedPts = new ArrayList<>();
    private float[] cachedXs = new float[0], cachedYs = new float[0];
    private int cachedW, cachedH;
    private int replayIndex = -1; // -1 表示不回放，显示完整轨迹

    public TrackSketchView(Context c) { this(c, null); }
    public TrackSketchView(Context c, AttributeSet a) {
        super(c, a);
        bg.setColor(0xFFF4F6F9); bg.setStyle(Paint.Style.FILL);
        line.setColor(0xFF1B6EF3); line.setStrokeWidth(6f); line.setStyle(Paint.Style.STROKE);
        line.setStrokeJoin(Paint.Join.ROUND); line.setStrokeCap(Paint.Cap.ROUND);
        trail.setColor(0xFF34C759); trail.setStrokeWidth(8f); trail.setStyle(Paint.Style.STROKE);
        trail.setStrokeJoin(Paint.Join.ROUND); trail.setStrokeCap(Paint.Cap.ROUND);
        hint.setColor(0xFF6B7280); hint.setTextSize(28f);
        startDot.setColor(0xFF34C759); startDot.setStyle(Paint.Style.FILL);
        endDot.setColor(0xFFE5484D); endDot.setStyle(Paint.Style.FILL);
        arrow.setColor(0xFF1B6EF3); arrow.setStrokeWidth(4f);
        arrow.setStyle(Paint.Style.STROKE); arrow.setStrokeCap(Paint.Cap.ROUND);
        head.setColor(0xFFFFFFFF); head.setStyle(Paint.Style.FILL);
        faint.setAlpha(60);
    }

    public void setTrack(List<RideRepository.ChartPoint> raw) {
        List<TrackReplay.Sample> samples = new ArrayList<>();
        if (raw != null) for (RideRepository.ChartPoint p : raw)
            samples.add(new TrackReplay.Sample(p.lat, p.lng, p.speedKmh, p.batteryPct));
        frames = TrackReplay.frames(samples);
        cachedPts = new ArrayList<>();
        for (TrackReplay.Frame f : frames) cachedPts.add(new RideViewData.Point(f.lat, f.lng));
        cachedXs = new float[frames.size()];
        cachedYs = new float[frames.size()];
        cachedW = 0; cachedH = 0;
        replayIndex = -1;
        invalidate();
    }

    public int frameCount() { return frames.size(); }
    public TrackReplay.Frame frameAt(int i) {
        return i >= 0 && i < frames.size() ? frames.get(i) : null;
    }

    public void setReplayIndex(int index) {
        int clamped = index < -1 ? -1 : Math.min(index, frames.size() - 1);
        if (clamped != replayIndex) { replayIndex = clamped; invalidate(); }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        canvas.drawRect(0, 0, w, h, bg);
        if (frames.size() < 2) {
            String txt = getContext().getString(frames.isEmpty() ? R.string.track_no_gps : R.string.track_not_enough);
            float tw = hint.measureText(txt);
            canvas.drawText(txt, (w - tw) / 2f, h / 2f, hint);
            return;
        }
        float pad = 32f;
        if (cachedW != w || cachedH != h || cachedXs.length != frames.size()) {
            RideViewData.TrackBox box = RideViewData.trackBox(cachedPts);
            for (int i = 0; i < frames.size(); i++) {
                RideViewData.Point n = RideViewData.normalize(cachedPts.get(i), box);
                cachedXs[i] = pad + (float) n.x * (w - 2 * pad);
                cachedYs[i] = pad + (float) n.y * (h - 2 * pad);
            }
            cachedW = w; cachedH = h;
        }
        float[] xs = cachedXs, ys = cachedYs;

        if (replayIndex < 0) {
            for (int i = 1; i < frames.size(); i++) canvas.drawLine(xs[i-1], ys[i-1], xs[i], ys[i], line);
            drawArrows(canvas, xs, ys);
            canvas.drawCircle(xs[0], ys[0], 10f, startDot);
            canvas.drawCircle(xs[xs.length-1], ys[ys.length-1], 10f, endDot);
            return;
        }

        // 回放：灰色完整轨迹 + 绿色拖尾 + 当前亮点。
        for (int i = 1; i < frames.size(); i++) canvas.drawLine(xs[i-1], ys[i-1], xs[i], ys[i], faint);
        for (int i = 1; i <= replayIndex; i++) canvas.drawLine(xs[i-1], ys[i-1], xs[i], ys[i], trail);
        canvas.drawCircle(xs[replayIndex], ys[replayIndex], 14f, head);
        canvas.drawCircle(xs[replayIndex], ys[replayIndex], 9f, trail);
        canvas.drawCircle(xs[0], ys[0], 8f, startDot);
        canvas.drawCircle(xs[xs.length-1], ys[ys.length-1], 8f, endDot);
    }

    private void drawArrows(Canvas canvas, float[] xs, float[] ys) {
        int step = Math.max(1, (xs.length - 1) / ARROW_COUNT);
        for (int i = step; i < xs.length; i += step) {
            float dx = xs[i] - xs[i - 1], dy = ys[i] - ys[i - 1];
            float len = (float) Math.hypot(dx, dy);
            if (len < 1f) continue;
            float ux = dx / len, uy = dy / len;
            float cx = xs[i], cy = ys[i];
            float size = 12f;
            canvas.drawLine(cx - ux * size - uy * size * 0.6f, cy - uy * size + ux * size * 0.6f,
                    cx, cy, arrow);
            canvas.drawLine(cx - ux * size + uy * size * 0.6f, cy - uy * size - ux * size * 0.6f,
                    cx, cy, arrow);
        }
    }
}
