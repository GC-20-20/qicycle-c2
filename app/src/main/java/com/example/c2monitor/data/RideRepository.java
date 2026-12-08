package com.example.c2monitor.data;

import com.example.c2monitor.backup.RideFingerprint;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.util.ArrayList;
import java.util.List;

/** 骑行记录与采样点的本地 CRUD。 */
public class RideRepository implements java.io.Closeable {
    /** App 内所有 Repository 写入共用；备份在此锁内复制一致性主库文件。 */
    public static final Object WRITE_LOCK = new Object();
    private final DbHelper helper;

    public RideRepository(Context context) {
        helper = new DbHelper(context);
    }

    @Override public void close() {
        synchronized (WRITE_LOCK) { helper.close(); }
    }

    /** 统一原因归一化：只认 AUTO/MANUAL/UNKNOWN，其他值归 UNKNOWN，不猜手动。 */
    public static String normalizeReason(String value) {
        if ("AUTO".equals(value)) return "AUTO";
        if ("MANUAL".equals(value)) return "MANUAL";
        return "UNKNOWN";
    }

    public long startRide(long startMs, String origin) {
        synchronized (RideRepository.WRITE_LOCK) {
            SQLiteDatabase db = helper.getWritableDatabase();
            ContentValues v = new ContentValues();
            v.put("uuid", java.util.UUID.randomUUID().toString());
            v.put("origin", normalizeReason(origin));
            v.put("pause_reason", "NONE");
            v.put("start_ms", startMs);
            v.put("end_ms", 0);
            v.put("elapsed_ms", 0);
            v.put("moving_ms", 0);
            v.put("distance_m", 0);
            v.put("distance_source", "NONE");
            v.put("avg_speed_kmh", 0);
            v.put("avg_moving_kmh", 0);
            v.put("max_speed_kmh", 0);
            long id = db.insert("rides", null, v);
            setActiveRide(id);
            return id;
        }
    }

    /** 行程和起步样本在同一事务内创建，进程中断也不会只回填开始时间。 */
    public long startRideWithSamples(long startMs, String origin,
                                    List<com.example.c2monitor.domain.RideStartBuffer.Sample> samples) {
        synchronized (WRITE_LOCK) {
            SQLiteDatabase db = helper.getWritableDatabase();
            db.beginTransaction();
            try {
                long id = startRide(startMs, origin);
                for (com.example.c2monitor.domain.RideStartBuffer.Sample row : samples) {
                    addSample(id, row.timeMs, row.speedKmh, "BLE", row.lat, row.lng,
                            row.accuracyM, row.gpsSpeedMps, row.battery, row.pulse, row.moving());
                }
                db.setTransactionSuccessful();
                return id;
            } finally { db.endTransaction(); }
        }
    }

    public void finishRide(long id, long endMs, long elapsedMs, long movingMs,
                           double distanceM, String source, double avg, double avgMoving, double max,
                           String endReason) {
        synchronized (RideRepository.WRITE_LOCK) {
            SQLiteDatabase db = helper.getWritableDatabase();
            db.beginTransaction();
            try {
                ContentValues v = new ContentValues();
                v.put("end_reason", normalizeReason(endReason));
                v.put("end_ms", endMs);
                v.put("elapsed_ms", elapsedMs);
                v.put("moving_ms", movingMs);
                v.put("distance_m", distanceM);
                v.put("distance_source", source);
                v.put("avg_speed_kmh", avg);
                v.put("avg_moving_kmh", avgMoving);
                v.put("max_speed_kmh", max);
                db.update("rides", v, "id=?", new String[]{String.valueOf(id)});
                updateContentHash(db, id);
                clearActiveRide();
                db.setTransactionSuccessful();
            } finally { db.endTransaction(); }
        }
    }

