package com.example.c2monitor.ui;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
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
            if (f != null) replayInfo.setText(String.format(Locale.US,
                    "回放：速度 %.1f km/h ｜ 电量 %d%%", f.speedKmh, f.batteryPct));
            if (progress >= 1f) { stopReplay(); return; }
            replayHandler.postDelayed(this, 60);
        }
    };
    private TrackSketchView track;
    private TextView replayInfo;
    private Button btnReplay, btnSpeed;
    private boolean playing;
    private long replayStartMs;      // 当前时间锚点
    private long replayAnchorMs;     // 切换倍速时的播放时间锚点
    private long replayAnchorElapsed; // 切换倍速时已播放的虚拟时长
    private float replaySpeed = 1f;
    private final float[] speeds = {1f, 4f, 16f};

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ride_summary);
        repo = new RideRepository(this);
        final long id = getIntent().getLongExtra("ride_id", -1);
        final RideRepository.RideDetail d = repo.getRide(id);
        if (d == null) { finish(); return; }

        ((TextView) findViewById(R.id.tvDate)).setText(new Date(d.startMs).toLocaleString()
                + "\n" + RideViewData.triggerLabel(d.origin, d.endReason));
        ((TextView) findViewById(R.id.tvDistance)).setText(RideViewData.formatDistance(d.distanceM));
        ((TextView) findViewById(R.id.tvMoving)).setText("移动时长\n" + RideViewData.formatDuration(d.movingMs));
        ((TextView) findViewById(R.id.tvElapsed)).setText("记录时长\n" + RideViewData.formatDuration(d.elapsedMs));
        ((TextView) findViewById(R.id.tvAvgMoving)).setText(String.format(Locale.US, "移动均速\n%.1f km/h", d.avgMovingKmh));
        ((TextView) findViewById(R.id.tvAvgElapsed)).setText(String.format(Locale.US, "经过均速\n%.1f km/h", d.avgSpeedKmh));
        ((TextView) findViewById(R.id.tvMax)).setText(String.format(Locale.US, "最高速度：%.1f km/h  |  数据来源：%s", d.maxSpeedKmh, d.source));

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

        track = findViewById(R.id.track);
        track.setTrack(points);
        replayInfo = findViewById(R.id.tvReplayInfo);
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
            btnSpeed.setText(String.format(Locale.US, "倍速 %.0f×", replaySpeed));
        });

        findViewById(R.id.btnExportCsv).setOnClickListener(v -> RideExporter.exportCsv(this, repo, id));
        findViewById(R.id.btnExportGpx).setOnClickListener(v ->
                RideExporter.exportGpx(this, repo, id, d.startMs));
    }

    /** 当前已播放的虚拟时长；倍速改变时通过重设锚点保持连续。 */
    long replayElapsedMs(long now) {
        return replayAnchorElapsed + (long) ((now - replayAnchorMs) * replaySpeed);
    }

    private void startReplay() {
        if (track == null || track.frameCount() < 2) {
            replayInfo.setText("回放：无足够轨迹点");
            return;
        }
        playing = true;
        replayStartMs = System.currentTimeMillis();
        replayAnchorMs = replayStartMs;
        replayAnchorElapsed = 0;
        btnReplay.setText("暂停回放");
        replayHandler.removeCallbacks(replayTick);
        replayHandler.post(replayTick);
    }

    private void stopReplay() {
        playing = false;
        replayHandler.removeCallbacks(replayTick);
        btnReplay.setText("重新播放");
        replayInfo.setText("回放：已结束");
    }

    @Override
    protected void onDestroy() {
        replayHandler.removeCallbacks(replayTick);
        super.onDestroy();
    }
}
