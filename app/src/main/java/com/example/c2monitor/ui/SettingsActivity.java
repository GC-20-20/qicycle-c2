package com.example.c2monitor.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.Switch;

import com.example.c2monitor.R;
import com.example.c2monitor.data.RideRepository;
import com.example.c2monitor.domain.AutoRideLogic;
import com.example.c2monitor.domain.RideMath;

import java.util.Locale;

/** 二级设置页：自动记录总开关 + 语言切换 + 判定口径只读说明。 */
public class SettingsActivity extends Activity {
    private RideRepository repo;

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(LocaleManager.attach(base));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        setTitle(getString(R.string.settings_title));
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
        bindLanguageButtons();
    }

    private void bindLanguageButtons() {
        String choice = LocaleManager.getChoice(this);
        Button[] buttons = {
                findViewById(R.id.btnLangSystem),
                findViewById(R.id.btnLangChinese),
                findViewById(R.id.btnLangEnglish)
        };
        String[] choices = {LocaleManager.FOLLOW_SYSTEM, LocaleManager.CHINESE, LocaleManager.ENGLISH};
        // 与首页三个 Tab 完全一致的样式：选中圆角蓝底白字，未选中白底深色字，去掉方形阴影。
        for (int i = 0; i < buttons.length; i++) {
            boolean active = choices[i].equals(choice);
            buttons[i].setElevation(0f);
            if (active) {
                buttons[i].setBackgroundResource(R.drawable.bg_tab_active);
                buttons[i].setTextColor(getColorCompat(R.color.surface));
            } else {
                buttons[i].setBackgroundColor(getColorCompat(R.color.surface));
                buttons[i].setTextColor(getColorCompat(R.color.text_primary));
            }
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

    /** 阈值文案统一由 AutoRideLogic 常量生成，避免代码改了文案没改。 */
    private void bindRuleText() {
        ((android.widget.TextView) findViewById(R.id.tvRuleStart)).setText(getString(R.string.rule_start,
                AutoRideLogic.AUTO_START_KMH, AutoRideLogic.AUTO_START_MS / 1000));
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
