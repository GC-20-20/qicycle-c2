package com.example.c2monitor.ui;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

import com.example.c2monitor.R;
import com.example.c2monitor.data.RideRepository;

import java.util.Date;
import java.util.Locale;

/** 骑行总结：只展示保留口径（距离/双时间/双平均/最高速/曲线/轨迹示意）。 */
public class RideSummaryActivity extends Activity {
    private RideRepository repo;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ride_summary);
        repo = new RideRepository(this);
        long id = getIntent().getLongExtra("ride_id", -1);
        RideRepository.RideDetail d = repo.getRide(id);
        if (d == null) { finish(); return; }

        ((TextView) findViewById(R.id.tvDate)).setText(new Date(d.startMs).toLocaleString());
        ((TextView) findViewById(R.id.tvDistance)).setText(RideViewData.formatDistance(d.distanceM));
        ((TextView) findViewById(R.id.tvMoving)).setText("移动时长\n" + RideViewData.formatDuration(d.movingMs));
        ((TextView) findViewById(R.id.tvElapsed)).setText("经过时长\n" + RideViewData.formatDuration(d.elapsedMs));
        ((TextView) findViewById(R.id.tvAvgMoving)).setText(String.format(Locale.US, "移动均速\n%.1f km/h", d.avgMovingKmh));
        ((TextView) findViewById(R.id.tvAvgElapsed)).setText(String.format(Locale.US, "经过均速\n%.1f km/h", d.avgSpeedKmh));
        ((TextView) findViewById(R.id.tvMax)).setText(String.format(Locale.US, "最高速度：%.1f km/h  |  数据来源：%s", d.maxSpeedKmh, d.source));

        ChartView chart = findViewById(R.id.chart);
        chart.setValues(repo.getSpeeds(id));
        TrackSketchView track = findViewById(R.id.track);
        track.setTrack(repo.getTrack(id));

        findViewById(R.id.btnExportGpx).setOnClickListener(v -> {
            List<GpxWriter.Point> pts = new ArrayList<>();
            for (RideRepository.GpxTrackPoint p : repo.getTrackWithTime(id))
                pts.add(new GpxWriter.Point(p.lat, p.lng, p.tMs));
            String gpx = GpxWriter.build("C2 ride " + new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new java.util.Date(d.startMs)), pts);
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("c2-gpx", gpx));
                Toast.makeText(this, "GPX 已复制到剪贴板（" + pts.size() + " 点）", Toast.LENGTH_SHORT).show();
            }
        });
    }
}
