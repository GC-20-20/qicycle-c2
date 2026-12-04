package com.example.c2monitor.domain;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.TreeMap;

/** 统计时间线：按实际开始时间倒序，使用本地日期分组，保留数值和标签的对应关系。 */
public final class StatsTimeline {
    private StatsTimeline() {}

    public static final class Entry {
        public final long startMs;
        public final double distanceM;
        public Entry(long startMs, double distanceM) { this.startMs = startMs; this.distanceM = distanceM; }
    }

    public static final class Row {
        public final String date, time;
        public final double distanceKm;
        public final int rideCount;
        private Row(String date, String time, double distanceKm, int rideCount) {
            this.date = date; this.time = time; this.distanceKm = distanceKm; this.rideCount = rideCount;
        }
    }

    public static List<Row> build(List<Entry> entries, TimeZone zone) {
        SimpleDateFormat date = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        SimpleDateFormat time = new SimpleDateFormat("HH:mm", Locale.US);
        SimpleDateFormat month = new SimpleDateFormat("yyyy-MM", Locale.US);
        date.setTimeZone(zone); time.setTimeZone(zone); month.setTimeZone(zone);
        List<Row> rows = new ArrayList<>();
        if (ChartLayout.aggregateByMonth(entries.size())) {
            Map<String, Row> months = new TreeMap<>(Collections.reverseOrder());
            for (Entry entry : entries) {
                String key = month.format(new Date(entry.startMs));
                Row previous = months.get(key);
                months.put(key, new Row(key, "", entry.distanceM / 1000
                        + (previous == null ? 0 : previous.distanceKm),
                        1 + (previous == null ? 0 : previous.rideCount)));
            }
            rows.addAll(months.values());
        } else {
            List<Entry> sorted = new ArrayList<>(entries);
            Collections.sort(sorted, new Comparator<Entry>() {
                @Override public int compare(Entry a, Entry b) { return Long.compare(b.startMs, a.startMs); }
            });
            for (Entry entry : sorted) {
                Date started = new Date(entry.startMs);
                rows.add(new Row(date.format(started), time.format(started), entry.distanceM / 1000, 1));
            }
        }
        return rows;
    }
}
