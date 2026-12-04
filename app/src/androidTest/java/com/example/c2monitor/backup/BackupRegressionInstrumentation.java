package com.example.c2monitor.backup;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.database.Cursor;
import android.database.DatabaseErrorHandler;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.os.Bundle;

import com.example.c2monitor.data.DbHelper;
import com.example.c2monitor.data.RideRepository;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Real Android SQLite regressions, using isolated databases and the platform runner protocol.
 * Run with :app:connectedDebugAndroidTest. No third-party test libraries are required. */
public final class BackupRegressionInstrumentation extends Instrumentation {
    private static final BackupModels.ExportOptions OPTIONS =
            new BackupModels.ExportOptions(false, false, false);
    private IsolatedContext context;
    private BackupManager manager;

    @Override public void onCreate(Bundle arguments) { super.onCreate(arguments); start(); }

    @Override public void onStart() {
        String[] tests = {"sampleRoundTrip", "confirmedRestore", "repeatedActiveBackup",
                "pauseReasonBackup", "legacyActiveHash", "sampleHashAtomicity", "unfinishedHistoryImport"};
        int failures = 0;
        for (int i = 0; i < tests.length; i++) {
            Bundle status = new Bundle();
            status.putString("id", "InstrumentationTestRunner");
            status.putString("class", getClass().getName());
            status.putString("test", tests[i]);
            status.putInt("numtests", tests.length);
            status.putInt("current", i + 1);
            sendStatus(1, status);
            try {
                context = new IsolatedContext(getTargetContext());
                switch (tests[i]) {
                    case "sampleRoundTrip": sampleRoundTrip(); break;
                    case "confirmedRestore": confirmedRestore(); break;
                    case "repeatedActiveBackup": repeatedActiveBackup(); break;
                    case "pauseReasonBackup": pauseReasonBackup(); break;
                    case "legacyActiveHash": legacyActiveHash(); break;
                    case "sampleHashAtomicity": sampleHashAtomicity(); break;
                    case "unfinishedHistoryImport": unfinishedHistoryImport(); break;
                    default: throw new AssertionError(tests[i]);
                }
                sendStatus(0, status);
            } catch (Throwable failure) {
                failures++;
                status.putString("stack", android.util.Log.getStackTraceString(failure));
                sendStatus(-2, status);
            } finally {
                if (manager != null) {
                    manager.detach();
                    // This test-created manager owns its own executor; do not leak a worker per run.
                    try {
                        java.lang.reflect.Field field = BackupManager.class.getDeclaredField("executor");
                        field.setAccessible(true);
                        java.util.concurrent.ExecutorService executor =
                                (java.util.concurrent.ExecutorService) field.get(manager);
                        executor.shutdown();
                        if (!executor.awaitTermination(15, TimeUnit.SECONDS)) executor.shutdownNow();
                    } catch (Exception ignored) {}
                    manager = null;
                }
                if (context != null) { context.close(); context = null; }
            }
        }
        Bundle result = new Bundle();
        result.putString("stream", "\nTests run: " + tests.length + ", failures: " + failures + "\n");
        finish(failures == 0 ? Activity.RESULT_OK : Activity.RESULT_CANCELED, result);
    }

    private long finishedRide() {
        RideRepository repo = context.repository();
        long id = repo.startRide(1000, "MANUAL");
        repo.addSample(id, 2000, 12.5, "BLE", 31.25, 121.5, 8.5f, 3.0f, 73, 1234, true);
        repo.addSample(id, 3000, 0, "BLE", null, null, null, null, null, null, false);
        repo.finishRide(id, 4000, 3000, 1000, 3.5, "BLE", 4.2, 12.5, 12.5, "MANUAL");
        return id;
    }

    private File export() throws Exception {
        File zip = new File(context.getCacheDir(), "fixture-" + UUID.randomUUID() + ".zip");
        try (FileOutputStream out = new FileOutputStream(zip)) {
            BackupArchive.createSnapshot(context, out, OPTIONS, "regression");
        }
        return zip;
    }

