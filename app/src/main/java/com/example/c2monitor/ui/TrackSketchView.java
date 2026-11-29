package com.example.c2monitor.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import com.example.c2monitor.data.RideRepository;

import java.util.ArrayList;
import java.util.List;

/** 离线轨迹示意：把 GPS 点连成折线，不加载瓦片地图。 */
public class TrackSketchView extends View {
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private List<RideViewData.Point> points = new ArrayList<>();

    public TrackSketchView(Context c) { this(c, null); }
    public TrackSketchView(Context c, AttributeSet a) {
        super(c, a);
        bg.setColor(0xFFF4F6F9); bg.setStyle(Paint.Style.FILL);
        line.setColor(0xFF1B6EF3); line.setStrokeWidth(6f); line.setStyle(Paint.Style.STROKE);
        line.setStrokeJoin(Paint.Join.ROUND); line.setStrokeCap(Paint.Cap.ROUND);
    }

    public void setTrack(List<RideRepository.TrackPoint> raw) {
        points = new ArrayList<>();
        if (raw != null) for (RideRepository.TrackPoint p : raw)
            points.add(new RideViewData.Point(p.lat, p.lng));
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        canvas.drawRect(0, 0, w, h, bg);
        if (points.size() < 2) return;
        RideViewData.TrackBox box = RideViewData.trackBox(points);
        float pad = 16f;
        float prevX = 0, prevY = 0;
        for (int i = 0; i < points.size(); i++) {
            RideViewData.Point n = RideViewData.normalize(points.get(i), box);
            float x = pad + (float) n.x * (w - 2 * pad);
            float y = pad + (float) n.y * (h - 2 * pad);
            if (i > 0) canvas.drawLine(prevX, prevY, x, y, line);
            prevX = x; prevY = y;
        }
    }
}
