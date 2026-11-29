package com.example.c2monitor.ui;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.CompoundButton;
import android.widget.Switch;

import com.example.c2monitor.R;
import com.example.c2monitor.data.RideRepository;
import com.example.c2monitor.domain.AutoRideLogic;
import com.example.c2monitor.domain.RideMath;

import java.util.Locale;

/** 二级设置页：自动记录总开关 + 判定口径只读说明。 */
public class SettingsActivity extends Activity {
    private RideRepository repo;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        setTitle("设置");
        repo = new RideRepository(this);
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
    }

    /** 阈值文案统一由 AutoRideLogic 常量生成，避免代码改了文案没改。 */
    private void bindRuleText() {
        ((android.widget.TextView) findViewById(R.id.tvRuleStart)).setText(String.format(Locale.US,
                "自动开始：BLE 速度 ≥ %.0f km/h 持续 %d 秒，仅 BLE，不 GPS 兜底",
                AutoRideLogic.AUTO_START_KMH, AutoRideLogic.AUTO_START_MS / 1000));
        ((android.widget.TextView) findViewById(R.id.tvRulePause)).setText(String.format(Locale.US,
                "自动暂停 / 恢复：≤ %.1f km/h 持续 %d 秒暂停；> %.0f km/h 持续 %d 秒恢复",
                RideMath.PAUSE_KMH, RideMath.PAUSE_MS / 1000,
                RideMath.RESUME_KMH, RideMath.RESUME_MS / 1000));
        ((android.widget.TextView) findViewById(R.id.tvRuleStop)).setText(String.format(Locale.US,
                "自动结束：停稳 ≤ %.0f km/h 持续 %d 分钟，先通知，%d 秒无操作后结束",
                AutoRideLogic.AUTO_STOP_KMH, AutoRideLogic.AUTO_STOP_MS / 60000,
                AutoRideLogic.CONFIRM_WINDOW_MS / 1000));
        ((android.widget.TextView) findViewById(R.id.tvRuleAway)).setText(String.format(Locale.US,
                "远离车辆：≥ %.0f 米持续 %d 秒，需 %d 个有效 GPS 点、精度 ≤ %.0f 米",
                AutoRideLogic.AWAY_METERS, AutoRideLogic.AWAY_MS / 1000, AutoRideLogic.AWAY_MIN_POINTS,
                RideMath.GPS_ACCURACY_MAX_M));
        ((android.widget.TextView) findViewById(R.id.tvRuleRecovery)).setText(String.format(Locale.US,
                "后台被杀：最后样本距今超过 %d 秒时按最后样本结束，空档不计入时长",
                AutoRideLogic.AUTO_FINISH_AFTER_KILL_MS / 1000));
    }
}
