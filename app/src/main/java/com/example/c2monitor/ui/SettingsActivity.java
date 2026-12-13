package com.example.c2monitor.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.Switch;

import com.example.c2monitor.BuildConfig;
import com.example.c2monitor.R;
import com.example.c2monitor.backup.BackupImporter;
import com.example.c2monitor.data.RideRepository;
import com.example.c2monitor.domain.AutoRideLogic;
import com.example.c2monitor.domain.RideMath;

import java.util.Locale;

/** 二级设置页：自动记录总开关 + 语言切换 + 判定口径只读说明。 */
public class SettingsActivity extends Activity {
    private static final int REQUEST_BACKUP_WRITE = 4101;
    private static final int REQUEST_BACKUP_READ = 4102;
    private RideRepository repo;
    private com.example.c2monitor.backup.BackupManager backupManager;
    private com.example.c2monitor.backup.BackupModels.BackupSummary inspected;
    private String originalLanguage;
    private android.app.AlertDialog progressDialog;

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(LocaleManager.attach(base));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        applySafeAreaInsets();
        setTitle(getString(R.string.settings_title));
        android.widget.TextView aboutVersion = findViewById(R.id.tvAboutVersion);
        aboutVersion.setText(getString(R.string.settings_about_text, BuildConfig.VERSION_NAME));
        findViewById(R.id.btnSettingsBack).setOnClickListener(v -> finish());
        repo = new RideRepository(this);
        originalLanguage = LocaleManager.getChoice(this);
        bindRuleText();
        Switch sw = findViewById(R.id.switchAutoRecord);
        sw.setChecked(repo.isAutoRecordEnabled());
        sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton button, boolean checked) {
                repo.setAutoRecordEnabled(checked);
                // 服务未运行时只持久化开关，不为了一个设置去拉起定位、扫描和前台通知。
                if (com.example.c2monitor.service.RideRecorderService.isRunning) {
                    startService(new Intent(SettingsActivity.this,
                            com.example.c2monitor.service.RideRecorderService.class)
                            .setAction(com.example.c2monitor.service.RideRecorderService.ACTION_AUTO_SETTINGS_CHANGED));
                }
            }
        });
        bindDebugSwitch();
        bindLanguageButtons();
        bindBindingRow();
        backupManager = com.example.c2monitor.backup.BackupManager.get(this);
        restoreBackupState(savedInstanceState);
        backupManager.setCallback(new com.example.c2monitor.backup.BackupManager.Callback() {
            @Override public void onProgress(String message) { showBackupProgress(message); }
            @Override public void onExportDone(com.example.c2monitor.backup.BackupModels.ExportResult result) {
                dismissProgress();
                android.widget.Toast.makeText(SettingsActivity.this,
                        getString(R.string.backup_done_fmt, result.rideCount, result.sampleCount),
                        android.widget.Toast.LENGTH_LONG).show();
            }
            @Override public void onInspected(com.example.c2monitor.backup.BackupModels.BackupSummary summary) {
                dismissProgress(); inspected = summary; showImportDialog();
            }
            @Override public void onImportDone(com.example.c2monitor.backup.BackupModels.ImportResult result) {
                dismissProgress();
                applyImportedSettings();
                android.widget.Toast.makeText(SettingsActivity.this,
                        getString(R.string.backup_result_fmt, result.addedRides, result.addedSamples,
                                result.skippedDuplicates, result.skippedConflicts, result.copiedRides),
                        android.widget.Toast.LENGTH_LONG).show();
            }
            @Override public void onFailure(String message) {
                dismissProgress();
                android.widget.Toast.makeText(SettingsActivity.this, message, android.widget.Toast.LENGTH_LONG).show();
            }
        });
        findViewById(R.id.btnBackup).setOnClickListener(v -> showExportDialog());
        findViewById(R.id.btnRestore).setOnClickListener(v -> chooseRestoreFile());
        com.example.c2monitor.backup.BackupModels.BackupSummary retained = backupManager.getRetained();
        if (retained != null) inspected = retained;
    }

    @Override protected void onSaveInstanceState(android.os.Bundle outState) {
        super.onSaveInstanceState(outState);
        if (pendingExportOptions != null) {
            outState.putBoolean("backup_vehicle", pendingExportOptions.includeVehicle);
            outState.putBoolean("backup_language", pendingExportOptions.includeLanguage);
            outState.putBoolean("backup_auto", pendingExportOptions.includeAutoRecord);
        }
        if (pendingDecisions != null) {
            outState.putBoolean("use_vehicle", pendingDecisions.useBackupVehicle);
            outState.putBoolean("use_language", pendingDecisions.useBackupLanguage);
            outState.putBoolean("use_auto", pendingDecisions.useBackupAutoRecord);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        bindBindingRow(); // 绑定可能在本页打开期间变化（选车确认），回来时刷新
        bindBackgroundLocation();
        if (com.example.c2monitor.service.RideRecorderService.isRunning) {
            startService(new Intent(this, com.example.c2monitor.service.RideRecorderService.class)
                    .setAction(com.example.c2monitor.service.RideRecorderService.ACTION_REFRESH_LOCATION));
        }
        ((android.widget.Switch) findViewById(R.id.switchAutoRecord)).setChecked(repo.isAutoRecordEnabled());
        ((android.widget.Switch) findViewById(R.id.switchDebug)).setChecked(
                com.example.c2monitor.debug.DebugSettings.isEnabled(this));
        if (!backupManager.isBusy() && "merged".equals(backupManager.getLastMessage())) {
            com.example.c2monitor.backup.BackupModels.ImportResult result = backupManager.getLastImportResult();
            if (result != null) {
                android.widget.Toast.makeText(this, getString(R.string.backup_result_fmt,
                        result.addedRides, result.addedSamples, result.skippedDuplicates,
                        result.skippedConflicts, result.copiedRides), android.widget.Toast.LENGTH_LONG).show();
                backupManager.clearLastImportResult();
            }
        } else if (!backupManager.isBusy() && backupManager.getRetained() != null) showImportDialog();
    }

    /**
     * 与 MainActivity 同一套版本分级安全区：API 30+ 由 WindowInsets 补
     * systemBars/刘海，更早版本走 Widget.C2Monitor.Root 的 fitsSystemWindows。
     */
    private void applySafeAreaInsets() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) return;
        View root = findViewById(R.id.settingsRoot);
        if (root == null) return;
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets bars = insets.getInsets(
                    android.view.WindowInsets.Type.systemBars()
                            | android.view.WindowInsets.Type.displayCutout());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        root.requestApplyInsets();
    }

    private static final int REQUEST_LOCATION = 4103;
    private static final int REQUEST_BACKGROUND_LOCATION = 4104;

    private boolean hasFineLocation() {
        return checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    private void bindBackgroundLocation() {
        boolean ready = hasFineLocation() && (android.os.Build.VERSION.SDK_INT < 29
                || checkSelfPermission(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                == android.content.pm.PackageManager.PERMISSION_GRANTED);
        ((android.widget.TextView) findViewById(R.id.tvBackgroundLocation)).setText(ready
                ? R.string.settings_location_ready : R.string.settings_location_required);
        findViewById(R.id.btnBackgroundLocation).setOnClickListener(v -> {
            if (!hasFineLocation()) {
                // 前台定位和后台定位必须分开请求。
                requestPermissions(new String[] {android.Manifest.permission.ACCESS_COARSE_LOCATION,
                        android.Manifest.permission.ACCESS_FINE_LOCATION}, REQUEST_LOCATION);
            } else {
                new android.app.AlertDialog.Builder(this)
                        .setTitle(R.string.settings_background_location)
                        .setMessage(R.string.settings_location_explain)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.settings_location_action, (d, w) -> {
                            if (android.os.Build.VERSION.SDK_INT == 29 && !ready) {
                                requestPermissions(new String[] {
                                        android.Manifest.permission.ACCESS_BACKGROUND_LOCATION},
                                        REQUEST_BACKGROUND_LOCATION);
                            } else {
                                startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        android.net.Uri.parse("package:" + getPackageName())));
                            }
                        }).show();
            }
        });
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(requestCode, permissions, grants);
        if (requestCode == REQUEST_LOCATION || requestCode == REQUEST_BACKGROUND_LOCATION) {
            bindBackgroundLocation();
            if (hasFineLocation() && com.example.c2monitor.service.RideRecorderService.isRunning) {
                startService(new Intent(this, com.example.c2monitor.service.RideRecorderService.class)
                        .setAction(com.example.c2monitor.service.RideRecorderService.ACTION_REFRESH_LOCATION));
            }
        }
    }

    private void bindDebugSwitch() {
        Switch sw = findViewById(R.id.switchDebug);
        sw.setChecked(com.example.c2monitor.debug.DebugSettings.isEnabled(this));
        sw.setOnCheckedChangeListener((button, checked) ->
                com.example.c2monitor.debug.DebugSettings.setEnabled(this, checked));
    }

    private void bindBindingRow() {
        android.widget.TextView tv = findViewById(R.id.tvBinding);
        Button btn = findViewById(R.id.btnUnbind);
        String addr = com.example.c2monitor.data.DeviceBinding.getAddress(this);
        if (addr == null) {
            tv.setText(R.string.settings_unbound);
            btn.setEnabled(true);
            btn.setText(R.string.btn_scan_bind);
            // 未绑定时的持久入口：回到扫描选择（解决取消后无处重扫的问题）。
            btn.setOnClickListener(v -> {
                // 总是发送重扫：服务在跑就直接扫描，没跑会顺带拉起服务再扫描。
                startService(new Intent(this, com.example.c2monitor.service.RideRecorderService.class)
                        .setAction(com.example.c2monitor.service.RideRecorderService.ACTION_RESCAN_BIND));
                finish();
            });
        } else {
            btn.setText(R.string.btn_unbind);
            String name = com.example.c2monitor.data.DeviceBinding.getName(this);
            tv.setText(getString(R.string.settings_bound_to, name != null && !name.isEmpty() ? name : addr));
            btn.setEnabled(true);
            btn.setOnClickListener(v -> new android.app.AlertDialog.Builder(this)
                    .setTitle(R.string.unbind_title)
                    .setMessage(R.string.unbind_message)
                    .setNegativeButton(R.string.unbind_cancel, null)
                    .setPositiveButton(R.string.unbind_positive, (d, w) -> {
                        com.example.c2monitor.data.DeviceBinding.unbind(this);
                        // 通知运行中的服务解绑并回到扫描流程；未运行则下次启动自然进入扫描。
                        if (com.example.c2monitor.service.RideRecorderService.isRunning) {
                            startService(new Intent(this, com.example.c2monitor.service.RideRecorderService.class)
                                    .setAction(com.example.c2monitor.service.RideRecorderService.ACTION_UNBIND));
                        }
                        bindBindingRow();
                    })
                    .show());
        }
    }

    private void bindLanguageButtons() {
        String choice = LocaleManager.getChoice(this);
        Button[] buttons = {
                findViewById(R.id.btnLangSystem),
                findViewById(R.id.btnLangChinese),
                findViewById(R.id.btnLangEnglish)
        };
        String[] choices = {LocaleManager.FOLLOW_SYSTEM, LocaleManager.CHINESE, LocaleManager.ENGLISH};
        // Shared navigation selector: pale-brand selected state, focus ring, no platform shadow.
        for (int i = 0; i < buttons.length; i++) {
            boolean active = choices[i].equals(choice);
            buttons[i].setElevation(0f);
            buttons[i].setActivated(active);
            buttons[i].setSelected(active);
            buttons[i].setTextColor(getColorCompat(active ? R.color.brand_primary : R.color.text_primary));
        }
        buttons[0].setOnClickListener(v -> setLanguage(choices[0]));
        buttons[1].setOnClickListener(v -> setLanguage(choices[1]));
        buttons[2].setOnClickListener(v -> setLanguage(choices[2]));
    }

    private int getColorCompat(int id) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) return getColor(id);
        return getResources().getColor(id);
    }

    private void setLanguage(String choice) {
        if (choice.equals(LocaleManager.getChoice(this))) return;
        LocaleManager.setChoice(this, choice); // commit() 同步落盘，确保重启后能读到
        // 清空任务栈并以新语言重建首页；服务也各自应用语言，通知栏随之刷新。
        android.content.Intent i = new android.content.Intent(this, com.example.c2monitor.MainActivity.class);
        i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                | android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(i);
        finish();
    }

    private void showExportDialog() {
        if (backupManager.isBusy()) { toast(R.string.backup_busy); return; }
        View content = getLayoutInflater().inflate(R.layout.dialog_backup_export, null);
        new android.app.AlertDialog.Builder(this).setTitle(R.string.backup_title).setView(content)
                .setNegativeButton(R.string.backup_cancel, null)
                .setPositiveButton(R.string.backup_create, (d, w) -> {
                    com.example.c2monitor.backup.BackupModels.ExportOptions options =
                            new com.example.c2monitor.backup.BackupModels.ExportOptions(
                                    ((android.widget.CheckBox) content.findViewById(R.id.cbBackupVehicle)).isChecked(),
                                    ((android.widget.CheckBox) content.findViewById(R.id.cbBackupLanguage)).isChecked(),
                                    ((android.widget.CheckBox) content.findViewById(R.id.cbBackupAutoRecord)).isChecked());
                    android.content.Intent intent = new android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT);
                    intent.addCategory(android.content.Intent.CATEGORY_OPENABLE);
                    intent.setType(com.example.c2monitor.backup.BackupConstants.MIME);
                    intent.putExtra(android.content.Intent.EXTRA_TITLE, getString(R.string.backup_file_name,
                            new java.text.SimpleDateFormat(getString(R.string.backup_date_fmt), java.util.Locale.US)
                                    .format(new java.util.Date())));
                    pendingExportOptions = options;
                    startActivityForResult(intent, REQUEST_BACKUP_WRITE);
                }).show();
    }

    private com.example.c2monitor.backup.BackupModels.ExportOptions pendingExportOptions;

    private void chooseRestoreFile() {
        if (backupManager.isBusy()) { toast(R.string.backup_busy); return; }
        if (com.example.c2monitor.service.RideRecorderService.isRecordingNow()) {
            toast(R.string.backup_finish_ride); return;
        }
        android.content.Intent intent = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(android.content.Intent.CATEGORY_OPENABLE);
        intent.setType(com.example.c2monitor.backup.BackupConstants.MIME);
        startActivityForResult(intent, REQUEST_BACKUP_READ);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, android.content.Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        if (requestCode == REQUEST_BACKUP_WRITE && pendingExportOptions != null) {
            backupManager.exportData(pendingExportOptions, data.getData(), BuildConfig.VERSION_NAME);
            pendingExportOptions = null;
        } else if (requestCode == REQUEST_BACKUP_READ) {
            backupManager.inspect(data.getData());
        }
    }

    private void showImportDialog() {
        if (inspected == null) return;
        try {
            BackupImporter.summarize(inspected, repo.snapshotSource());
        } catch (Exception e) {
            backupManager.discard(inspected); inspected = null;
            android.widget.Toast.makeText(this, getString(R.string.backup_import_failed, e.getMessage()),
                    android.widget.Toast.LENGTH_LONG).show(); return;
        }
        View content = getLayoutInflater().inflate(R.layout.dialog_backup_import, null);
        ((android.widget.TextView) content.findViewById(R.id.tvBackupSummary)).setText(getString(
                R.string.backup_summary_fmt, inspected.rideCount, inspected.sampleCount,
                inspected.newCount, inspected.duplicateCount, inspected.conflictCount));
        android.widget.CheckBox vehicle = content.findViewById(R.id.cbUseVehicle);
        android.widget.CheckBox language = content.findViewById(R.id.cbUseLanguage);
        android.widget.CheckBox autoRecord = content.findViewById(R.id.cbUseAutoRecord);
        vehicle.setEnabled(inspected.settings.vehicleAddress != null);
        language.setEnabled(inspected.settings.language != null);
        autoRecord.setEnabled(inspected.settings.autoRecord != null);
        ((android.widget.TextView) content.findViewById(R.id.tvBackupSettingsValues)).setText(
                inspected.settings.vehicleAddress + "\n" + inspected.settings.language + "\n"
                        + (inspected.settings.autoRecord == null ? getString(R.string.backup_not_included)
                        : getString(R.string.backup_use_auto_record) + ": " + inspected.settings.autoRecord));
        new android.app.AlertDialog.Builder(this).setTitle(R.string.backup_import_title).setView(content)
                .setNegativeButton(R.string.backup_cancel, null)
                .setOnCancelListener(d -> { backupManager.discard(inspected); inspected = null; })
                .setPositiveButton(R.string.backup_confirm_merge, (d, w) -> {
                    com.example.c2monitor.backup.BackupModels.ImportDecisions decisions =
                            new com.example.c2monitor.backup.BackupModels.ImportDecisions();
                    decisions.duplicates = ((android.widget.RadioButton) content.findViewById(R.id.rbDupCopy)).isChecked()
                            ? com.example.c2monitor.backup.BackupModels.CopyMode.COPY : com.example.c2monitor.backup.BackupModels.CopyMode.SKIP;
                    decisions.conflicts = ((android.widget.RadioButton) content.findViewById(R.id.rbConflictCopy)).isChecked()
                            ? com.example.c2monitor.backup.BackupModels.CopyMode.COPY : com.example.c2monitor.backup.BackupModels.CopyMode.SKIP;
                    decisions.useBackupVehicle = vehicle.isChecked();
                    decisions.useBackupLanguage = language.isChecked();
                    decisions.useBackupAutoRecord = autoRecord.isChecked();
                    pendingDecisions = decisions;
                    backupManager.mergeData(inspected, decisions);
                }).show();
    }

    private com.example.c2monitor.backup.BackupModels.ImportDecisions pendingDecisions;

    private void restoreBackupState(android.os.Bundle state) {
        if (state == null) return;
        pendingExportOptions = new com.example.c2monitor.backup.BackupModels.ExportOptions(
                state.getBoolean("backup_vehicle", true), state.getBoolean("backup_language", true),
                state.getBoolean("backup_auto", true));
        pendingDecisions = new com.example.c2monitor.backup.BackupModels.ImportDecisions();
        pendingDecisions.useBackupVehicle = state.getBoolean("use_vehicle");
        pendingDecisions.useBackupLanguage = state.getBoolean("use_language");
        pendingDecisions.useBackupAutoRecord = state.getBoolean("use_auto");
    }

    private void applyImportedSettings() {
        if (inspected == null || pendingDecisions == null) return;
        backupManager.discard(inspected);
        inspected = null; pendingDecisions = null;
        ((android.widget.Switch) findViewById(R.id.switchAutoRecord)).setChecked(repo.isAutoRecordEnabled());
        bindBindingRow();
        if (com.example.c2monitor.service.RideRecorderService.isRunning) {
            startService(new android.content.Intent(this, com.example.c2monitor.service.RideRecorderService.class)
                    .setAction(com.example.c2monitor.service.RideRecorderService.ACTION_RESCAN_BIND));
            startService(new android.content.Intent(this, com.example.c2monitor.service.RideRecorderService.class)
                    .setAction(com.example.c2monitor.service.RideRecorderService.ACTION_AUTO_SETTINGS_CHANGED));
        }
        if (!originalLanguage.equals(com.example.c2monitor.ui.LocaleManager.getChoice(this))) recreate();
    }

    private void toast(int resId) { android.widget.Toast.makeText(this, resId, android.widget.Toast.LENGTH_SHORT).show(); }
    private void showBackupProgress(String message) {
        if (progressDialog == null) progressDialog = new android.app.AlertDialog.Builder(this)
                .setMessage(message).setCancelable(false).show();
        else ((android.widget.TextView) progressDialog.findViewById(android.R.id.message)).setText(message);
    }
    private void dismissProgress() { if (progressDialog != null) { progressDialog.dismiss(); progressDialog = null; } }
    @Override protected void onDestroy() {
        if (backupManager != null) backupManager.detach();
        dismissProgress(); super.onDestroy();
    }

    /** 阈值文案统一由 AutoRideLogic 常量生成，避免代码改了文案没改。 */
    private void bindRuleText() {
        ((android.widget.TextView) findViewById(R.id.tvRuleStart)).setText(getString(R.string.rule_start,
                AutoRideLogic.AUTO_START_KMH, AutoRideLogic.AUTO_START_MS / 1000,
                com.example.c2monitor.domain.RideStartBuffer.MAX_AGE_MS / 1000));
        ((android.widget.TextView) findViewById(R.id.tvRulePause)).setText(getString(R.string.rule_pause,
                RideMath.PAUSE_KMH, RideMath.PAUSE_MS / 1000,
                RideMath.RESUME_KMH, RideMath.RESUME_MS / 1000));
        ((android.widget.TextView) findViewById(R.id.tvRuleStop)).setText(getString(R.string.rule_stop,
                AutoRideLogic.AUTO_STOP_KMH, AutoRideLogic.AUTO_STOP_MS / 60000,
                AutoRideLogic.CONFIRM_WINDOW_MS / 1000));
        ((android.widget.TextView) findViewById(R.id.tvRuleAway)).setText(getString(R.string.rule_away,
                AutoRideLogic.AWAY_METERS, AutoRideLogic.AWAY_MS / 1000, AutoRideLogic.AWAY_MIN_POINTS,
                RideMath.GPS_ACCURACY_MAX_M, AutoRideLogic.AWAY_STOP_ANCHOR_MS / 1000));
        ((android.widget.TextView) findViewById(R.id.tvRuleRecovery)).setText(getString(R.string.rule_recovery,
                AutoRideLogic.AUTO_FINISH_AFTER_KILL_MS / 1000));
        ((android.widget.TextView) findViewById(R.id.tvRuleDisconnect)).setText(getString(R.string.rule_disconnect,
                AutoRideLogic.DISCONNECT_FINISH_MS / 1000));
        ((android.widget.TextView) findViewById(R.id.tvRuleSource)).setText(getString(R.string.rule_source));
    }
}
