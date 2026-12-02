package com.example.c2monitor.backup;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** 骑行内容的稳定 SHA-256 指纹；不包含数据库 ID、UUID 或临时活动状态。 */
public final class RideFingerprint {
    private RideFingerprint() {}

    public static final class Record {
        public final long startMs, endMs, elapsedMs, movingMs;
        public final double distanceM, avgSpeedKmh, avgMovingKmh, maxSpeedKmh;
        public final String distanceSource, origin, endReason, pauseReason, notes;

        public Record(long startMs, long endMs, long elapsedMs, long movingMs,
                      double distanceM, String distanceSource, double avgSpeedKmh,
                      double avgMovingKmh, double maxSpeedKmh, String origin,
                      String endReason, String pauseReason, String notes) {
            this.startMs = startMs; this.endMs = endMs; this.elapsedMs = elapsedMs;
            this.movingMs = movingMs; this.distanceM = distanceM;
            this.distanceSource = distanceSource; this.avgSpeedKmh = avgSpeedKmh;
            this.avgMovingKmh = avgMovingKmh; this.maxSpeedKmh = maxSpeedKmh;
            this.origin = origin; this.endReason = endReason;
            this.pauseReason = pauseReason; this.notes = notes;
        }
    }

    public static final class Sample {
        public final long id, tMs;
        public final double speedKmh;
        public final String speedSource;
        public final Double lat, lng;
        public final Float accuracyM, gpsSpeedMps;
        public final Integer batteryPct, pulseRaw;
        public final boolean moving;

        public Sample(long id, long tMs, double speedKmh, String speedSource,
                      Double lat, Double lng, Float accuracyM, Float gpsSpeedMps,
                      Integer batteryPct, Integer pulseRaw, boolean moving) {
            this.id = id; this.tMs = tMs; this.speedKmh = speedKmh;
            this.speedSource = speedSource; this.lat = lat; this.lng = lng;
            this.accuracyM = accuracyM; this.gpsSpeedMps = gpsSpeedMps;
            this.batteryPct = batteryPct; this.pulseRaw = pulseRaw; this.moving = moving;
        }
    }

    public static String hash(Record record, List<Sample> samples) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            updateRecord(digest, record);
            List<Sample> ordered = new ArrayList<>(samples);
            Collections.sort(ordered, new Comparator<Sample>() {
                @Override public int compare(Sample a, Sample b) {
                    int byTime = Long.compare(a.tMs, b.tMs);
                    return byTime != 0 ? byTime : Long.compare(a.id, b.id);
                }
            });
            for (Sample s : ordered) updateSample(digest, s);
            return hex(digest);
        } catch (Exception e) { throw new IllegalStateException("SHA-256 unavailable", e); }
    }

    /** Repository 按 (t_ms,id) 顺序读取，避免把全部采样放入内存。 */
    public static String hashStreaming(Object database, long rideId, Record record) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            updateRecord(digest, record);
            android.database.Cursor c = ((android.database.sqlite.SQLiteDatabase) database).rawQuery(
                    "SELECT t_ms,speed_kmh,speed_source,lat,lng,gps_accuracy_m,gps_speed_mps,"
                            + "battery_pct,pulse_raw,is_moving FROM ride_samples WHERE ride_id=? ORDER BY t_ms ASC,id ASC",
                    new String[]{String.valueOf(rideId)});
            try {
                while (c.moveToNext()) {
                    update(digest, c.getLong(0)); updateDouble(digest, c.getDouble(1));
                    updateString(digest, c.getString(2));
                    updateNullable(digest, c.isNull(3) ? null : c.getDouble(3));
                    updateNullable(digest, c.isNull(4) ? null : c.getDouble(4));
                    updateNullable(digest, c.isNull(5) ? null : c.getFloat(5));
                    updateNullable(digest, c.isNull(6) ? null : c.getFloat(6));
                    updateNullable(digest, c.isNull(7) ? null : c.getInt(7));
                    updateNullable(digest, c.isNull(8) ? null : c.getInt(8));
                    digest.update((byte) (c.getInt(9) == 1 ? 1 : 0));
                }
            } finally { c.close(); }
            return hex(digest);
        } catch (Exception e) { throw new IllegalStateException("SHA-256 unavailable", e); }
    }

    private static void updateRecord(MessageDigest digest, Record record) {
            update(digest, record.startMs); update(digest, record.endMs);
            update(digest, record.elapsedMs); update(digest, record.movingMs);
            updateDouble(digest, record.distanceM); updateString(digest, record.distanceSource);
            updateDouble(digest, record.avgSpeedKmh); updateDouble(digest, record.avgMovingKmh);
            updateDouble(digest, record.maxSpeedKmh); updateString(digest, record.origin);
            updateString(digest, record.endReason); updateString(digest, record.pauseReason);
            updateString(digest, record.notes);
    }

    private static String hex(MessageDigest digest) {
            StringBuilder hex = new StringBuilder();
            for (byte b : digest.digest()) hex.append(String.format(java.util.Locale.US, "%02x", b & 0xff));
            return hex.toString();
    }

    private static void updateSample(MessageDigest digest, Sample s) {
        update(digest, s.tMs); updateDouble(digest, s.speedKmh);
        updateString(digest, s.speedSource);
        updateNullable(digest, s.lat); updateNullable(digest, s.lng);
        updateNullable(digest, s.accuracyM); updateNullable(digest, s.gpsSpeedMps);
        updateNullable(digest, s.batteryPct); updateNullable(digest, s.pulseRaw);
        digest.update((byte) (s.moving ? 1 : 0));
    }

    private static void update(MessageDigest digest, long value) {
        for (int i = 7; i >= 0; i--) digest.update((byte) (value >>> (i * 8)));
    }

    private static void updateDouble(MessageDigest digest, double value) {
        update(digest, Double.doubleToLongBits(value));
    }

    private static void updateNullable(MessageDigest digest, Number value) {
        if (value == null) digest.update((byte) 0);
        else {
            digest.update((byte) 1);
            if (value instanceof Double) update(digest, Double.doubleToLongBits((Double) value));
            else if (value instanceof Float) update(digest, Float.floatToIntBits((Float) value));
            else update(digest, value.longValue());
        }
    }

    private static void updateString(MessageDigest digest, String value) {
        if (value == null) { digest.update((byte) 0); return; }
        digest.update((byte) 1);
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        for (int i = 3; i >= 0; i--) digest.update((byte) (bytes.length >>> (i * 8)));
        digest.update(bytes);
    }
}
