package com.example.c2monitor;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.LinearLayout;

import com.example.c2monitor.data.RideRepository;
import com.example.c2monitor.service.RideRecorderService;
import com.example.c2monitor.ui.CsvWriter;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 三 Tab 壳：实时页通过广播接收服务遥测；历史页读取本地数据库。 */
public class MainActivity extends Activity {
    private FrameLayout tabContainer;
    private View liveView, historyView, statsView;
    private TextView tvStatus, tvBattery, tvSpeed, tvTrip, tvTime, tvExtra, tvGps, tvHistoryEmpty, tvStatsEmpty;
    private Button btnRecord;
    private RideRepository repo;
    private boolean recording = false;
    private boolean paused = false;
    private boolean deviceConnected = false;
    private long activeRideStartMs = 0;
    private final Handler timer = new Handler();
    private final Runnable timerTick = new Runnable() {
        @Override public void run() {
            if (recording && !paused && activeRideStartMs > 0) {
                long elapsed = System.currentTimeMillis() - activeRideStartMs;
                long mins = elapsed / 60000;
                tvTime.setText(String.format(Locale.US, "骑行时长\n%02d:%02d", mins / 60, mins % 60));
            }
            timer.postDelayed(this, 1000);
        }
    };

    private final BroadcastReceiver telemetry = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String event = intent.getStringExtra(RideRecorderService.EXTRA_EVENT);
            if (event == null) return;
            switch (event) {
                case RideRecorderService.EVENT_STATUS:
                    tvStatus.setText(intent.getStringExtra(RideRecorderService.EXTRA_STATUS));
                    break;
                case "log":
                    // 实时页不再展示 BLE 原始日志
                    break;
                case RideRecorderService.EVENT_CONNECTION:
                    deviceConnected = intent.getBooleanExtra(RideRecorderService.EXTRA_CONNECTED, false);
                    updateRecordButton();
                    break;
                case RideRecorderService.EVENT_STATE:
                    String s = intent.getStringExtra(RideRecorderService.EXTRA_STATE);
                    boolean wasRecording = recording;
                    recording = "RECORDING".equals(s) || "PAUSED".equals(s);
                    paused = "PAUSED".equals(s);
                    if (recording && !wasRecording) activeRideStartMs = System.currentTimeMillis();
                    if (!recording) activeRideStartMs = 0;
                    updateRecordButton();
                    break;
                case RideRecorderService.EVENT_FRAME:
                    int battery = intent.getIntExtra(RideRecorderService.EXTRA_BATTERY, -1);
                    double speed = intent.getDoubleExtra(RideRecorderService.EXTRA_SPEED, 0);
                    double trip = intent.getDoubleExtra(RideRecorderService.EXTRA_TRIP, 0);
                    long timeMs = intent.getLongExtra(RideRecorderService.EXTRA_TIME, 0);
                    int pulse = intent.getIntExtra(RideRecorderService.EXTRA_PULSE, -1);
                    double avg = intent.getDoubleExtra(RideRecorderService.EXTRA_AVG, 0);
                    if (battery >= 0) tvBattery.setText("电量\n" + battery + "%");
                    tvSpeed.setText("速度\n" + String.format(Locale.US, "%.1f", speed) + " km/h");
                    tvTrip.setText("本次里程\n" + String.format(Locale.US, "%.2f", trip) + " km");
                    long mins = timeMs / 60000;
                    tvTime.setText(String.format(Locale.US, "骑行时长\n%02d:%02d", mins / 60, mins % 60));
                    boolean gpsFix = intent.getBooleanExtra(RideRecorderService.EXTRA_GPS_FIX, false);
                    String gpsText;
                    if (!recording) gpsText = "GPS：未开始记录";
                    else if (gpsFix) gpsText = "GPS：已定位（可用于轨迹）";
                    else gpsText = "GPS：等待定位（无轨迹）";
                    tvGps.setText(gpsText);
                    tvExtra.setText("脉冲原始值：" + (pulse >= 0 ? pulse : "--")
                            + "  |  平均速度：" + String.format(Locale.US, "%.1f", avg) + " km/h");
                    break;
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        repo = new RideRepository(this);

        liveView = getLayoutInflater().inflate(R.layout.fragment_live, null);
        historyView = getLayoutInflater().inflate(R.layout.fragment_history, null);
        statsView = getLayoutInflater().inflate(R.layout.fragment_stats, null);
        tabContainer = findViewById(R.id.tabContainer);
        tabContainer.addView(liveView);

        Button tabLive = findViewById(R.id.tabLive);
        Button tabHistory = findViewById(R.id.tabHistory);
        Button tabStats = findViewById(R.id.tabStats);
        tabLive.setBackgroundColor(getColorCompat(R.color.brand_primary));
        tabLive.setTextColor(getColorCompat(R.color.surface));
        tabLive.setOnClickListener(v -> showTab(tabLive, liveView));
        tabHistory.setOnClickListener(v -> { refreshHistory(); showTab(tabHistory, historyView); });
        tabStats.setOnClickListener(v -> { refreshStats(); showTab(tabStats, statsView); });

        tvStatus = liveView.findViewById(R.id.tvStatus);
        tvBattery = liveView.findViewById(R.id.tvBattery);
        tvSpeed = liveView.findViewById(R.id.tvSpeed);
        tvTrip = liveView.findViewById(R.id.tvTrip);
        tvTime = liveView.findViewById(R.id.tvTime);
        tvExtra = liveView.findViewById(R.id.tvExtra);
        tvGps = liveView.findViewById(R.id.tvGps);
        historyView.findViewById(R.id.btnDemoRide).setOnClickListener(v -> generateDemoRide());
        tvHistoryEmpty = historyView.findViewById(R.id.tvHistoryEmpty);
        tvStatsEmpty = statsView.findViewById(R.id.tvStatsEmpty);
        btnRecord = liveView.findViewById(R.id.btnRecord);
        btnRecord.setOnClickListener(v -> onRecordClick());
        liveView.findViewById(R.id.btnFinish).setOnClickListener(v -> {
            if (recording) {
                startServiceAction(RideRecorderService.ACTION_FINISH);
                recording = false;
                paused = false;
                updateRecordButton();
            } else {
                toast("当前没有正在进行的骑行");
            }
        });
        liveView.findViewById(R.id.btnExport).setOnClickListener(v -> exportCurrentRideCsv());

        if (hasPerms()) startService();
        else requestPerms();
    }

