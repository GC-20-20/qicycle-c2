package com.example.c2monitor.ui;

import java.util.List;
import java.util.Locale;

/** 把骑行采样点导出为 CSV 统计日志；不导出 BLE 原始 HEX。 */
public final class CsvWriter {
    private CsvWriter() {}

    public static final class Row {
        public final long tMs;
        public final double speedKmh;
        public final String source;
        public final Double lat, lng;
        public final int batteryPct, pulseRaw;
        public final boolean moving;
        public Row(long tMs, double speedKmh, String source, Double lat, Double lng,
                   int batteryPct, int pulseRaw, boolean moving) {
            this.tMs = tMs; this.speedKmh = speedKmh; this.source = source;
            this.lat = lat; this.lng = lng; this.batteryPct = batteryPct;
            this.pulseRaw = pulseRaw; this.moving = moving;
        }
    }

    public static String build(List<Row> rows) {
        StringBuilder sb = new StringBuilder();
        sb.append("time_ms,speed_kmh,speed_source,lat,lng,battery_pct,pulse_raw,is_moving\n");
        if (rows == null) return sb.toString();
        for (Row r : rows) {
            sb.append(String.format(Locale.US, "%d,%.2f,%s,%s,%s,%d,%d,%d\n",
                    r.tMs, r.speedKmh, esc(r.source),
                    r.lat == null ? "" : String.format(Locale.US, "%.6f", r.lat),
                    r.lng == null ? "" : String.format(Locale.US, "%.6f", r.lng),
                    r.batteryPct, r.pulseRaw, r.moving ? 1 : 0));
        }
        return sb.toString();
    }

    private static String esc(String s) {
        if (s == null) return "";
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }
}