    private BackupModels.BackupSummary inspect(File zip) throws Exception {
        BackupModels.BackupSummary summary;
        try (FileInputStream in = new FileInputStream(zip)) { summary = BackupArchive.inspect(in, context); }
        try { BackupImporter.inspect(summary.directory); return summary; }
        catch (Exception e) { BackupArchive.deleteRecursively(summary.directory); throw e; }
    }

    private BackupModels.ImportResult merge(SQLiteDatabase target, BackupModels.BackupSummary summary,
            BackupModels.ImportDecisions decisions) throws Exception {
        synchronized (RideRepository.WRITE_LOCK) {
            target.beginTransaction();
            try {
                BackupModels.ImportResult result = BackupImporter.merge(target, summary, decisions);
                target.setTransactionSuccessful();
                return result;
            } finally { target.endTransaction(); }
        }
    }

    private void sampleRoundTrip() throws Exception {
        finishedRide();
        BackupModels.BackupSummary summary = inspect(export());
        try (SQLiteDatabase target = SQLiteDatabase.create(null)) {
            new DbHelper(context).onCreate(target);
            target.setVersion(summary.databaseVersion > 0 ? (int) summary.databaseVersion : 5);
            BackupModels.ImportDecisions decisions = new BackupModels.ImportDecisions();
            BackupModels.ImportResult result = merge(target, summary, decisions);
            check(result.addedRides == 1 && result.addedSamples == 2, "ride and samples imported");
            try (Cursor c = target.rawQuery("SELECT t_ms,speed_kmh,speed_source,lat,lng,gps_accuracy_m,"
                    + "gps_speed_mps,battery_pct,pulse_raw,is_moving FROM ride_samples ORDER BY id", null)) {
                check(c.moveToNext(), "first sample exists");
                check(c.getLong(0) == 2000 && c.getDouble(1) == 12.5 && "BLE".equals(c.getString(2)),
                        "time, speed and source preserved");
                check(c.getDouble(3) == 31.25 && c.getDouble(4) == 121.5 && c.getFloat(5) == 8.5f
                        && c.getFloat(6) == 3.0f && c.getInt(7) == 73 && c.getInt(8) == 1234
                        && c.getInt(9) == 1, "all optional fields and moving flag preserved");
                check(c.moveToNext() && c.getInt(9) == 0, "stationary flag preserved");
                for (int column = 3; column <= 8; column++) check(c.isNull(column), "nullable field preserved");
            }
            result = merge(target, summary, decisions);
            check(result.skippedDuplicates == 1 && result.addedSamples == 0, "repeat import skips duplicate");
            decisions.duplicates = BackupModels.CopyMode.COPY;
            result = merge(target, summary, decisions);
            check(result.copiedRides == 1 && result.addedSamples == 2, "duplicate copy keeps samples");
        } finally { BackupArchive.deleteRecursively(summary.directory); }
    }

    private void confirmedRestore() throws Exception {
        finishedRide();
        File zip = export();
        Constructor<BackupManager> constructor = BackupManager.class.getDeclaredConstructor(Context.class);
        constructor.setAccessible(true);
        manager = constructor.newInstance(context);
        Callbacks callbacks = new Callbacks();
        runOnMainSync(() -> { manager.setCallback(callbacks); manager.inspect(Uri.fromFile(zip)); });
        check(callbacks.inspected.await(15, TimeUnit.SECONDS), "inspection callback delivered");
        check(callbacks.error == null && callbacks.summary != null, "inspection succeeded: " + callbacks.error);
        File directory = callbacks.summary.directory;
        check(new File(directory, BackupConstants.DATABASE).isFile(), "inspected database retained");
        BackupModels.ImportDecisions decisions = new BackupModels.ImportDecisions();
        decisions.duplicates = BackupModels.CopyMode.COPY;
        runOnMainSync(() -> manager.mergeData(callbacks.summary, decisions));
        check(callbacks.imported.await(15, TimeUnit.SECONDS), "import callback delivered");
        check(callbacks.error == null && callbacks.result != null, "confirmed import succeeded: " + callbacks.error);
        check(callbacks.result.addedRides == 1 && callbacks.result.addedSamples == 2, "confirmed import copies samples");
        check(!directory.exists() && manager.getRetained() == null, "completed import releases staged data");
    }