    public void addSample(long rideId, long tMs, double speedKmh, String speedSource,
                          Double lat, Double lng, Float accuracyM, Float gpsSpeedMps,
                          Integer batteryPct, Integer pulseRaw, boolean moving) {
        synchronized (RideRepository.WRITE_LOCK) {
            SQLiteDatabase db = helper.getWritableDatabase();
            ContentValues v = new ContentValues();
            v.put("ride_id", rideId);
            v.put("t_ms", tMs);
            v.put("speed_kmh", speedKmh);
            v.put("speed_source", speedSource);
            if (lat != null) v.put("lat", lat);
            if (lng != null) v.put("lng", lng);
            if (accuracyM != null) v.put("gps_accuracy_m", accuracyM);
            if (gpsSpeedMps != null) v.put("gps_speed_mps", gpsSpeedMps);
            if (batteryPct != null) v.put("battery_pct", batteryPct);
            if (pulseRaw != null) v.put("pulse_raw", pulseRaw);
            v.put("is_moving", moving ? 1 : 0);
            // 样本与哈希失效一起提交，进程中断也不会留下匹配旧内容的缓存。
            db.beginTransaction();
            try {
                db.insertOrThrow("ride_samples", null, v);
                v.clear();
                v.putNull("content_hash");
                db.update("rides", v, "id=?", new String[]{String.valueOf(rideId)});
                db.setTransactionSuccessful();
            } finally { db.endTransaction(); }
        }
    }

    public void setActiveRide(long id) {
        synchronized (RideRepository.WRITE_LOCK) {
            setState("active_ride_id", String.valueOf(id));
        }
    }

    public long getActiveRideId() {
        String s = getState("active_ride_id");
        if (s == null) return -1;
        try { return Long.parseLong(s); } catch (NumberFormatException e) { return -1; }
    }

    public void clearActiveRide() {
        synchronized (RideRepository.WRITE_LOCK) { setState("active_ride_id", ""); }
    }

    public void setAutoRecordEnabled(boolean enabled) {
        synchronized (RideRepository.WRITE_LOCK) {
            setState("auto_record_enabled", enabled ? "1" : "0");
        }
    }

    public boolean isAutoRecordEnabled() {
        return "1".equals(getState("auto_record_enabled"));
    }

    public void setPauseReason(long rideId, String reason) {
        synchronized (RideRepository.WRITE_LOCK) {
            SQLiteDatabase db = helper.getWritableDatabase();
            ContentValues v = new ContentValues();
            v.put("pause_reason", reason == null ? "NONE" : reason);
            v.putNull("content_hash");
            db.update("rides", v, "id=?", new String[]{String.valueOf(rideId)});
        }
    }

    /** 供一致性快照与事务合并使用。 */
    public SQLiteDatabase snapshotSource() { return helper.getReadableDatabase(); }

    public boolean hasUnfinishedRide() {
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor c = db.rawQuery("SELECT COUNT(*) FROM rides WHERE end_ms IS NULL OR end_ms<=0", null);
        try { return c.moveToFirst() && c.getInt(0) > 0; } finally { c.close(); }
    }

    /** 计算摘要与全部采样的稳定内容哈希；不把数据库数字 ID 当骑行身份。 */
    public void updateContentHash(long rideId) {
        synchronized (RideRepository.WRITE_LOCK) { updateContentHash(helper.getReadableDatabase(), rideId); }
    }

    private void updateContentHash(SQLiteDatabase db, long rideId) {
        Cursor c = db.query("rides", new String[]{"start_ms", "end_ms", "elapsed_ms", "moving_ms",
                        "distance_m", "distance_source", "avg_speed_kmh", "avg_moving_kmh",
                        "max_speed_kmh", "origin", "end_reason", "pause_reason", "notes"},
                "id=?", new String[]{String.valueOf(rideId)}, null, null, null);
        try {
            if (!c.moveToFirst()) return;
            RideFingerprint.Record record = new RideFingerprint.Record(c.getLong(0), c.getLong(1),
                    c.getLong(2), c.getLong(3), c.getDouble(4), c.getString(5), c.getDouble(6),
                    c.getDouble(7), c.getDouble(8), c.getString(9), c.getString(10),
                    c.getString(11), c.isNull(12) ? null : c.getString(12));
            ContentValues values = new ContentValues();
            values.put("content_hash", RideFingerprint.hashStreaming(db, rideId, record));
            helper.getWritableDatabase().update("rides", values, "id=?", new String[]{String.valueOf(rideId)});
        } finally { c.close(); }
    }

