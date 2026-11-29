package com.example.c2monitor.ui;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/** 生成 GPX 1.1/XML，全部本地完成，不联网。 */
public final class GpxWriter {
    private GpxWriter() {}

    public static final class Point {
        public final double lat, lng;
        public final long tMs;
        public Point(double lat, double lng, long tMs) { this.lat = lat; this.lng = lng; this.tMs = tMs; }
    }

    public static String build(String name, List<Point> points) {
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        fmt.setTimeZone(TimeZone.getTimeZone("UTC"));
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        sb.append("<gpx version=\"1.1\" creator=\"C2 Monitor\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n");
        sb.append("<trk><name>").append(escape(name)).append("</name><trkseg>\n");
        if (points != null) {
            for (Point p : points) {
                sb.append(String.format(Locale.US, "<trkpt lat=\"%.6f\" lon=\"%.6f\"><time>%s</time></trkpt>\n",
                        p.lat, p.lng, fmt.format(new Date(p.tMs))));
            }
        }
        sb.append("</trkseg></trk>\n</gpx>\n");
        return sb.toString();
    }

    private static String escape(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