    private void repeatedActiveBackup() throws Exception {
        RideRepository repo = context.repository();
        long id = repo.startRide(1000, "MANUAL");
        repo.addSample(id, 2000, 12, "BLE", null, null, null, null, 80, 10, true);
        BackupModels.BackupSummary first = inspect(export());
        BackupArchive.deleteRecursively(first.directory);
        check(hash(repo, id) != null, "first backup populated source hash");
        repo.addSample(id, 3000, 14, "BLE", null, null, null, null, 79, 11, true);
        check(hash(repo, id) == null, "sample invalidates hash before another export can refresh it");
        BackupModels.BackupSummary second = inspect(export());
        try { check(second.sampleCount == 2, "second backup validates with additional sample"); }
        finally { BackupArchive.deleteRecursively(second.directory); }
    }

    private void pauseReasonBackup() throws Exception {
        RideRepository repo = context.repository();
        long id = finishedRide();
        BackupModels.BackupSummary first = inspect(export());
        BackupArchive.deleteRecursively(first.directory);
        repo.setPauseReason(id, "MANUAL");
        BackupModels.BackupSummary second = inspect(export());
        BackupArchive.deleteRecursively(second.directory);
    }

    private void legacyActiveHash() throws Exception {
        RideRepository repo = context.repository();
        long id = repo.startRide(1000, "MANUAL");
        repo.addSample(id, 2000, 12, "BLE", null, null, null, null, null, null, true);
        // Simulate an unfinished ride whose cached hash was left stale by an older app version.
        synchronized (RideRepository.WRITE_LOCK) {
            repo.snapshotSource().execSQL("UPDATE rides SET content_hash=? WHERE id=?",
                    new Object[]{"0000000000000000000000000000000000000000000000000000000000000000", id});
        }
        BackupModels.BackupSummary summary = inspect(export());
        BackupArchive.deleteRecursively(summary.directory);
    }

    private static String hash(RideRepository repo, long id) {
        try (Cursor c = repo.snapshotSource().rawQuery("SELECT content_hash FROM rides WHERE id=?",
                new String[]{String.valueOf(id)})) {
            check(c.moveToFirst(), "ride exists");
            return c.isNull(0) ? null : c.getString(0);
        }
    }

    private void sampleHashAtomicity() throws Exception {
        RideRepository repo = context.repository();
        long id = finishedRide();
        String original = hash(repo, id);
        SQLiteDatabase db = repo.snapshotSource();
        db.execSQL("CREATE TRIGGER reject_hash BEFORE UPDATE OF content_hash ON rides "
                + "BEGIN SELECT RAISE(ABORT, 'test hash write failure'); END");
        try {
            try {
                repo.addSample(id, 3500, 15, "BLE", null, null, null, null, null, null, true);
                throw new AssertionError("hash invalidation failure did not abort addSample");
            } catch (android.database.SQLException expected) {
                check(original.equals(hash(repo, id)), "failed write retains original hash");
                try (Cursor c = db.rawQuery("SELECT COUNT(*) FROM ride_samples WHERE ride_id=?",
                        new String[]{String.valueOf(id)})) {
                    check(c.moveToFirst() && c.getInt(0) == 2, "failed invalidation rolls back sample insertion");
                }
            }
        } finally { db.execSQL("DROP TRIGGER reject_hash"); }
    }