    @Override
    protected void onResume() {
        super.onResume();
        registerReceiver(telemetry, new IntentFilter(RideRecorderService.ACTION_TELEMETRY));
        timer.post(timerTick);
    }

    @Override
    protected void onPause() {
        timer.removeCallbacks(timerTick);
        unregisterReceiver(telemetry);
        super.onPause();
    }

    private int getColorCompat(int id) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) return getColor(id);
        return getResources().getColor(id);
    }

    private void onRecordClick() {
        if (!recording) {
            if (!hasPerms()) { requestPerms(); return; }
            if (!deviceConnected) { toast("请先连接 C2 车辆后再开始记录"); return; }
            startServiceAction(RideRecorderService.ACTION_START);
            recording = true;
            updateRecordButton();
        } else if (paused) {
            startServiceAction(RideRecorderService.ACTION_START);
        } else {
            startServiceAction(RideRecorderService.ACTION_PAUSE);
        }
    }

    private void updateRecordButton() {
        if (!recording) btnRecord.setText(deviceConnected ? "开始记录" : "等待连接 C2…");
        else if (paused) btnRecord.setText("继续记录");
        else btnRecord.setText("暂停记录");
    }

    private void refreshHistory() {
        List<RideRepository.RideSummary> rides = repo.listRides();
        LinearLayout list = historyView.findViewById(R.id.historyList);
        list.removeAllViews();
        for (RideRepository.RideSummary r : rides) {
            final long id = r.id;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(0, 0, 0, 0);
            Button b = new Button(this);
            b.setText(String.format(Locale.US, "%s\n%.2f km · %d:%02d · %.1f km/h",
                    new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new java.util.Date(r.startMs)),
                    r.distanceM / 1000, (int) (r.elapsedMs / 60000), (int) (r.elapsedMs / 1000) % 60,
                    r.avgMovingKmh));
            b.setTextSize(13);
            LinearLayout.LayoutParams bParams = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            bParams.setMargins(0, 0, 8, 0);
            b.setLayoutParams(bParams);
            b.setOnClickListener(v -> {
                Intent i = new Intent(this, com.example.c2monitor.ui.RideSummaryActivity.class);
                i.putExtra("ride_id", id);
                startActivity(i);
            });
            Button del = new Button(this);
            del.setText("删除");
            del.setTextSize(12);
            del.setMinWidth(0);
            del.setMinimumWidth(0);
            LinearLayout.LayoutParams dParams = new LinearLayout.LayoutParams(
                    (int) (72 * getResources().getDisplayMetrics().density),
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            dParams.setMargins(0, 0, 0, 0);
            del.setLayoutParams(dParams);
            del.setOnClickListener(v -> {
                repo.deleteRide(id);
                toast("已删除该骑行记录");
                refreshHistory();
            });
            row.addView(b);
            row.addView(del);
            list.addView(row);
        }
        tvHistoryEmpty.setVisibility(rides.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void generateDemoRide() {
        if (recording) { toast("请先结束当前真实骑行，再生成示例"); return; }
        com.example.c2monitor.debug.DebugRide.Sample[] samples =
                com.example.c2monitor.debug.DebugRide.samples();
        long startMs = System.currentTimeMillis() - samples.length * 1000L;
        long endMs = startMs + samples.length * 1000L;
        double distKm = 0, max = 0, sum = 0;
        long movingMs = 0;
        for (int i = 0; i < samples.length; i++) {
            com.example.c2monitor.debug.DebugRide.Sample s = samples[i];
            long t = startMs + s.tMs;
            if (i > 0) {
                long dt = s.tMs - samples[i - 1].tMs;
                if (s.moving) distKm += com.example.c2monitor.domain.RideMath.distanceDeltaKm(s.speedKmh, dt);
            }
            if (s.moving) { movingMs += 1000; sum += s.speedKmh; }
            max = Math.max(max, s.speedKmh);
            repo.addSample(-1, t, s.speedKmh, "BLE", s.lat, s.lng, 10f, (float) (s.speedKmh / 3.6f),
                    s.batteryPct, s.pulseRaw, s.moving);
        }
        // addSample 用 -1 占位后修正 ride_id
        long id = repo.insertDebugRide(startMs, endMs, endMs - startMs, movingMs,
                distKm * 1000, "MIXED", sum / movingSamples(samples),
                distKm * 3_600_000.0 / movingMs, max);
        repo.attachSamplesToRide(-1, id);
        refreshHistory();
        toast("已生成示例骑行");
        Intent i = new Intent(this, com.example.c2monitor.ui.RideSummaryActivity.class);
        i.putExtra("ride_id", id);
        startActivity(i);
    }

    private int movingSamples(com.example.c2monitor.debug.DebugRide.Sample[] samples) {
        int n = 0;
        for (com.example.c2monitor.debug.DebugRide.Sample s : samples) if (s.moving) n++;
        return Math.max(1, n);
    }

    private void refreshStats() {
        List<RideRepository.RideSummary> rides = repo.listRides();
        ((TextView) statsView.findViewById(R.id.tvStatsTotal)).setText(
                String.format(Locale.US, "累计里程\n%.2f km", repo.totalDistanceM() / 1000));
        ((TextView) statsView.findViewById(R.id.tvStatsRides)).setText("骑行次数：" + rides.size());
        ((TextView) statsView.findViewById(R.id.tvStatsBest)).setText(String.format(Locale.US, "单次最长：%.2f km",
                repo.maxDistanceM() / 1000));
        tvStatsEmpty.setVisibility(rides.isEmpty() ? View.VISIBLE : View.GONE);
        com.example.c2monitor.ui.ChartView chart = statsView.findViewById(R.id.statsChart);
        java.util.List<Double> values = new java.util.ArrayList<>();
        java.util.List<RideRepository.RideSummary> chronological = new java.util.ArrayList<>(rides);
        java.util.Collections.reverse(chronological); // 时间正序，柱状图从左到右
        for (RideRepository.RideSummary r : chronological) values.add(r.distanceM / 1000);
        chart.setBars(values);
    }

    private boolean hasPerms() {
        boolean ok;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ok = checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
                    && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
                    && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        } else {
            ok = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ok = ok && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        }
        return ok;
    }

    private void requestPerms() {
        List<String> need = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            need.add(Manifest.permission.BLUETOOTH_SCAN);
            need.add(Manifest.permission.BLUETOOTH_CONNECT);
        }
        need.add(Manifest.permission.ACCESS_FINE_LOCATION);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            need.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        requestPermissions(need.toArray(new String[0]), 1);
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] grants) {
        super.onRequestPermissionsResult(req, perms, grants);
        if (req == 1) {
            if (hasPerms()) startService();
            else {
                tvStatus.setText("状态：权限未授予，请在系统设置中允许附近的设备、位置和通知");
                toast("权限未授予，无法扫描 BLE");
            }
        }
    }

    private void startService() {
        startService(new Intent(this, RideRecorderService.class));
    }

    private void startServiceAction(String action) {
        Intent i = new Intent(this, RideRecorderService.class);
        i.setAction(action);
        startService(i);
    }

    private void showTab(Button active, View view) {
        int inactive = getColorCompat(R.color.surface);
        int ink = getColorCompat(R.color.text_primary);
        Button[] tabs = {findViewById(R.id.tabLive), findViewById(R.id.tabHistory), findViewById(R.id.tabStats)};
        for (Button b : tabs) { b.setBackgroundColor(inactive); b.setTextColor(ink); }
        active.setBackgroundColor(getColorCompat(R.color.brand_primary));
        active.setTextColor(getColorCompat(R.color.surface));
        tabContainer.removeAllViews();
        tabContainer.addView(view);
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private void exportCurrentRideCsv() {
        long rideId = repo.getActiveRideId();
        if (rideId <= 0) { toast("当前没有可导出的骑行记录"); return; }
        List<RideRepository.CsvSample> samples = repo.getCsvSamples(rideId);
        if (samples.isEmpty()) { toast("本次骑行还没有采样数据"); return; }
        List<CsvWriter.Row> rows = new java.util.ArrayList<>();
        for (RideRepository.CsvSample s : samples)
            rows.add(new CsvWriter.Row(s.tMs, s.speedKmh, s.source, s.lat, s.lng,
                    s.batteryPct, s.pulseRaw, s.moving));
        String csv = CsvWriter.build(rows);
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("c2-ride-csv", csv));
            toast("本次骑行 CSV 已复制（" + rows.size() + " 行）");
        }
    }
}
