package com.example.c2monitor.backup;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.example.c2monitor.data.RideRepository;
import com.example.c2monitor.ui.LocaleManager;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** 一致性数据库快照、metadata/settings 与 ZIP 封装。 */
public final class BackupArchive {
    private BackupArchive() {}

    public static final class StagedSnapshot {
        public final BackupModels.ExportResult result;
        public final File file;
        StagedSnapshot(BackupModels.ExportResult result, File file) { this.result = result; this.file = file; }
    }

    /** 先完整生成并自校验，调用方成功打开目标后再复制，避免失败截断旧备份。 */
    public static StagedSnapshot createSnapshotFile(Context context,
            BackupModels.ExportOptions options, String appVersion) throws IOException {
        File staged = new File(context.getCacheDir(), "c2-backup-staged.zip");
        try {
            BackupModels.ExportResult result = createStagedSnapshot(context, staged, options, appVersion);
            return new StagedSnapshot(result, staged);
        } catch (IOException | RuntimeException e) { staged.delete(); throw e; }
    }

    public static void copySnapshot(StagedSnapshot snapshot, OutputStream destination) throws IOException {
        try (FileInputStream in = new FileInputStream(snapshot.file)) {
            byte[] buffer = new byte[8192]; int n;
            while ((n = in.read(buffer)) != -1) destination.write(buffer, 0, n);
        }
        destination.flush();
    }

    public static BackupModels.ExportResult createSnapshot(Context context, OutputStream destination,
            BackupModels.ExportOptions options, String appVersion) throws IOException {
        StagedSnapshot snapshot = createSnapshotFile(context, options, appVersion);
        try { copySnapshot(snapshot, destination); return snapshot.result; }
        finally { snapshot.file.delete(); }
    }

    private static BackupModels.ExportResult createStagedSnapshot(Context context, File staged,
            BackupModels.ExportOptions options, String appVersion) throws IOException {
        File dir = new File(context.getCacheDir(), "c2-backup-export");
        deleteRecursively(dir);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot create snapshot directory");
        File snapshot = new File(dir, BackupConstants.DATABASE);
        try (RideRepository repo = new RideRepository(context)) {
            SQLiteDatabase source = repo.snapshotSource();
            int[] counts;
            synchronized (RideRepository.WRITE_LOCK) {
                // 哈希计算到文件复制共用一次写锁，避免采样或暂停状态在两者之间变化。
                repo.ensureRideIdentity();
                repo.ensureContentHashes();
                // Android 公开 SDK 无 SQLite backup API：锁住所有写入，检查点后复制主库。
                Cursor checkpoint = source.rawQuery("PRAGMA wal_checkpoint(FULL)", null);
                try {
                    if (!checkpoint.moveToFirst() || checkpoint.getInt(0) != 0)
                        throw new IOException("database busy; snapshot checkpoint incomplete");
                } finally { checkpoint.close(); }
                copyDatabaseFile(new File(source.getPath()), snapshot);
                SQLiteDatabase copied = SQLiteDatabase.openDatabase(snapshot.getPath(), null,
                        SQLiteDatabase.OPEN_READONLY);
                try {
                    Cursor check = copied.rawQuery("PRAGMA quick_check", null);
                    try { if (!check.moveToFirst() || !"ok".equalsIgnoreCase(check.getString(0))) throw new IOException("snapshot integrity check failed"); }
                    finally { check.close(); }
                } finally { copied.close(); }
                counts = counts(source);
            }
            BackupModels.Settings settings = settings(context, options);
            try (FileOutputStream out = new FileOutputStream(staged)) {
                writeSnapshot(snapshot, settings, UUID.randomUUID().toString(), System.currentTimeMillis(),
                        source.getVersion(), appVersion, counts[0], counts[1], out);
            }
            // 自校验 manifest 后再允许覆盖目标文件。
            File verifyDir = new File(context.getCacheDir(), "c2-backup-export-verify");
            deleteRecursively(verifyDir);
            try (FileInputStream in = new FileInputStream(staged)) { BackupZip.verifyAndExtract(in, verifyDir); }
            finally { deleteRecursively(verifyDir); }
            return new BackupModels.ExportResult(counts[0], counts[1]);
        } finally { deleteRecursively(dir); }
    }

    /** 纯 Java ZIP 写入，便于在主机上独立验证标准格式。 */
    public static void writeSnapshot(File database, BackupModels.Settings settings, String backupId,
            long exportedAt, int databaseVersion, String appVersion, int rideCount, int sampleCount,
            OutputStream destination) throws IOException {
        Map<String, Object> metadata = metadata(backupId, exportedAt, databaseVersion,
                appVersion, rideCount, sampleCount);
        Map<String, byte[]> text = new LinkedHashMap<>();
        text.put(BackupConstants.METADATA, BackupJson.write(metadata).getBytes(StandardCharsets.UTF_8));
        text.put(BackupConstants.SETTINGS, BackupJson.write(settings.toMap()).getBytes(StandardCharsets.UTF_8));
        try (ZipOutputStream zip = new ZipOutputStream(destination)) {
            zip.putNextEntry(new ZipEntry(BackupConstants.METADATA)); zip.write(text.get(BackupConstants.METADATA)); zip.closeEntry();
            zip.putNextEntry(new ZipEntry(BackupConstants.DATABASE)); copyFile(database, zip); zip.closeEntry();
            zip.putNextEntry(new ZipEntry(BackupConstants.SETTINGS)); zip.write(text.get(BackupConstants.SETTINGS)); zip.closeEntry();
            Map<String, Object> files = new LinkedHashMap<>();
            for (String name : BackupConstants.CONTENT_FILES) files.put(name, BackupConstants.DATABASE.equals(name)
                    ? manifestFileEntry(database) : manifestEntry(text.get(name)));
            Map<String, Object> manifest = new LinkedHashMap<>();
            manifest.put("format_version", BackupConstants.FORMAT_VERSION);
            manifest.put("files", files);
            zip.putNextEntry(new ZipEntry(BackupConstants.MANIFEST));
            zip.write(BackupJson.write(manifest).getBytes(StandardCharsets.UTF_8)); zip.closeEntry();
        }
    }

