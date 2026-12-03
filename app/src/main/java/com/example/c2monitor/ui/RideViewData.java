package com.example.c2monitor.ui;

import com.example.c2monitor.R;

import java.util.List;
import java.util.Locale;

/** 展示层纯函数：格式化、轨迹归一化、统计聚合。 */
public final class RideViewData {
    public static final boolean RECORD_REQUIRES_CONNECTED_DEVICE = true;
    public static final boolean HISTORY_DELETE_AVAILABLE = true;

    private RideViewData() {}

    public static String formatDuration(long ms) {
        if (ms < 0) ms = 0;
        long s = ms / 1000;
        return String.format(Locale.US, "%02d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60);
    }

    public static String formatDistance(double meters) {
        return String.format(Locale.US, "%.2f km", meters / 1000.0);
    }

    public static String formatSpeedValue(double kmh) {
        return !Double.isNaN(kmh) && !Double.isInfinite(kmh) && kmh >= 0
                ? String.format(Locale.US, "%.1f", kmh) : "--";
    }

    /** 触发原因标签：开始方式 + 结束方式；未知值显示为“未知”，不猜手动。 */
    public static String triggerLabel(String origin, String endReason) {
        String o = com.example.c2monitor.data.RideRepository.normalizeReason(origin);
        String e = com.example.c2monitor.data.RideRepository.normalizeReason(endReason);
        String start = "AUTO".equals(o) ? "自动开启" : ("MANUAL".equals(o) ? "手动开始" : "开始方式未知");
        String end = "AUTO".equals(e) ? "自动关闭" : ("MANUAL".equals(e) ? "手动关闭" : "结束方式未知");
        return start + " · " + end;
    }

    /** 本地化版本。 */
    public static String triggerLabel(android.content.Context c, String origin, String endReason) {
        String o = com.example.c2monitor.data.RideRepository.normalizeReason(origin);
        String e = com.example.c2monitor.data.RideRepository.normalizeReason(endReason);
        int startId = "AUTO".equals(o) ? R.string.trigger_auto_start
                : ("MANUAL".equals(o) ? R.string.trigger_manual_start : R.string.trigger_unknown_start);
        int endId = "AUTO".equals(e) ? R.string.trigger_auto_end
                : ("MANUAL".equals(e) ? R.string.trigger_manual_end : R.string.trigger_unknown_end);
        return c.getString(R.string.trigger_format, c.getString(startId), c.getString(endId));
    }

    public static final class Point {
        public final double lat, lng;
        public final double x, y; // 仅归一化后的坐标使用；GPS 点为 0
        public Point(double lat, double lng) { this(lat, lng, 0, 0); }
        private Point(double lat, double lng, double x, double y) {
            this.lat = lat; this.lng = lng; this.x = x; this.y = y;
        }
    }

    public static final class TrackBox {
        public final double minLat, maxLat, minLng, maxLng;
        TrackBox(double minLat, double maxLat, double minLng, double maxLng) {
            this.minLat = minLat; this.maxLat = maxLat; this.minLng = minLng; this.maxLng = maxLng;
        }
    }

    public static TrackBox trackBox(List<Point> pts) {
        if (pts == null || pts.isEmpty()) return new TrackBox(0, 0, 0, 0);
        double minLat = pts.get(0).lat, maxLat = minLat, minLng = pts.get(0).lng, maxLng = minLng;
        for (Point p : pts) {
            minLat = Math.min(minLat, p.lat); maxLat = Math.max(maxLat, p.lat);
            minLng = Math.min(minLng, p.lng); maxLng = Math.max(maxLng, p.lng);
        }
        return new TrackBox(minLat, maxLat, minLng, maxLng);
    }

    /** 归一化到 0..1 方形区域；纬度小在上，绘制时由 View 翻转。 */
    public static Point normalize(Point p, TrackBox box) {
        double latSpan = box.maxLat - box.minLat;
        double lngSpan = box.maxLng - box.minLng;
        double span = Math.max(latSpan, lngSpan);
        if (span <= 0) return new Point(0.5, 0.5, 0.5, 0.5);
        double x = (p.lng - box.minLng) / span;
        double y = (box.maxLat - p.lat) / span; // 北在上
        return new Point(p.lat, p.lng, Math.max(0, Math.min(1, x)), Math.max(0, Math.min(1, y)));
    }

    public static double avgDistance(double a, double b) { return (a + b) / 2; }
}
