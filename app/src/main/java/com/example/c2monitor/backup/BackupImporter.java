package com.example.c2monitor.backup;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.io.File;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** 只追加的合并引擎；调用方持有 WRITE_LOCK 和事务，本类不提交。 */
public final class BackupImporter {
    private BackupImporter() {}

    /** 校验后仅规范化 App 私有暂存库，不改原 ZIP 或本机现有记录。 */
    public static BackupModels.BackupSummary inspect(File directory) throws IOException {
        if (directory == null) throw new IOException("missing inspected backup");
        File dbFile = new File(directory, BackupConstants.DATABASE);
        if (!dbFile.isFile()) throw new IOException("missing backup database");
        SQLiteDatabase db = SQLiteDatabase.openDatabase(dbFile.getPath(), null, SQLiteDatabase.OPEN_READWRITE);
        try {
            quickCheck(db);
            BackupModels.BackupSummary summary = new BackupModels.BackupSummary();
            summary.directory = directory;
            Cursor rides = db.rawQuery("SELECT id,uuid,content_hash,start_ms,end_ms,elapsed_ms,moving_ms,"
                    + "distance_m,distance_source,avg_speed_kmh,avg_moving_kmh,max_speed_kmh,origin,"
                    + "end_reason,pause_reason,notes FROM rides ORDER BY id", null);
            Map<String, String> identities = new LinkedHashMap<>();
            Map<Long, String> rideUuids = new LinkedHashMap<>();
            try {
                while (rides.moveToNext()) {
                    long id = rides.getLong(0);
                    String uuid = rides.getString(1), hash = rides.getString(2);
                    validateUuid(uuid); validateHash(hash);
                    if (identities.put(uuid, hash) != null) throw new IOException("duplicate UUID in backup");
                    rideUuids.put(id, uuid);
                    validateRide(rides, 3);
                    RideFingerprint.Record record = new RideFingerprint.Record(rides.getLong(3),
                            rides.getLong(4), rides.getLong(5), rides.getLong(6), rides.getDouble(7),
                            rides.getString(8), rides.getDouble(9), rides.getDouble(10), rides.getDouble(11),
                            rides.getString(12), rides.getString(13), rides.getString(14),
                            rides.isNull(15) ? null : rides.getString(15));
                    if (!hash.equals(RideFingerprint.hash(record, readSamples(db, id))))
                        throw new IOException("ride content hash mismatch");
                    summary.rideCount++;
                }
            } finally { rides.close(); }
            Cursor samples = db.rawQuery("SELECT ride_id,t_ms,speed_kmh,speed_source,lat,lng,"
                    + "gps_accuracy_m,gps_speed_mps,battery_pct,pulse_raw,is_moving FROM ride_samples ORDER BY ride_id,id", null);
            try {
                while (samples.moveToNext()) {
                    if (!identities.containsKey(rideUuids.get(samples.getLong(0))))
                        throw new IOException("sample without parent ride");
                    if (samples.getLong(1) < 0 || samples.getDouble(2) < 0 || samples.getDouble(2) > 200)
                        throw new IOException("invalid sample value");
                    if (!samples.isNull(4) && (samples.getDouble(4) < -90 || samples.getDouble(4) > 90))
                        throw new IOException("invalid latitude");
                    if (!samples.isNull(5) && (samples.getDouble(5) < -180 || samples.getDouble(5) > 180))
                        throw new IOException("invalid longitude");
                    if (samples.getInt(10) != 0 && samples.getInt(10) != 1) throw new IOException("invalid moving flag");
                    summary.sampleCount++;
                }
            } finally { samples.close(); }
            // 原始哈希全部通过之后再转换；摘要预览和最终合并读取同一份规范化内容。
            normalizeUnfinishedRides(db);
            summary.databaseVersion = db.getVersion();
            return summary;
        } finally { db.close(); }
    }