    /** v5 启动时只补 UUID；内容哈希延后到后台导出前计算。 */
    public void ensureRideIdentity() {
        synchronized (RideRepository.WRITE_LOCK) {
            SQLiteDatabase db = helper.getWritableDatabase();
            db.beginTransaction();
            try {
                List<Long> ids = new ArrayList<>();
                Cursor c = db.rawQuery("SELECT id FROM rides WHERE uuid IS NULL OR uuid=''", null);
                try { while (c.moveToNext()) ids.add(c.getLong(0)); } finally { c.close(); }
                ContentValues values = new ContentValues();
                for (Long id : ids) {
                    values.clear(); values.put("uuid", java.util.UUID.randomUUID().toString());
                    db.update("rides", values, "id=?", new String[]{String.valueOf(id)});
                }
                db.setTransactionSuccessful();
            } finally { db.endTransaction(); }
        }
    }

    /** 后台补齐内容哈希；未完成骑行重算，以修复旧版本遗留的过期缓存。 */
    public void ensureContentHashes() {
        synchronized (RideRepository.WRITE_LOCK) {
            SQLiteDatabase db = helper.getWritableDatabase();
            List<Long> ids = new ArrayList<>();
            Cursor c = db.rawQuery("SELECT id FROM rides WHERE content_hash IS NULL OR content_hash='' OR end_ms<=0", null);
            try { while (c.moveToNext()) ids.add(c.getLong(0)); } finally { c.close(); }
            for (Long id : ids) updateContentHash(db, id);
        }
    }