    public static Map<String, Object> metadata(String backupId, long exportedAt, int databaseVersion,
            String appVersion, int rideCount, int sampleCount) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("format_version", BackupConstants.FORMAT_VERSION);
        metadata.put("backup_id", backupId); metadata.put("exported_at", exportedAt);
        metadata.put("database_version", databaseVersion); metadata.put("app_version", appVersion);
        metadata.put("ride_count", rideCount); metadata.put("sample_count", sampleCount);
        return metadata;
    }

    private static Map<String, Object> manifestEntry(byte[] bytes) throws IOException {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("size", (long) bytes.length); entry.put("sha256", BackupZip.sha256FileBytes(bytes));
        return entry;
    }

    private static Map<String, Object> manifestFileEntry(File file) throws IOException {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("size", file.length()); entry.put("sha256", BackupZip.sha256(file));
        return entry;
    }

    private static void copyDatabaseFile(File source, File target) throws IOException {
        try (FileInputStream in = new FileInputStream(source); FileOutputStream out = new FileOutputStream(target)) {
            byte[] buffer = new byte[8192]; int n;
            while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
            out.getFD().sync();
        }
    }

    private static void copyFile(File file, OutputStream out) throws IOException {
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[8192]; int n;
            while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
        }
    }

    public static BackupModels.BackupSummary inspect(InputStream input, Context context) throws IOException {
        File dir = new File(context.getCacheDir(), "c2-backup-import-" + UUID.randomUUID());
        try {
            BackupZip.verifyAndExtract(input, dir);
            Map<String, Object> metadata = BackupJson.readObject(readFile(new File(dir, BackupConstants.METADATA)));
            if (BackupJson.requireInt(metadata, "format_version") != BackupConstants.FORMAT_VERSION)
                throw new IOException("unsupported backup version");
            BackupModels.BackupSummary summary = new BackupModels.BackupSummary();
            summary.backupId = BackupJson.requireString(metadata.get("backup_id"), "backup_id");
            summary.appVersion = BackupJson.requireString(metadata.get("app_version"), "app_version");
            summary.exportedAt = BackupJson.requireLong(metadata.get("exported_at"), "exported_at");
            summary.databaseVersion = BackupJson.requireLong(metadata.get("database_version"), "database_version");
            summary.rideCount = BackupJson.requireInt(metadata, "ride_count");
            summary.sampleCount = BackupJson.requireInt(metadata, "sample_count");
            summary.settings = BackupModels.Settings.fromMap(BackupJson.readObject(readFile(new File(dir, BackupConstants.SETTINGS))));
            SQLiteDatabase db = SQLiteDatabase.openDatabase(new File(dir, BackupConstants.DATABASE).getPath(),
                    null, SQLiteDatabase.OPEN_READONLY);
            try {
                Cursor check = db.rawQuery("PRAGMA quick_check", null);
                try { if (!check.moveToFirst() || !"ok".equalsIgnoreCase(check.getString(0))) throw new IOException("backup database integrity check failed"); }
                finally { check.close(); }
                int rides = count(db, "SELECT COUNT(*) FROM rides");
                int samples = count(db, "SELECT COUNT(*) FROM ride_samples");
                if (rides != summary.rideCount || samples != summary.sampleCount) throw new IOException("record count mismatch");
            } finally { db.close(); }
            summary.directory = dir;
            return summary;
        } catch (IOException | RuntimeException e) { deleteRecursively(dir); throw e; }
    }

    public static BackupModels.Settings settings(Context context, BackupModels.ExportOptions options) {
        BackupModels.Settings settings = new BackupModels.Settings();
        if (options.includeVehicle) {
            settings.vehicleAddress = com.example.c2monitor.data.DeviceBinding.getAddress(context);
            settings.vehicleName = com.example.c2monitor.data.DeviceBinding.getName(context);
            settings.vehicleModel = settings.vehicleAddress == null ? null : "C2/EC2";
        }
        if (options.includeLanguage) settings.language = LocaleManager.getChoice(context);
        if (options.includeAutoRecord) {
            try (RideRepository repo = new RideRepository(context)) { settings.autoRecord = repo.isAutoRecordEnabled(); }
        }
        return settings;
    }

    private static int count(SQLiteDatabase db, String sql) {
        Cursor c = db.rawQuery(sql, null);
        try { return c.moveToFirst() ? c.getInt(0) : 0; } finally { c.close(); }
    }

    private static int[] counts(SQLiteDatabase db) {
        return new int[]{count(db, "SELECT COUNT(*) FROM rides"), count(db, "SELECT COUNT(*) FROM ride_samples")};
    }

    private static byte[] readFile(File file) throws IOException {
        try (FileInputStream in = new FileInputStream(file)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[8192]; int n;
            while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
            return out.toByteArray();
        }
    }

    public static void deleteRecursively(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteRecursively(child);
        // noinspection ResultOfMethodCallIgnored
        file.delete();
    }
}