    public static BackupModels.BackupSummary summarize(BackupModels.BackupSummary summary,
            SQLiteDatabase target) throws IOException {
        SQLiteDatabase source = SQLiteDatabase.openDatabase(
                new File(summary.directory, BackupConstants.DATABASE).getPath(), null, SQLiteDatabase.OPEN_READONLY);
        try {
            Map<String, String> existing = new LinkedHashMap<>();
            Cursor current = target.rawQuery("SELECT uuid,content_hash FROM rides", null);
            try { while (current.moveToNext()) existing.put(current.getString(0), current.getString(1)); }
            finally { current.close(); }
            Cursor rides = source.rawQuery("SELECT uuid,content_hash FROM rides ORDER BY id", null);
            try {
                while (rides.moveToNext()) {
                    String uuid = rides.getString(0), hash = rides.getString(1);
                    BackupMergePlan.Item item = BackupMergePlan.classifyItem(uuid, hash, existing);
                    if (item.duplicate) summary.duplicateCount++;
                    else if (item.conflict) summary.conflictCount++;
                    else summary.newCount++;
                }
            } finally { rides.close(); }
            return summary;
        } finally { source.close(); }
    }

    public static BackupModels.ImportResult merge(SQLiteDatabase target, BackupModels.BackupSummary summary,
            BackupModels.ImportDecisions decisions) throws IOException {
        if (summary == null || summary.directory == null) throw new IOException("backup not inspected");
        if (target.isOpen() && !target.inTransaction()) throw new IOException("merge requires caller transaction");
        SQLiteDatabase source = SQLiteDatabase.openDatabase(
                new File(summary.directory, BackupConstants.DATABASE).getPath(), null, SQLiteDatabase.OPEN_READONLY);
        try {
            quickCheck(source);
            Map<String, String> existing = new LinkedHashMap<>();
            Cursor current = target.rawQuery("SELECT uuid,content_hash FROM rides", null);
            try { while (current.moveToNext()) existing.put(current.getString(0), current.getString(1)); }
            finally { current.close(); }

            BackupModels.ImportResult result = new BackupModels.ImportResult();
            Cursor rides = source.rawQuery("SELECT id,uuid,content_hash,start_ms,end_ms,elapsed_ms,moving_ms,"
                    + "distance_m,distance_source,avg_speed_kmh,avg_moving_kmh,max_speed_kmh,origin,"
                    + "end_reason,pause_reason,notes FROM rides ORDER BY id", null);
            try {
                while (rides.moveToNext()) {
                    String uuid = rides.getString(1), hash = rides.getString(2);
                    validateUuid(uuid); validateHash(hash); validateRide(rides, 3);
                    BackupMergePlan.Item item = BackupMergePlan.classifyItem(uuid, hash, existing);
                    boolean duplicate = item.duplicate, conflict = item.conflict;
                    if (duplicate && decisions.duplicates == BackupModels.CopyMode.SKIP) {
                        result.skippedDuplicates++; continue;
                    }
                    if (conflict && decisions.conflicts == BackupModels.CopyMode.SKIP) {
                        result.skippedConflicts++; continue;
                    }
                    String newUuid = duplicate || conflict ? UUID.randomUUID().toString() : uuid;
                    ContentValues values = new ContentValues();
                    values.put("uuid", newUuid);
                    values.put("start_ms", rides.getLong(3)); values.put("end_ms", rides.getLong(4));
                    values.put("elapsed_ms", rides.getLong(5)); values.put("moving_ms", rides.getLong(6));
                    values.put("distance_m", rides.getDouble(7)); values.put("distance_source", rides.getString(8));
                    values.put("avg_speed_kmh", rides.getDouble(9)); values.put("avg_moving_kmh", rides.getDouble(10));
                    values.put("max_speed_kmh", rides.getDouble(11)); values.put("origin", rides.getString(12));
                    values.put("end_reason", rides.getString(13)); values.put("pause_reason", rides.getString(14));
                    values.put("content_hash", hash);
                    if (!rides.isNull(15)) values.put("notes", rides.getString(15));
                    long newId = target.insertOrThrow("rides", null, values);
                    if (newId <= 0) throw new IOException("failed to insert ride");
                    existing.put(newUuid, hash);
                    int samples = copySamples(source, target, rides.getLong(0), newId)[0];
                    result.addedRides++; result.addedSamples += samples;
                    if (duplicate || conflict) result.copiedRides++;
                }
            } finally { rides.close(); }
            return result;
        } finally { source.close(); }
    }