    private void setState(String key, String value) {
        SQLiteDatabase db = helper.getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("key", key);
        v.put("value", value);
        db.insertWithOnConflict("app_state", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    private String getState(String key) {
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor c = db.query("app_state", new String[]{"value"}, "key=?",
                new String[]{key}, null, null, null);
        try {
            return c.moveToFirst() ? c.getString(0) : null;
        } finally {
            c.close();
        }
    }

    public List<RideSummary> listRides() {
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor c = db.query("rides",
                new String[]{"id", "start_ms", "elapsed_ms", "moving_ms", "distance_m", "avg_moving_kmh",
                        "origin", "end_reason"},
                "end_ms > 0", null, null, null, "start_ms DESC");
        List<RideSummary> out = new ArrayList<>();
        try {
            while (c.moveToNext()) {
                out.add(new RideSummary(c.getLong(0), c.getLong(1), c.getLong(2),
                        c.getLong(3), c.getDouble(4), c.getDouble(5), c.getString(6), c.getString(7)));
            }
        } finally {
            c.close();
        }
        return out;
    }

    public RideDetail getRide(long id) {
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor c = db.query("rides",
                new String[]{"id", "start_ms", "end_ms", "elapsed_ms", "moving_ms", "distance_m",
                        "distance_source", "avg_speed_kmh", "avg_moving_kmh", "max_speed_kmh",
                        "origin", "end_reason"},
                "id=?", new String[]{String.valueOf(id)}, null, null, null);
        try {
            if (!c.moveToFirst()) return null;
            return new RideDetail(c.getLong(0), c.getLong(1), c.getLong(2), c.getLong(3), c.getLong(4),
                    c.getDouble(5), c.getString(6), c.getDouble(7), c.getDouble(8), c.getDouble(9),
                    c.getString(10), c.getString(11));
        } finally { c.close(); }
    }

    public List<TrackPoint> getTrack(long id) {
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor c = db.query("ride_samples", new String[]{"lat", "lng"},
                "ride_id=? AND lat IS NOT NULL AND lng IS NOT NULL",
                new String[]{String.valueOf(id)}, null, null, "t_ms ASC");
        List<TrackPoint> out = new ArrayList<>();
        try {
            while (c.moveToNext()) out.add(new TrackPoint(c.getDouble(0), c.getDouble(1)));
        } finally { c.close(); }
        return out;
    }

    public List<GpxTrackPoint> getTrackWithTime(long id) {
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor c = db.query("ride_samples", new String[]{"lat", "lng", "t_ms"},
                "ride_id=? AND lat IS NOT NULL AND lng IS NOT NULL",
                new String[]{String.valueOf(id)}, null, null, "t_ms ASC");
        List<GpxTrackPoint> out = new ArrayList<>();
        try { while (c.moveToNext()) out.add(new GpxTrackPoint(c.getDouble(0), c.getDouble(1), c.getLong(2))); }
        finally { c.close(); }
        return out;
    }

    public static final class GpxTrackPoint {
        public final double lat, lng;
        public final long tMs;
        GpxTrackPoint(double lat, double lng, long tMs) { this.lat = lat; this.lng = lng; this.tMs = tMs; }
    }

    public List<Double> getSpeeds(long id) {
        List<ChartPoint> pts = getChartPoints(id);
        List<Double> out = new ArrayList<>();
        for (ChartPoint p : pts) out.add(p.speedKmh);
        return out;
    }

    /** 速度 + 电量 + 坐标 + 时间的逐样本序列，供双折线图和轨迹回放共用。 */
    public List<ChartPoint> getChartPoints(long id) {
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor c = db.query("ride_samples",
                new String[]{"t_ms", "speed_kmh", "battery_pct", "lat", "lng"},
                "ride_id=?", new String[]{String.valueOf(id)}, null, null, "t_ms ASC");
        List<ChartPoint> out = new ArrayList<>();
        try {
            while (c.moveToNext()) {
                Double lat = c.isNull(3) ? null : c.getDouble(3);
                Double lng = c.isNull(4) ? null : c.getDouble(4);
                out.add(new ChartPoint(c.getLong(0), c.getDouble(1),
                        c.isNull(2) ? -1 : c.getInt(2), lat, lng));
            }
        } finally { c.close(); }
        return out;
    }

    public static final class ChartPoint {
        public final long tMs;
        public final double speedKmh;
        public final int batteryPct;
        public final Double lat, lng;
        ChartPoint(long tMs, double speedKmh, int batteryPct, Double lat, Double lng) {
            this.tMs = tMs; this.speedKmh = speedKmh; this.batteryPct = batteryPct;
            this.lat = lat; this.lng = lng;
        }
    }

    /** 调试接口：写入一段虚拟骑行并直接返回其 ID，不影响 app_state/active ride。 */
    public long insertDebugRide(long startMs, long endMs, long elapsedMs, long movingMs,
                                double distanceM, String source, double avg, double avgMoving, double max,
                                String origin, String endReason) {
        synchronized (RideRepository.WRITE_LOCK) {
            SQLiteDatabase db = helper.getWritableDatabase();
            ContentValues v = new ContentValues();
            v.put("uuid", java.util.UUID.randomUUID().toString());
            v.put("origin", normalizeReason(origin));
            v.put("end_reason", normalizeReason(endReason));
            v.put("pause_reason", "NONE");
            v.put("start_ms", startMs);
            v.put("end_ms", endMs);
            v.put("elapsed_ms", elapsedMs);
            v.put("moving_ms", movingMs);
            v.put("distance_m", distanceM);
            v.put("distance_source", source);
            v.put("avg_speed_kmh", avg);
            v.put("avg_moving_kmh", avgMoving);
            v.put("max_speed_kmh", max);
            long id = db.insert("rides", null, v);
            if (id > 0) updateContentHash(id);
            return id;
        }
    }

    /** 调试接口：把临时 ride_id=-1 的样本挂到生成的示例骑行上。 */
    public void attachSamplesToRide(long fromId, long toId) {
        synchronized (RideRepository.WRITE_LOCK) {
            SQLiteDatabase db = helper.getWritableDatabase();
            ContentValues v = new ContentValues();
            v.put("ride_id", toId);
            db.update("ride_samples", v, "ride_id=?", new String[]{String.valueOf(fromId)});
            updateContentHash(db, toId);
        }
    }

    public String getRideOrigin(long id) {
        return getRideColumn(id, "origin");
    }

    public String getPauseReason(long id) {
        return getRideColumn(id, "pause_reason");
    }

    private String getRideColumn(long id, String column) {
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor c = db.query("rides", new String[]{column}, "id=?",
                new String[]{String.valueOf(id)}, null, null, null);
        try { return c.moveToFirst() ? c.getString(0) : null; } finally { c.close(); }
    }

    public long getRideStartMs(long id) {
        RideDetail d = getRide(id);
        return d == null ? 0 : d.startMs;
    }

    /** 采样来源位：B=BLE，G=GPS。用于进程恢复后推导 distance_source。 */
    public String getSourceBits(long id) {
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor c = db.rawQuery("SELECT DISTINCT speed_source FROM ride_samples WHERE ride_id=?",
                new String[]{String.valueOf(id)});
        StringBuilder bits = new StringBuilder();
        try {
            while (c.moveToNext()) {
                String s = c.getString(0);
                if ("BLE".equals(s) && bits.indexOf("B") < 0) bits.append("B");
                if ("GPS".equals(s) && bits.indexOf("G") < 0) bits.append("G");
            }
        } finally { c.close(); }
        return bits.toString();
    }

    /** 最后样本时间；无样本返回 0。用于进程被杀后的自动结束判定。 */
    public long getLastSampleMs(long id) {
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor c = db.rawQuery("SELECT t_ms FROM ride_samples WHERE ride_id=? ORDER BY t_ms DESC LIMIT 1",
                new String[]{String.valueOf(id)});
        try { return c.moveToFirst() ? c.getLong(0) : 0; } finally { c.close(); }
    }

    /**
     * 从 ride_samples 重算：distanceKm, movingMs, maxSpeed, speedSum, movingSampleCount。
     * 仅用于进程被杀后的骑行恢复。经过时长（elapsed）不在此重算——它必须以 rides.start_ms
     * 为唯一基准，样本时间跨度不能覆盖它，否则会丢掉恢复前的空档与暂停时间。
     */
    public double[] recomputeAggregates(long id) {
        return recomputeAggregates(helper.getReadableDatabase(), id);
    }

    /** 备份中的未完成骑行沿用进程恢复的采样重算口径。 */
    public static double[] recomputeAggregates(SQLiteDatabase db, long id) {
        Cursor c = db.query("ride_samples", new String[]{"t_ms", "speed_kmh", "is_moving"},
                "ride_id=?", new String[]{String.valueOf(id)}, null, null, "t_ms ASC");
        double distanceKm = 0, maxSpeed = 0, sum = 0;
        long movingMs = 0, lastT = 0;
        int movingCount = 0;
        try {
            while (c.moveToNext()) {
                long t = c.getLong(0);
                double v = c.getDouble(1);
                boolean moving = c.getInt(2) == 1;
                if (lastT > 0) {
                    long dt = t - lastT;
                    if (dt > 0 && dt <= 5000) {
                        if (moving) movingMs += dt;
                        distanceKm += com.example.c2monitor.domain.RideMath.distanceDeltaKm(v, dt);
                    }
                }
                lastT = t;
                maxSpeed = Math.max(maxSpeed, v);
                if (moving) { sum += v; movingCount++; }
            }
        } finally { c.close(); }
        return new double[]{distanceKm, movingMs, maxSpeed, sum, movingCount};
    }

    public List<CsvSample> getCsvSamples(long id) {
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor c = db.query("ride_samples",
                new String[]{"t_ms", "speed_kmh", "speed_source", "lat", "lng", "battery_pct", "pulse_raw", "is_moving"},
                "ride_id=?", new String[]{String.valueOf(id)}, null, null, "t_ms ASC");
        List<CsvSample> out = new ArrayList<>();
        try {
            while (c.moveToNext()) {
                Double lat = c.isNull(3) ? null : c.getDouble(3);
                Double lng = c.isNull(4) ? null : c.getDouble(4);
                int bat = c.isNull(5) ? 0 : c.getInt(5);
                int pul = c.isNull(6) ? 0 : c.getInt(6);
                out.add(new CsvSample(c.getLong(0), c.getDouble(1), c.getString(2),
                        lat, lng, bat, pul, c.getInt(7) == 1));
            }
        } finally { c.close(); }
        return out;
    }

    public static final class CsvSample {
        public final long tMs;
        public final double speedKmh;
        public final String source;
        public final Double lat, lng;
        public final int batteryPct, pulseRaw;
        public final boolean moving;
        CsvSample(long tMs, double speedKmh, String source, Double lat, Double lng,
                  int batteryPct, int pulseRaw, boolean moving) {
            this.tMs = tMs; this.speedKmh = speedKmh; this.source = source;
            this.lat = lat; this.lng = lng; this.batteryPct = batteryPct;
            this.pulseRaw = pulseRaw; this.moving = moving;
        }
    }

    public void deleteRide(long id) {
        synchronized (RideRepository.WRITE_LOCK) {
            SQLiteDatabase db = helper.getWritableDatabase();
            db.beginTransaction();
            try {
                db.delete("ride_samples", "ride_id=?", new String[]{String.valueOf(id)});
                db.delete("rides", "id=?", new String[]{String.valueOf(id)});
                db.setTransactionSuccessful();
            } finally { db.endTransaction(); }
        }
    }

    public double totalDistanceM() {
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor c = db.rawQuery("SELECT COALESCE(SUM(distance_m),0) FROM rides WHERE end_ms>0", null);
        try { return c.moveToFirst() ? c.getDouble(0) : 0; } finally { c.close(); }
    }

    public double maxDistanceM() {
        SQLiteDatabase db = helper.getReadableDatabase();
        Cursor c = db.rawQuery("SELECT COALESCE(MAX(distance_m),0) FROM rides WHERE end_ms>0", null);
        try { return c.moveToFirst() ? c.getDouble(0) : 0; } finally { c.close(); }
    }

    public static final class RideDetail {
        public final long id, startMs, endMs, elapsedMs, movingMs;
        public final double distanceM, avgSpeedKmh, avgMovingKmh, maxSpeedKmh;
        public final String source, origin, endReason;
        RideDetail(long id, long startMs, long endMs, long elapsedMs, long movingMs,
                   double distanceM, String source, double avgSpeedKmh, double avgMovingKmh, double maxSpeedKmh,
                   String origin, String endReason) {
            this.id = id; this.startMs = startMs; this.endMs = endMs; this.elapsedMs = elapsedMs;
            this.movingMs = movingMs; this.distanceM = distanceM; this.source = source;
            this.avgSpeedKmh = avgSpeedKmh; this.avgMovingKmh = avgMovingKmh; this.maxSpeedKmh = maxSpeedKmh;
            this.origin = origin; this.endReason = endReason;
        }
    }

    public static final class TrackPoint {
        public final double lat, lng;
        TrackPoint(double lat, double lng) { this.lat = lat; this.lng = lng; }
    }

    public static final class RideSummary {
        public final long id, startMs, elapsedMs, movingMs;
        public final double distanceM, avgMovingKmh;
        public final String origin, endReason;
        RideSummary(long id, long startMs, long elapsedMs, long movingMs,
                    double distanceM, double avgMovingKmh, String origin, String endReason) {
            this.id = id; this.startMs = startMs; this.elapsedMs = elapsedMs;
            this.movingMs = movingMs; this.distanceM = distanceM; this.avgMovingKmh = avgMovingKmh;
            this.origin = origin; this.endReason = endReason;
        }
    }
}
