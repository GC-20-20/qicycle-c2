package com.example.c2monitor;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.AlphaAnimation;
import android.view.animation.Animation;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.LinearLayout;

import com.example.c2monitor.data.RideRepository;
import com.example.c2monitor.service.RideRecorderService;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 三 Tab 壳：实时页通过广播接收服务遥测；历史页读取本地数据库。 */
public class MainActivity extends Activity {
    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(com.example.c2monitor.ui.LocaleManager.attach(base));
    }

    private FrameLayout tabContainer;
    private View liveView, historyView, statsView;
    private TextView tvStatus, tvBattery, tvSpeed, tvTrip, tvTime, tvExtra, tvGps, tvHistoryEmpty, tvStatsEmpty;
    private Button btnRecord;
    private RideRepository repo;
    private boolean recording = false;
    private boolean paused = false;
    private boolean deviceConnected = false;
    private long activeRideStartMs = 0;
    private int currentTab = 0; // 0=Live 1=History 2=Stats
    private final Handler timer = new Handler();
    private GestureDetector swipeDetector;
    private final Runnable timerTick = new Runnable() {
        @Override public void run() {
            if (recording && !paused && activeRideStartMs > 0) {
                tvTime.setText(getString(R.string.live_time, getString(R.string.time_label),
                        com.example.c2monitor.ui.RideViewData.formatDuration(
                                System.currentTimeMillis() - activeRideStartMs)));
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
                    int pulse = intent.getIntExtra(RideRecorderService.EXTRA_PULSE, -1);
                    double avg = intent.getDoubleExtra(RideRecorderService.EXTRA_AVG, 0);
                    if (battery >= 0) tvBattery.setText(getString(R.string.live_battery, getString(R.string.battery_label), battery));
                    tvSpeed.setText(getString(R.string.live_speed, getString(R.string.speed_label), speed));
                    tvTrip.setText(getString(R.string.live_trip, getString(R.string.trip_label), trip));
                    long elapsedMs = intent.getLongExtra(RideRecorderService.EXTRA_ELAPSED, 0);
                    tvTime.setText(getString(R.string.live_time, getString(R.string.time_label),
                            com.example.c2monitor.ui.RideViewData.formatDuration(elapsedMs)));
                    // 前台恢复或自动开始后，用服务端时长校准本地计时起点。
                    if (recording && elapsedMs > 0) {
                        activeRideStartMs = System.currentTimeMillis() - elapsedMs;
                    }
                    boolean gpsReady = intent.getBooleanExtra(RideRecorderService.EXTRA_GPS_READY, false);
                    String gpsText;
                    if (gpsReady) {
                        double lat = intent.getDoubleExtra(RideRecorderService.EXTRA_GPS_LAT, 0);
                        double lng = intent.getDoubleExtra(RideRecorderService.EXTRA_GPS_LNG, 0);
                        float acc = intent.getFloatExtra(RideRecorderService.EXTRA_GPS_ACCURACY, -1f);
                        long age = intent.getLongExtra(RideRecorderService.EXTRA_GPS_AGE, -1L);
                        gpsText = com.example.c2monitor.domain.GpsStatus.displayFresh(MainActivity.this, lat, lng, acc, age);
                    } else gpsText = com.example.c2monitor.domain.GpsStatus.displayFresh(MainActivity.this, null, null, -1f, -1L);
                    tvGps.setText(gpsText);
                    tvExtra.setText(getString(R.string.live_extra_fmt, getString(R.string.label_pulse_raw),
                            (pulse >= 0 ? pulse : "--"), getString(R.string.label_avg_speed), avg));
                    break;
                case RideRecorderService.EVENT_SCAN_RESULTS:
                    showBindDialog(
                            intent.getStringArrayListExtra(RideRecorderService.EXTRA_SCAN_NAMES),
                            intent.getStringArrayListExtra(RideRecorderService.EXTRA_SCAN_ADDRESSES));
                    break;
                case RideRecorderService.EVENT_BOUND:
                    String boundAddr = intent.getStringExtra(RideRecorderService.EXTRA_BIND_ADDRESS);
                    if (boundAddr != null && !boundAddr.isEmpty()) dismissBindDialog();
                    break;
            }
        }
    };

    private android.app.AlertDialog bindDialog;
    private android.widget.ArrayAdapter<String> bindAdapter;
    private final java.util.List<String> bindRowNames = new java.util.ArrayList<>();
    private final java.util.List<String> bindRowAddresses = new java.util.ArrayList<>(); // null 表示占位行

    /** 创建常驻对话框（只创建一次，之后原地更新列表，扫描期间保持前台不闪烁）。 */
    private void ensureBindDialog() {
        if (bindDialog != null) return;
        bindAdapter = new android.widget.ArrayAdapter<>(this,
                android.R.layout.simple_list_item_1, new java.util.ArrayList<>());
        bindDialog = new android.app.AlertDialog.Builder(this)
                .setTitle(R.string.bind_title)
                .setAdapter(bindAdapter, (d, which) -> {
                    if (which < 0 || which >= bindRowAddresses.size()) return;
                    String addr = bindRowAddresses.get(which);
                    if (addr == null) return; // 占位行不可点
                    Intent bind = new Intent(this, RideRecorderService.class)
                            .setAction(RideRecorderService.ACTION_BIND)
                            .putExtra(RideRecorderService.EXTRA_BIND_ADDRESS, addr)
                            .putExtra(RideRecorderService.EXTRA_BIND_NAME, bindRowNames.get(which));
                    startService(bind);
                    // 保持对话框，改为“正在连接”占位，等待绑定结果。
                    setBindRows(java.util.Collections.singletonList(getString(R.string.bind_connecting_msg)),
                            java.util.Collections.singletonList((String) null));
                })
                .setPositiveButton(R.string.bind_rescan, (d, w) -> startServiceAction(RideRecorderService.ACTION_RESCAN_BIND))
                .setNegativeButton(R.string.bind_cancel, (d, w) -> cancelBind())
                .setOnCancelListener(d -> cancelBind())
                .setOnDismissListener(d -> { bindDialog = null; bindAdapter = null; })
                .create();
        bindDialog.setCanceledOnTouchOutside(false); // 扫描期间保持前台，点外部不关闭
        bindDialog.show();
    }

    /** 原地替换对话框列表内容。 */
    private void setBindRows(java.util.List<String> names, java.util.List<String> addresses) {
        bindRowNames.clear(); bindRowNames.addAll(names);
        bindRowAddresses.clear(); bindRowAddresses.addAll(addresses);
        if (bindAdapter != null) {
            bindAdapter.clear();
            for (String n : names) bindAdapter.add(n);
            bindAdapter.notifyDataSetChanged();
        }
    }

    /** 未绑定时展示候选车辆，用户点选后请求绑定；扫描中持续更新同一对话框。 */
    private void showBindDialog(java.util.ArrayList<String> names, java.util.ArrayList<String> addresses) {
        if (com.example.c2monitor.data.DeviceBinding.isBound(this)) { dismissBindDialog(); return; }
        // 用户已主动取消选择：忽略在途的扫描结果，直到显式重扫。
        if (com.example.c2monitor.data.DeviceBinding.isScanCancelled(this)) return;
        ensureBindDialog();
        boolean empty = names == null || addresses == null || names.isEmpty()
                || names.size() != addresses.size();
        if (empty) {
            setBindRows(java.util.Collections.singletonList(getString(R.string.bind_empty)),
                    java.util.Collections.singletonList((String) null));
            return;
        }
        java.util.List<String> rows = new java.util.ArrayList<>();
        for (int i = 0; i < names.size(); i++) rows.add(names.get(i) + "\n" + addresses.get(i));
        setBindRows(rows, addresses);
    }

    private void cancelBind() {
        startServiceAction(RideRecorderService.ACTION_STOP_BIND_SCAN);
        dismissBindDialog();
    }

    private void dismissBindDialog() {
        if (bindDialog != null) { try { bindDialog.dismiss(); } catch (Exception ignored) {} }
        bindDialog = null; bindAdapter = null;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        repo = new RideRepository(this);

        liveView = getLayoutInflater().inflate(R.layout.fragment_live, null);
        historyView = getLayoutInflater().inflate(R.layout.fragment_history, null);
        statsView = getLayoutInflater().inflate(R.layout.fragment_stats, null);
        tabContainer = findViewById(R.id.tabContainer);

        Button tabLive = findViewById(R.id.tabLive);
        Button tabHistory = findViewById(R.id.tabHistory);
        Button tabStats = findViewById(R.id.tabStats);
        tabLive.setOnClickListener(v -> selectTab(0));
        tabHistory.setOnClickListener(v -> selectTab(1));
        tabStats.setOnClickListener(v -> selectTab(2));

        swipeDetector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (e1 == null || e2 == null) return false;
                float dx = e2.getX() - e1.getX(), dy = e2.getY() - e1.getY();
                if (Math.abs(dx) < 80 || Math.abs(dx) < Math.abs(dy) * 1.5f) return false;
                if (dx < 0 && currentTab < 2) selectTab(currentTab + 1);   // 左滑：下一个
                else if (dx > 0 && currentTab > 0) selectTab(currentTab - 1); // 右滑：上一个
                else return false;
                return true;
            }
        });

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
                toast(getString(R.string.no_active_ride));
            }
        });

        findViewById(R.id.btnSettings).setOnClickListener(v ->
                startActivity(new Intent(this, com.example.c2monitor.ui.SettingsActivity.class)));

        // 统一走 showTab 完成首屏样式与视图挂载：避免激活项蓝底、其余项系统灰框的首帧不一致。
        showTab(currentTab, liveView);

        if (hasPerms()) startService();
        else requestPerms();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (swipeDetector != null) swipeDetector.onTouchEvent(ev);
        return super.dispatchTouchEvent(ev);
    }

    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter filter = new IntentFilter(RideRecorderService.ACTION_TELEMETRY);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(telemetry, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(telemetry, filter);
        }
        timer.post(timerTick);
        // 自动开始可能发生在本页不可见时，回来先向服务查询当前状态。
        // 只有权限齐全才允许启动服务，避免 Android 14 上前台服务缺权限崩溃。
        if (hasPerms()) startServiceAction(RideRecorderService.ACTION_QUERY_STATE);
        // 未绑定时立即给出“正在扫描”反馈，避免点“扫描绑定”后一段时间没有任何提示。
        showScanningDialogIfUnbound();
    }

    /** 未绑定且未取消时，立即显示常驻对话框并给出“正在扫描”占位；找到车后原地替换。 */
    private void showScanningDialogIfUnbound() {
        if (!hasPerms()) return; // 未授权时由权限引导流程处理，不弹扫描框
        if (com.example.c2monitor.data.DeviceBinding.isBound(this)) return;
        if (com.example.c2monitor.data.DeviceBinding.isScanCancelled(this)) return;
        ensureBindDialog();
        // 已有真实候选时不覆盖；否则显示扫描占位。
        boolean hasReal = false;
        for (String a : bindRowAddresses) if (a != null) { hasReal = true; break; }
        if (!hasReal) {
            setBindRows(java.util.Collections.singletonList(getString(R.string.bind_scanning_msg)),
                    java.util.Collections.singletonList((String) null));
        }
    }

    @Override
    protected void onPause() {
        timer.removeCallbacks(timerTick);
        unregisterReceiver(telemetry);
        dismissBindDialog(); // 离开页面时关闭候选对话框，避免窗口泄漏；回来时 QUERY_STATE 会重新触发
        super.onPause();
    }

    private int getColorCompat(int id) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) return getColor(id);
        return getResources().getColor(id);
    }

    private void onRecordClick() {
        if (!recording) {
            if (!hasPerms()) { requestPerms(); return; }
            if (!deviceConnected) { toast(getString(R.string.need_connect_to_record)); return; }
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
        String text;
        // 未连接也显示“开始记录”；点击时再提示先连接，不再让按钮长期显示等待状态。
        if (!recording) text = getString(R.string.btn_record);
        else if (paused) text = getString(R.string.btn_record_resume);
        else text = getString(R.string.btn_record_pause);
        if (!text.equals(btnRecord.getText().toString())) {
            btnRecord.setText(text);
            Animation pulse = new AlphaAnimation(0.55f, 1f);
            pulse.setDuration(220);
            btnRecord.startAnimation(pulse);
        }
    }

    private void refreshHistory() {
        List<RideRepository.RideSummary> rides = repo.listRides();
        LinearLayout list = historyView.findViewById(R.id.historyList);
        list.removeAllViews();
        for (RideRepository.RideSummary r : rides) {
            final long id = r.id;
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundResource(R.drawable.bg_card);

            LinearLayout top = new LinearLayout(this);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(android.view.Gravity.CENTER_VERTICAL);
            Button b = new Button(this);
            b.setText(String.format(Locale.US, "%s\n%.2f km · %s · %.1f km/h\n%s",
                    new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new java.util.Date(r.startMs)),
                    r.distanceM / 1000,
                    com.example.c2monitor.ui.RideViewData.formatDuration(r.elapsedMs),
                    r.avgMovingKmh,
                    com.example.c2monitor.ui.RideViewData.triggerLabel(this, r.origin, r.endReason)));
            b.setTextSize(13);
            LinearLayout.LayoutParams bParams = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            bParams.setMargins(0, 0, 8, 0);
            b.setLayoutParams(bParams);
            b.setOnClickListener(v -> {
                Intent i = new Intent(this, com.example.c2monitor.ui.RideSummaryActivity.class);
                i.putExtra("ride_id", id);
                startActivity(i);
            });
            top.addView(b);
            Button del = new Button(this);
            del.setText(R.string.delete);
            del.setTextSize(12);
            del.setMinWidth(0);
            del.setMinimumWidth(0);
            LinearLayout.LayoutParams dParams = new LinearLayout.LayoutParams(
                    (int) (72 * getResources().getDisplayMetrics().density),
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            del.setLayoutParams(dParams);
            del.setOnClickListener(v -> new android.app.AlertDialog.Builder(this)
                    .setTitle(R.string.delete_title)
                    .setMessage(R.string.delete_message)
                    .setPositiveButton(R.string.delete_positive, (dlg, w) -> {
                        repo.deleteRide(id);
                        toast(getString(R.string.deleted_toast));
                        refreshHistory();
                    })
                    .setNegativeButton(R.string.delete_cancel, null)
                    .show());
            top.addView(del);
            card.addView(top);

            LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cardParams.setMargins(0, 0, 0, (int) (8 * getResources().getDisplayMetrics().density));
            card.setLayoutParams(cardParams);
            list.addView(card);
        }
        tvHistoryEmpty.setVisibility(rides.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void generateDemoRide() {
        if (recording) { toast(getString(R.string.demo_need_finish)); return; }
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
                distKm * 3_600_000.0 / movingMs, max, "MANUAL", "MANUAL");
        repo.attachSamplesToRide(-1, id);
        refreshHistory();
        toast(getString(R.string.demo_created));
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
                getString(R.string.stats_total_fmt, repo.totalDistanceM() / 1000));
        ((TextView) statsView.findViewById(R.id.tvStatsRides)).setText(getString(R.string.stats_rides_fmt, rides.size()));
        ((TextView) statsView.findViewById(R.id.tvStatsBest)).setText(getString(R.string.stats_best_fmt, repo.maxDistanceM() / 1000));
        tvStatsEmpty.setVisibility(rides.isEmpty() ? View.VISIBLE : View.GONE);
        com.example.c2monitor.ui.ChartView chart = statsView.findViewById(R.id.statsChart);
        chart.setUnit("km");
        java.util.List<Double> values = new java.util.ArrayList<>();
        java.util.List<RideRepository.RideSummary> chronological = new java.util.ArrayList<>(rides);
        java.util.Collections.reverse(chronological); // 时间正序，柱状图从左到右
        java.util.List<String> labels = new java.util.ArrayList<>();
        for (RideRepository.RideSummary r : chronological) {
            values.add(r.distanceM / 1000);
            labels.add(new java.text.SimpleDateFormat("MM-dd", Locale.US).format(new java.util.Date(r.startMs)));
        }
        chart.setHorizontalBars(values, labels);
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
                tvStatus.setText(R.string.perm_denied_status);
                toast(getString(R.string.perm_denied_toast));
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

    private void selectTab(int index) {
        if (index == currentTab && tabContainer.getChildCount() > 0) return;
        if (index == 1) refreshHistory();
        else if (index == 2) refreshStats();
        currentTab = index;
        View[] views = {liveView, historyView, statsView};
        showTab(index, views[index]);
    }

    private void showTab(int index, View view) {
        Button[] tabs = {findViewById(R.id.tabLive), findViewById(R.id.tabHistory), findViewById(R.id.tabStats)};
        for (int i = 0; i < tabs.length; i++) {
            boolean active = i == index;
            tabs[i].setElevation(0f); // 去掉平台 Button 的默认投影，避免圆角底外出现方形阴影
            if (active) {
                tabs[i].setBackgroundResource(R.drawable.bg_tab_active);
                tabs[i].setTextColor(getColorCompat(R.color.surface));
            } else {
                tabs[i].setBackgroundColor(getColorCompat(R.color.surface));
                tabs[i].setTextColor(getColorCompat(R.color.text_primary));
            }
        }
        tabContainer.removeAllViews();
        tabContainer.addView(view);
        Animation fade = new AlphaAnimation(0f, 1f);
        fade.setDuration(180);
        view.startAnimation(fade);
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