    private void unfinishedHistoryImport() throws Exception {
        RideRepository repo = context.repository();
        long movingId = repo.startRide(1000, "MANUAL");
        repo.addSample(movingId, 2000, 12, "BLE", null, null, null, null, 80, 10, true);
        repo.addSample(movingId, 3000, 18, "BLE", null, null, null, null, 79, 11, true);
        long emptyId = repo.startRide(5000, "MANUAL");
        File zip = export();
        BackupModels.BackupSummary summary = inspect(zip);
        try (SQLiteDatabase target = SQLiteDatabase.create(null)) {
            new DbHelper(context).onCreate(target);
            BackupModels.ImportResult result = merge(target, summary, new BackupModels.ImportDecisions());
            check(result.addedRides == 2 && result.addedSamples == 2, "unfinished rides imported");
            try (Cursor c = target.rawQuery("SELECT end_ms,elapsed_ms,moving_ms,distance_m,max_speed_kmh "
                    + "FROM rides WHERE end_ms>0 ORDER BY start_ms", null)) {
                check(c.moveToNext() && c.getLong(0) == 3000 && c.getLong(1) == 2000
                        && c.getLong(2) == 1000 && Math.abs(c.getDouble(3) - 5.0) < 0.00001
                        && c.getDouble(4) == 18, "unfinished ride is visible with recomputed totals");
                check(c.moveToNext() && c.getLong(0) == 5000 && c.getLong(1) == 0
                        && c.getDouble(3) == 0, "ride without samples is visible with zero totals");
            }
            // The original backup remains unchanged; canonicalization must be repeatable.
            BackupModels.BackupSummary again = inspect(zip);
            try {
                BackupImporter.inspect(again.directory); // Also validates the recomputed canonical hashes.
                result = merge(target, again, new BackupModels.ImportDecisions());
                check(result.skippedDuplicates == 2 && result.addedRides == 0, "repeat import remains idempotent");
            } finally { BackupArchive.deleteRecursively(again.directory); }
        } finally { BackupArchive.deleteRecursively(summary.directory); }
        check(repo.getRide(movingId).endMs == 0 && repo.getActiveRideId() == emptyId,
                "normalizing a backup does not finish or resume the source app's rides");
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static final class Callbacks implements BackupManager.Callback {
        final CountDownLatch inspected = new CountDownLatch(1), imported = new CountDownLatch(1);
        volatile BackupModels.BackupSummary summary;
        volatile BackupModels.ImportResult result;
        volatile String error;
        @Override public void onProgress(String message) {}
        @Override public void onExportDone(BackupModels.ExportResult result) {}
        @Override public void onInspected(BackupModels.BackupSummary summary) {
            this.summary = summary; inspected.countDown();
        }
        @Override public void onImportDone(BackupModels.ImportResult result) {
            this.result = result; imported.countDown();
        }
        @Override public void onFailure(String message) {
            error = message; inspected.countDown(); imported.countDown();
        }
    }

    /** Every open helper and backup manager uses this directory, never the installed app's data. */
    private static final class IsolatedContext extends ContextWrapper {
        private final File root;
        private final List<SQLiteDatabase> databases = new ArrayList<>();
        private final List<RideRepository> repositories = new ArrayList<>();
        RideRepository repository() {
            RideRepository repo = new RideRepository(this);
            repositories.add(repo);
            return repo;
        }
        IsolatedContext(Context base) {
            super(base);
            root = new File(base.getCacheDir(), "backup-regression-" + UUID.randomUUID());
            check(new File(root, "cache").mkdirs(), "isolated cache created");
        }
        @Override public Context getApplicationContext() { return this; }
        @Override public File getCacheDir() { return new File(root, "cache"); }
        @Override public File getDatabasePath(String name) { return new File(root, name); }
        @Override public SQLiteDatabase openOrCreateDatabase(String name, int mode,
                SQLiteDatabase.CursorFactory factory) {
            return openOrCreateDatabase(name, mode, factory, null);
        }
        @Override public synchronized SQLiteDatabase openOrCreateDatabase(String name, int mode,
                SQLiteDatabase.CursorFactory factory, DatabaseErrorHandler errorHandler) {
            SQLiteDatabase db = SQLiteDatabase.openDatabase(getDatabasePath(name).getPath(), factory,
                    SQLiteDatabase.CREATE_IF_NECESSARY, errorHandler);
            databases.add(db);
            return db;
        }
        void close() {
            // API 27+ SQLiteOpenHelper opens paths directly, bypassing openOrCreateDatabase.
            for (RideRepository repo : repositories) repo.close();
            for (SQLiteDatabase db : databases) if (db.isOpen()) db.close();
            BackupArchive.deleteRecursively(root);
        }
    }
}
