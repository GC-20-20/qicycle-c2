package com.example.c2monitor.ui;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import com.example.c2monitor.R;
import com.example.c2monitor.data.RideRepository;
import com.example.c2monitor.domain.TrackReplay;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** 骑行总结：双折线图 + 带方向/回放的离线轨迹示意。 */
public class RideSummaryActivity extends Activity {
    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(LocaleManager.attach(base));
    }

    private RideRepository repo;
    private final Handler replayHandler = new Handler();
    private final Runnable replayTick = new Runnable() {
        @Override public void run() {
            if (!playing || track == null) return;
            long elapsed = replayElapsedMs(System.currentTimeMillis());
            float progress = (float) elapsed / TrackReplay.defaultDurationMs();
            int idx = Math.min(track.frameCount() - 1,
                    Math.max(0, Math.round(progress * (track.frameCount() - 1))));
            track.setReplayIndex(idx);
            TrackReplay.Frame f = track.frameAt(idx);
            if (f != null) replayInfo.setText(replayInfoText(f));
            if (progress >= 1f) { stopReplay(); return; }
            replayHandler.postDelayed(this, 60);
        }
    };
    private TrackSketchView track;
    private TextView replayInfo;
    private Button btnReplay, btnSpeed;
    private boolean playing;
    private boolean resumeAfterPause;
    private long replayStartMs;      // 当前时间锚点
    private long replayAnchorMs;     // 切换倍速时的播放时间锚点
    private long replayAnchorElapsed; // 切换倍速时已播放的虚拟时长
    private float replaySpeed = 1f;
    private final float[] speeds = {1f, 4f, 16f};

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ride_summary);
        applySafeAreaInsets();
        repo = new RideRepository(this);
        final long id = getIntent().getLongExtra("ride_id", -1);
        findViewById(R.id.btnBack).setOnClickListener(v -> {
            finish();
            overridePendingTransition(R.anim.activity_fade_in, R.anim.activity_fade_out);
        });
        final RideRepository.RideDetail d = repo.getRide(id);
        if (d == null) {
            View unavailable = findViewById(R.id.tvUnavailable);
            View back = findViewById(R.id.btnBack);
            unavailable.setVisibility(View.VISIBLE);
            back.setVisibility(View.VISIBLE);
            findViewById(R.id.summaryContent).setVisibility(View.GONE);
            return;
        }

        ((TextView) findViewById(R.id.tvDate)).setText(new Date(d.startMs).toLocaleString()
                + "\n" + RideViewData.triggerLabel(this, d.origin, d.endReason));
        ((TextView) findViewById(R.id.tvDistance)).setText(RideViewData.formatDistance(d.distanceM));
        ((TextView) findViewById(R.id.tvMoving)).setText(getString(R.string.summary_duration_value, RideViewData.formatDuration(d.movingMs)));
        ((TextView) findViewById(R.id.tvElapsed)).setText(getString(R.string.summary_duration_value, RideViewData.formatDuration(d.elapsedMs)));
        ((TextView) findViewById(R.id.tvAvgMoving)).setText(getString(R.string.summary_speed_value, d.avgMovingKmh));
        ((TextView) findViewById(R.id.tvAvgElapsed)).setText(getString(R.string.summary_speed_value, d.avgSpeedKmh));
        ((TextView) findViewById(R.id.tvMax)).setText(getString(R.string.summary_speed_value, d.maxSpeedKmh));

        List<RideRepository.ChartPoint> points = repo.getChartPoints(id);
        List<Double> speed = new ArrayList<>(), battery = new ArrayList<>();
        List<Long> times = new ArrayList<>();
        for (RideRepository.ChartPoint p : points) {
            speed.add(p.speedKmh);
            battery.add((double) p.batteryPct);
            times.add(p.tMs);
        }
        ChartView chart = findViewById(R.id.chart);
        chart.setDual(speed, battery, times);
        List<Integer> batteryPct = new ArrayList<>();
        for (double b : battery) batteryPct.add((int) b);
        ((TextView) findViewById(R.id.tvChartSummary)).setText(
                com.example.c2monitor.domain.ChartAnnotations.summaryText(this, speed, batteryPct));

        track = findViewById(R.id.track);
        track.setTrack(points);
        replayInfo = findViewById(R.id.tvReplayInfo);
        // 回放信息每秒刷新：等宽字体 + 按最宽状态预留宽度，
        // 速度/电量位数变化时这一行不会抖动，也不会推动左侧标题。
        replayInfo.setTypeface(android.graphics.Typeface.MONOSPACE);
        float widest = Math.max(replayInfo.getPaint().measureText(
                        getString(R.string.replay_info, 88.8, 100)),
                replayInfo.getPaint().measureText(getString(R.string.replay_no_points)));
        replayInfo.setMinWidth((int) Math.ceil(widest));
        replayInfo.setGravity(android.view.Gravity.END);
        btnReplay = findViewById(R.id.btnReplay);
        btnSpeed = findViewById(R.id.btnReplaySpeed);
        btnReplay.setOnClickListener(v -> {
            if (playing) stopReplay();
            else startReplay();
        });
        btnSpeed.setOnClickListener(v -> {
            int i = 0;
            for (int k = 0; k < speeds.length; k++) if (speeds[k] == replaySpeed) i = k;
            float next = speeds[(i + 1) % speeds.length];
            if (playing) {
                long now = System.currentTimeMillis();
                replayAnchorElapsed = replayElapsedMs(now); // 先按旧倍速结算已播放进度
                replayAnchorMs = now;
                replayStartMs = now;
            }
            replaySpeed = next;
            btnSpeed.setText(getString(R.string.btn_replay_speed_fmt, replaySpeed));
        });

        findViewById(R.id.btnExportCsv).setOnClickListener(v -> RideExporter.exportCsv(this, repo, id));
        findViewById(R.id.btnExportGpx).setOnClickListener(v ->
                RideExporter.exportGpx(this, repo, id, d.startMs));
    }

    /** 与 MainActivity 同一套版本分级安全区：API 30+ 补 systemBars/刘海，更早版本走 fitsSystemWindows。 */
    private void applySafeAreaInsets() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) return;
        View root = findViewById(R.id.summaryScroll);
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

    /** 未知电量（-1）显示为“--”，不要伪装成 0%。 */
    private String replayInfoText(TrackReplay.Frame f) {
        if (f.batteryPct < 0) {
            return getString(R.string.replay_info_no_battery,
                    Double.isNaN(f.speedKmh) ? 0d : f.speedKmh);
        }
        return getString(R.string.replay_info, Double.isNaN(f.speedKmh) ? 0d : f.speedKmh, f.batteryPct);
    }

    /** 当前已播放的虚拟时长；倍速改变时通过重设锚点保持连续。 */
    long replayElapsedMs(long now) {
        return replayAnchorElapsed + (long) ((now - replayAnchorMs) * replaySpeed);
    }

    private void startReplay() {
        if (track == null || track.frameCount() < 2) {
            replayInfo.setText(R.string.replay_no_points);
            return;
        }
        playing = true;
        replayStartMs = System.currentTimeMillis();
        replayAnchorMs = replayStartMs;
        replayAnchorElapsed = 0;
        btnReplay.setText(R.string.btn_replay_pause);
        replayHandler.removeCallbacks(replayTick);
        replayHandler.post(replayTick);
    }

    private void stopReplay() {
        playing = false;
        replayHandler.removeCallbacks(replayTick);
        btnReplay.setText(R.string.btn_replay_restart);
        replayInfo.setText(R.string.replay_finished);
    }

    @Override
    protected void onPause() {
        // 只摘掉回调，保留进度与按钮文案：回到前台从原位继续，而不是从头重播。
        resumeAfterPause = playing;
        replayHandler.removeCallbacks(replayTick);
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (resumeAfterPause) {
            resumeAfterPause = false;
            if (playing) {
                // 重设时间锚点，暂停期间的时长不计入回放。
                replayAnchorMs = System.currentTimeMillis();
                replayHandler.removeCallbacks(replayTick);
                replayHandler.post(replayTick);
            }
        }
    }

    @Override
    protected void onDestroy() {
        replayHandler.removeCallbacks(replayTick);
        super.onDestroy();
    }
}
