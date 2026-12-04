package com.example.c2monitor.backup;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 顺序执行备份任务；页面销毁后释放回调，避免持有 Activity。 */
public final class BackupManager {
    public interface Callback {
        void onProgress(String message);
        void onExportDone(BackupModels.ExportResult result);
        void onInspected(BackupModels.BackupSummary summary);
        void onImportDone(BackupModels.ImportResult result);
        void onFailure(String message);
    }
    private static volatile BackupManager instance;
    private final Context context;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile Callback callback;

    private BackupManager(Context context) { this.context = context.getApplicationContext(); }
    public static synchronized BackupManager get(Context context) {
        if (instance == null) instance = new BackupManager(context);
        return instance;
    }
    public void setCallback(Callback callback) { this.callback = callback; }
    public void detach() { callback = null; }
    public boolean isBusy() { return busy; }
    private volatile boolean busy;
    private volatile String phase = "idle";
    private volatile BackupModels.BackupSummary retained;
    private volatile BackupModels.ImportResult lastImportResult;
    public String getPhase() { return phase; }
    public BackupModels.BackupSummary getRetained() { return retained; }
    public BackupModels.ImportResult getLastImportResult() { return lastImportResult; }
    public void clearRetained() { retained = null; }
    public void clearLastImportResult() { lastImportResult = null; lastMessage = ""; }
    public String getLastMessage() { return lastMessage; }
    private volatile String lastMessage = "";

    private void begin(String nextPhase) { begin(nextPhase, null); }

    private void begin(String nextPhase, BackupModels.BackupSummary keep) {
        phase = nextPhase; busy = true;
        // 确认导入时沿用已校验的快照，仅清理被其他任务替换的快照。
        if (retained != null && retained != keep) discard(retained);
        retained = keep;
        lastMessage = "";
    }
    private void idle() { phase = "idle"; busy = false; }

    public void exportData(BackupModels.ExportOptions options, Uri destination, String appVersion) {
        if (busy) return;
        begin("export");
        executor.execute(() -> {
            try {
                progress(lstr(com.example.c2monitor.R.string.backup_working));
                BackupArchive.StagedSnapshot snapshot = BackupArchive.createSnapshotFile(context, options, appVersion);
                try {
                    // 快照完整生成后才以写模式打开目标，生成失败不会截断已有备份。
                    try (OutputStream out = context.getContentResolver().openOutputStream(destination, "w")) {
                        if (out == null) throw new java.io.IOException("cannot open destination");
                        BackupArchive.copySnapshot(snapshot, out);
                    }
                    BackupModels.ExportResult result = snapshot.result;
                    main.post(() -> { idle(); lastMessage = "exported"; Callback cb = callback; if (cb != null) cb.onExportDone(result); });
                } finally { snapshot.file.delete(); }
            } catch (Exception e) { finishFailure(e); }
        });
    }

    private String lstr(int id) { return com.example.c2monitor.ui.LocaleManager.attach(context).getString(id); }

    public void inspect(Uri uri) {
        if (busy) return;
        begin("inspect");
        executor.execute(() -> {
            try {
                progress(lstr(com.example.c2monitor.R.string.backup_validating));
                try (InputStream in = context.getContentResolver().openInputStream(uri)) {
                    if (in == null) throw new java.io.IOException("cannot open backup");
                    BackupModels.BackupSummary summary = BackupArchive.inspect(in, context);
                    try {
                        BackupImporter.inspect(summary.directory);
                    } catch (Exception e) { discard(summary); throw e; }
                    main.post(() -> { idle(); retained = summary; lastMessage = "inspected"; Callback cb = callback; if (cb != null) cb.onInspected(summary); });
                }
            } catch (Exception e) { finishFailure(e); }
        });
    }

    public void mergeData(BackupModels.BackupSummary summary, BackupModels.ImportDecisions decisions) {
        if (busy) return;
        begin("merge", summary);
        executor.execute(() -> {
            BackupModels.ImportResult result = null;
            boolean committed = false;
            try (com.example.c2monitor.data.RideRepository repo =
                    new com.example.c2monitor.data.RideRepository(context)) {
                android.database.sqlite.SQLiteDatabase db = repo.snapshotSource();
                progress(lstr(com.example.c2monitor.R.string.backup_merging));
                synchronized (com.example.c2monitor.data.RideRepository.WRITE_LOCK) {
                    if (com.example.c2monitor.service.RideRecorderService.isRecordingNow())
                        throw new java.io.IOException("finish active ride before import");
                    db.beginTransaction();
                    try {
                        result = BackupImporter.merge(db, summary, decisions);
                        db.setTransactionSuccessful();
                    } finally { db.endTransaction(); }
                }
                committed = true;
                result.settingsApplied = applySettings(context, summary.settings, decisions);
                discard(summary);
                BackupModels.ImportResult done = result;
                main.post(() -> { idle(); retained = null; lastImportResult = done; lastMessage = "merged"; Callback cb = callback; if (cb != null) cb.onImportDone(done); });
            } catch (Exception e) {
                discard(summary);
                if (committed) {
                    String message = lstr(com.example.c2monitor.R.string.backup_settings_partial);
                    main.post(() -> { idle(); retained = null; lastMessage = message; Callback cb = callback; if (cb != null) cb.onFailure(message); });
                } else finishFailure(e);
            }
        });
    }

    private static int applySettings(Context context, BackupModels.Settings settings,
            BackupModels.ImportDecisions decisions) {
        int applied = 0;
        if (decisions.useBackupVehicle && settings.vehicleAddress != null) {
            com.example.c2monitor.data.DeviceBinding.bind(context, settings.vehicleAddress, settings.vehicleName);
            applied++;
        }
        if (decisions.useBackupLanguage && settings.language != null) {
            com.example.c2monitor.ui.LocaleManager.setChoice(context, settings.language);
            applied++;
        }
        if (decisions.useBackupAutoRecord && settings.autoRecord != null) {
            try (com.example.c2monitor.data.RideRepository repo =
                    new com.example.c2monitor.data.RideRepository(context)) {
                repo.setAutoRecordEnabled(settings.autoRecord);
            }
            applied++;
        }
        return applied;
    }

    public void discard(BackupModels.BackupSummary summary) {
        if (summary != null && summary.directory != null) BackupArchive.deleteRecursively(summary.directory);
    }
    private void progress(String message) { main.post(() -> { lastMessage = message; Callback cb = callback; if (cb != null) cb.onProgress(message); }); }
    private void finishFailure(Exception e) {
        String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        main.post(() -> { idle(); retained = null; lastMessage = message; Callback cb = callback; if (cb != null) cb.onFailure(message); });
    }
}