    private static void normalizeUnfinishedRides(SQLiteDatabase db) {
        db.beginTransaction();
        try {
            java.util.List<Long> ids = new java.util.ArrayList<>();
            Cursor pending = db.rawQuery("SELECT id FROM rides WHERE end_ms=0 ORDER BY id", null);
            try { while (pending.moveToNext()) ids.add(pending.getLong(0)); }
            finally { pending.close(); }
            // 先固定 ID，避免更新筛选字段后 CursorWindow 翻页跳过后续骑行。
            for (long id : ids) {
                Cursor rides = db.rawQuery("SELECT start_ms,origin,pause_reason,notes FROM rides WHERE id=?",
                        new String[]{String.valueOf(id)});
                try {
                    if (!rides.moveToFirst()) continue;
                    long start = rides.getLong(0), end = Math.max(1, start);
                    String bits = "";
                    Cursor timing = db.rawQuery("SELECT MAX(t_ms),"
                            + "MAX(CASE WHEN speed_source='BLE' THEN 1 ELSE 0 END),"
                            + "MAX(CASE WHEN speed_source='GPS' THEN 1 ELSE 0 END)"
                            + " FROM ride_samples WHERE ride_id=?", new String[]{String.valueOf(id)});
                    try {
                        if (timing.moveToFirst()) {
                            end = Math.max(end, timing.getLong(0));
                            if (timing.getInt(1) == 1) bits += "B";
                            if (timing.getInt(2) == 1) bits += "G";
                        }
                    } finally { timing.close(); }
                    double[] totals = com.example.c2monitor.data.RideRepository.recomputeAggregates(db, id);
                    long elapsed = end - start, moving = (long) totals[1];
                    String source = com.example.c2monitor.domain.AutoRideLogic.sourceLabel(bits);
                    double avg = com.example.c2monitor.domain.RideMath.avgElapsedKmh(totals[0], elapsed);
                    double avgMoving = com.example.c2monitor.domain.RideMath.avgMovingKmh(totals[0], moving);
                    RideFingerprint.Record record = new RideFingerprint.Record(start, end, elapsed, moving,
                            totals[0] * 1000, source, avg, avgMoving, totals[2], rides.getString(1),
                            "UNKNOWN", rides.getString(2), rides.isNull(3) ? null : rides.getString(3));
                    ContentValues values = new ContentValues();
                    values.put("end_ms", end); values.put("elapsed_ms", elapsed); values.put("moving_ms", moving);
                    values.put("distance_m", record.distanceM); values.put("distance_source", source);
                    values.put("avg_speed_kmh", avg); values.put("avg_moving_kmh", avgMoving);
                    values.put("max_speed_kmh", record.maxSpeedKmh); values.put("end_reason", "UNKNOWN");
                    values.put("content_hash", RideFingerprint.hashStreaming(db, id, record));
                    db.update("rides", values, "id=?", new String[]{String.valueOf(id)});
                } finally { rides.close(); }
            }
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }

    private static int[] copySamples(SQLiteDatabase source, SQLiteDatabase target, long oldRideId, long newRideId) {
        Cursor c = source.rawQuery("SELECT t_ms,speed_kmh,speed_source,lat,lng,gps_accuracy_m,gps_speed_mps,"
                + "battery_pct,pulse_raw,is_moving FROM ride_samples WHERE ride_id=? ORDER BY id", new String[]{String.valueOf(oldRideId)});
        int count = 0;
        try {
            while (c.moveToNext()) {
                ContentValues values = new ContentValues();
                values.put("ride_id", newRideId); values.put("t_ms", c.getLong(0));
                values.put("speed_kmh", c.getDouble(1)); values.put("speed_source", c.getString(2));
                for (int i = 3; i <= 8; i++) {
                    if (c.isNull(i)) continue;
                    if (i == 7 || i == 8) values.put(sampleColumn(i), c.getInt(i));
                    else if (i == 5 || i == 6) values.put(sampleColumn(i), c.getFloat(i));
                    else values.put(sampleColumn(i), c.getDouble(i));
                }
                values.put("is_moving", c.getInt(9));
                if (target.insertOrThrow("ride_samples", null, values) <= 0) throw new IllegalStateException("sample insert failed");
                count++;
            }
            return new int[]{count, count};
        } finally { c.close(); }
    }

    private static String sampleColumn(int index) {
        switch (index) { case 3: return "lat"; case 4: return "lng"; case 5: return "gps_accuracy_m";
            case 6: return "gps_speed_mps"; case 7: return "battery_pct"; case 8: return "pulse_raw";
            case 9: return "is_moving"; default: throw new IllegalArgumentException(); }
    }
    private static Number sampleValue(Cursor c, int index) {
        if (index == 7 || index == 8 || index == 9) return c.getInt(index);
        return index == 5 || index == 6 ? c.getFloat(index) : c.getDouble(index);
    }

    private static java.util.List<RideFingerprint.Sample> readSamples(SQLiteDatabase db, long rideId) {
        java.util.List<RideFingerprint.Sample> samples = new java.util.ArrayList<>();
        Cursor c = db.rawQuery("SELECT id,t_ms,speed_kmh,speed_source,lat,lng,gps_accuracy_m,gps_speed_mps,"
                + "battery_pct,pulse_raw,is_moving FROM ride_samples WHERE ride_id=? ORDER BY t_ms,id",
                new String[]{String.valueOf(rideId)});
        try {
            while (c.moveToNext()) samples.add(new RideFingerprint.Sample(c.getLong(0), c.getLong(1),
                    c.getDouble(2), c.getString(3), c.isNull(4) ? null : c.getDouble(4),
                    c.isNull(5) ? null : c.getDouble(5), c.isNull(6) ? null : c.getFloat(6),
                    c.isNull(7) ? null : c.getFloat(7), c.isNull(8) ? null : c.getInt(8),
                    c.isNull(9) ? null : c.getInt(9), c.getInt(10) == 1));
        } finally { c.close(); }
        return samples;
    }

    private static void validateUuid(String uuid) throws IOException {
        try { if (UUID.fromString(uuid).toString().equalsIgnoreCase(uuid)) return; }
        catch (Exception ignored) {}
        throw new IOException("invalid ride UUID");
    }
    private static void validateHash(String hash) throws IOException {
        if (hash == null || !hash.matches("[0-9a-f]{64}")) throw new IOException("invalid content hash");
    }
    private static void validateRide(Cursor c, int offset) throws IOException {
        if (c.getLong(offset) < 0 || c.getLong(offset + 1) < 0 || c.getLong(offset + 2) < 0
                || c.getLong(offset + 3) < 0 || c.getDouble(offset + 4) < 0
                || c.getDouble(offset + 5) < 0 || c.getDouble(offset + 5) > 200
                || c.getDouble(offset + 6) < 0 || c.getDouble(offset + 6) > 200
                || c.getDouble(offset + 7) < 0 || c.getDouble(offset + 7) > 200)
            throw new IOException("invalid ride value");
        if (c.getLong(offset + 1) > 0 && c.getLong(offset + 1) < c.getLong(offset))
            throw new IOException("ride ends before it starts");
    }
    private static void quickCheck(SQLiteDatabase db) throws IOException {
        Cursor c = db.rawQuery("PRAGMA quick_check", null);
        try { if (!c.moveToFirst() || !"ok".equalsIgnoreCase(c.getString(0))) throw new IOException("database integrity check failed"); }
        finally { c.close(); }
    }
}
