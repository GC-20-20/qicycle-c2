package com.example.c2monitor;

import android.Manifest;
import android.annotation.SuppressLint;
import android.animation.ValueAnimator;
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
    private TextView tvStatus;
    private View tvStatusDot;
    private boolean statusBusy;
    private ValueAnimator statusPulse;
    private TextView tvBattery, tvSpeedValue, tvSpeedUnit, tvTrip, tvTime, tvExtra, tvGps, tvHistoryEmpty, tvStatsEmpty;
    private Button btnRecord, btnDebugStop, btnDebugSim, btnDemoRide;
    private View liveData, liveIdle, liveActions;
    private com.example.c2monitor.ui.ScanIndicatorView scanIndicator;
    private boolean liveDataShown = false;
    private boolean actionsShown = false;
    private boolean debugSimulating;
    private int debugSimTick;
    private double debugSimKm;
    private Runnable debugSimRunnable;
    private RideRepository repo;
    private boolean recording = false;
    private boolean paused = false;
    private boolean deviceConnected = false;
    private int currentTab = 0; // 0=Live 1=History 2=Stats
    private final Handler mainHandler = new Handler();
    private GestureDetector swipeDetector;
    /**
     * 兜底计时：服务在“记录中断连”时不再广播帧，时长会冻住。
     * 只在记录中且超过 2 秒没收到帧时，用本地起点补算，避免计时停摆。
     */
    private final Handler fallbackTimer = new Handler();
    private long lastFrameAtMs;
    private long fallbackStartMs;
    private final Runnable fallbackTick = new Runnable() {
        @Override public void run() {
            // 先续上下一次，再判断是否还需要补算：否则未记录时启动的这一次会直接断链，
            // 之后真正进入记录也没有兜底计时。
            fallbackTimer.postDelayed(this, 1000);
            if (!recording) return;
            long now = System.currentTimeMillis();
            if (now - lastFrameAtMs > 2000 && fallbackStartMs > 0) {
                tvTime.setText(com.example.c2monitor.ui.RideViewData.formatDuration(now - fallbackStartMs));
            }
        }
    };
    private final BroadcastReceiver telemetry = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String event = intent.getStringExtra(RideRecorderService.EXTRA_EVENT);
            if (event == null) return;
            switch (event) {
                case RideRecorderService.EVENT_STATUS:
                    // 模拟期间保留模拟状态，避免真实服务的“未连接”把画面切回去。
                    if (debugSimulating) break;
                    String statusText = intent.getStringExtra(RideRecorderService.EXTRA_STATUS);
                    tvStatus.setText(statusText);
                    boolean transientState = isTransientStatus(statusText);
                    setStatusBusy(transientState);
                    if (scanIndicator != null) scanIndicator.setScanning(transientState);
                    break;
                case "log":
                    // 实时页不再展示 BLE 原始日志
                    break;
                case RideRecorderService.EVENT_CONNECTION:
                    if (debugSimulating) break;
                    deviceConnected = intent.getBooleanExtra(RideRecorderService.EXTRA_CONNECTED, false);
                    updateRecordButton();
                    refreshLiveData();
                    break;
                case RideRecorderService.EVENT_STATE:
                    if (debugSimulating) break;
                    String s = intent.getStringExtra(RideRecorderService.EXTRA_STATE);
                    boolean wasRecording = recording;
                    recording = "RECORDING".equals(s) || "PAUSED".equals(s);
                    paused = "PAUSED".equals(s);
                    if (recording && !wasRecording) fallbackStartMs = 0; // 等第一帧校准
                    if (!recording) fallbackStartMs = 0;
                    // 结束（手动或自动）落库后给一句确认：实时页不再显示原始日志，否则用户看不到任何反馈。
                    if (wasRecording && !recording) toast(getString(R.string.ride_saved));
                    updateRecordButton();
                    refreshLiveData();
                    break;
                case RideRecorderService.EVENT_FRAME:
                    if (debugSimulating) break;
                    int battery = intent.getIntExtra(RideRecorderService.EXTRA_BATTERY, -1);
                    double speed = intent.getDoubleExtra(RideRecorderService.EXTRA_SPEED, 0);
                    double trip = intent.getDoubleExtra(RideRecorderService.EXTRA_TRIP, 0);
                    int pulse = intent.getIntExtra(RideRecorderService.EXTRA_PULSE, -1);
                    double avg = intent.getDoubleExtra(RideRecorderService.EXTRA_AVG, 0);
                    if (battery >= 0) {
                        // 没有读数时整块留空，不显示 "--"；拿到首个有效值后淡入，
                        // 之后持续显示，短暂断连也不会闪没。
                        tvBattery.setText(getString(R.string.battery_pct, battery));
                        if (tvBattery.getVisibility() != View.VISIBLE) {
                            tvBattery.setAlpha(0f);
                            tvBattery.setVisibility(View.VISIBLE);
                            tvBattery.animate().alpha(1f)
                                    .setDuration(getResources().getInteger(R.integer.motion_fast))
                                    .start();
                        }
                    }
                    setSpeedText(com.example.c2monitor.ui.RideViewData.formatSpeedValue(speed));
                    tvTrip.setText(String.format(Locale.US, "%.2f km", trip));
                    long elapsedMs = intent.getLongExtra(RideRecorderService.EXTRA_ELAPSED, 0);
                    tvTime.setText(com.example.c2monitor.ui.RideViewData.formatDuration(elapsedMs));
                    // 记录帧到达时同步兜底起点，掉线后本地继续计时。
                    lastFrameAtMs = System.currentTimeMillis();
                    fallbackStartMs = lastFrameAtMs - elapsedMs;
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
                            (pulse >= 0 ? String.valueOf(pulse) : "--"),
                            getString(R.string.label_avg_speed), avg));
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
        applySafeAreaInsets();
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
        tvStatusDot = liveView.findViewById(R.id.tvStatusDot);
        tvBattery = liveView.findViewById(R.id.tvBattery);
        tvBattery.setMinWidth((int) Math.ceil(tvBattery.getPaint().measureText(
                getString(R.string.battery_pct, 100))));
        tvSpeedValue = liveView.findViewById(R.id.tvSpeedValue);
        tvSpeedUnit = liveView.findViewById(R.id.tvSpeedUnit);
        // 数值按最宽值预留宽度（等宽数字），单位紧贴数字；窄屏或大字号时由 fitSpeedText 收敛字号。
        View speedRow = (View) tvSpeedValue.getParent();
        speedRow.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            // 只在行宽变化时重算，避免改字号引发的二次布局反复触发。
            if (r - l != or - ol) fitSpeedText();
        });
        tvTrip = liveView.findViewById(R.id.tvTrip);
        tvTrip.setMinWidth((int) Math.ceil(tvTrip.getPaint().measureText("888.88 km")));
        tvTime = liveView.findViewById(R.id.tvTime);
        tvExtra = liveView.findViewById(R.id.tvExtra);
        tvGps = liveView.findViewById(R.id.tvGps);
        btnDemoRide = historyView.findViewById(R.id.btnDemoRide);
        btnDemoRide.setOnClickListener(v -> generateDemoRide());
        tvHistoryEmpty = historyView.findViewById(R.id.tvHistoryEmpty);
        tvStatsEmpty = statsView.findViewById(R.id.tvStatsEmpty);
        liveData = liveView.findViewById(R.id.liveData);
        liveIdle = liveView.findViewById(R.id.liveIdle);
        liveActions = liveView.findViewById(R.id.liveActions);
        scanIndicator = liveView.findViewById(R.id.scanIndicator);
        btnDebugSim = liveView.findViewById(R.id.btnDebugSim);
        btnDebugSim.setOnClickListener(v -> startDebugSimulation());
        btnDebugStop = liveView.findViewById(R.id.btnDebugStop);
        btnDebugStop.setOnClickListener(v -> stopDebugSimulation());
        btnRecord = liveView.findViewById(R.id.btnRecord);
        btnRecord.setOnClickListener(v -> onRecordClick());
        liveView.findViewById(R.id.btnFinish).setOnClickListener(v -> {
            if (recording) {
                startServiceAction(RideRecorderService.ACTION_FINISH);
                // The service remains the source of truth; QUERY_STATE reconciles this action.
            } else {
                toast(getString(R.string.no_active_ride));
            }
        });

        findViewById(R.id.btnSettings).setOnClickListener(v -> {
            startActivity(new Intent(this, com.example.c2monitor.ui.SettingsActivity.class));
            overridePendingTransition(R.anim.activity_fade_in, R.anim.activity_fade_out);
        });

        applyDebugVisibility();

        // 统一走 showTab 完成首屏样式与视图挂载：避免激活项蓝底、其余项系统灰框的首帧不一致。
        showTab(currentTab, liveView);
        // 首帧就按“无设备/无记录”呈现空态，不等第一次状态广播。
        refreshLiveData();

        if (hasPerms()) startService();
        else requestPerms();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (swipeDetector != null) swipeDetector.onTouchEvent(ev);
        return super.dispatchTouchEvent(ev);
    }

    @Override
    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    protected void onResume() {
        super.onResume();
        applyDebugVisibility();
        fallbackTimer.post(fallbackTick);
        IntentFilter filter = new IntentFilter(RideRecorderService.ACTION_TELEMETRY);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(telemetry, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            // API 33 以下没有 flag 重载；广播已由发送方用 setPackage 限定到本应用。
            registerReceiver(telemetry, filter);
        }
        // 自动开始可能发生在本页不可见时，回来先向服务查询当前状态。
        // 只有权限齐全才允许启动服务，避免 Android 14 上前台服务缺权限崩溃。
        if (hasPerms()) startServiceAction(RideRecorderService.ACTION_QUERY_STATE);
        // 未绑定时立即给出“正在扫描”反馈，避免点“扫描绑定”后一段时间没有任何提示。
        showScanningDialogIfUnbound();
        // 回到前台时恢复模拟数据，避免切后台后停在半截。
        if (debugSimulating && debugSimRunnable != null) mainHandler.post(debugSimRunnable);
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
        fallbackTimer.removeCallbacks(fallbackTick);
        stopStatusPulse();
        if (debugSimRunnable != null) mainHandler.removeCallbacks(debugSimRunnable);
        unregisterReceiver(telemetry);
        dismissBindDialog(); // 离开页面时关闭候选对话框，避免窗口泄漏；回来时 QUERY_STATE 会重新触发
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        fallbackTimer.removeCallbacks(fallbackTick);
        stopStatusPulse();
        debugSimulating = false;
        if (debugSimRunnable != null) mainHandler.removeCallbacks(debugSimRunnable);
        super.onDestroy();
    }

    private int getColorCompat(int id) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) return getColor(id);
        return getResources().getColor(id);
    }

    /** API 30+ applies real WindowInsets; older versions retain the validated fitsSystemWindows path. */
    private void applySafeAreaInsets() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return;
        findViewById(R.id.mainRoot).setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets bars = insets.getInsets(android.view.WindowInsets.Type.systemBars()
                    | android.view.WindowInsets.Type.displayCutout());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        findViewById(R.id.mainRoot).requestApplyInsets();
    }

    private void onRecordClick() {
        if (!recording) {
            if (!hasPerms()) { requestPerms(); return; }
            if (!deviceConnected) { toast(getString(R.string.need_connect_to_record)); return; }
            startServiceAction(RideRecorderService.ACTION_START);
        } else if (paused) {
            startServiceAction(RideRecorderService.ACTION_START);
        } else {
            startServiceAction(RideRecorderService.ACTION_PAUSE);
        }
        startServiceAction(RideRecorderService.ACTION_QUERY_STATE);
    }

    /**
     * 调试总开关：关闭时隐藏全部调试入口；若此时正在模拟，立即停掉。
     * 设置页在 MainActivity 之外，返回前台时通过 onResume 重新应用。
     */
    private void applyDebugVisibility() {
        boolean enabled = com.example.c2monitor.debug.DebugSettings.isEnabled(this);
        btnDebugSim.setVisibility(enabled ? View.VISIBLE : View.GONE);
        btnDemoRide.setVisibility(enabled ? View.VISIBLE : View.GONE);
        if (!enabled) {
            if (debugSimulating) stopDebugSimulation();
            btnDebugStop.setVisibility(View.GONE);
        }
    }

    private void stopDebugSimulation() {
        if (!debugSimulating) return;
        debugSimulating = false;
        scanIndicator.setScanning(false);
        if (debugSimRunnable != null) mainHandler.removeCallbacks(debugSimRunnable);
        btnDebugStop.setVisibility(View.GONE);
        // 真实设备可能已连接/记录：恢复成真实状态，而不是一律显示“未连接”。
        // 文案与圆点用同一个判据，避免“已连接 + 灰点”这种自相矛盾的组合。
        boolean live = recording || deviceConnected;
        tvStatus.setText(live ? R.string.status_connected : R.string.status_disconnected);
        tvStatusDot.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                getColorCompat(live ? R.color.brand_primary : R.color.text_disabled)));
        if (!deviceConnected) tvBattery.setVisibility(View.INVISIBLE);
        // 让服务重新广播一次真实状态，覆盖模拟期间被屏蔽的更新。
        if (hasPerms()) startServiceAction(RideRecorderService.ACTION_QUERY_STATE);
        debugSimKm = 0;
        debugSimTick = 0;
        refreshLiveData();
        toast(getString(R.string.debug_sim_stopped));
    }

    /**
     * 有骑行数据才显示数据区：记录中（含掉线）或已连接时显示，
     * 否则整块淡出，换成空态提示，避免把 0.0 / 00:00:00 当成真实数据。
     */
    private void refreshLiveData() {
        boolean show = recording || deviceConnected || debugSimulating;
        // 没有可执行动作时整组按钮隐藏：未连接又未记录，开始/结束都没有意义。
        boolean actions = recording || deviceConnected || debugSimulating;
        if (actions != actionsShown) {
            actionsShown = actions;
            liveActions.animate().cancel();
            if (actions) liveActions.setVisibility(View.VISIBLE);
            liveActions.animate().alpha(actions ? 1f : 0f)
                    .setDuration(getResources().getInteger(R.integer.motion_fast))
                    .withEndAction(() -> {
                        if (!actionsShown) liveActions.setVisibility(View.GONE);
                    })
                    .start();
        }
        if (show == liveDataShown) return;
        liveDataShown = show;
        View in = show ? liveData : liveIdle;
        View out = show ? liveIdle : liveData;
        int fast = getResources().getInteger(R.integer.motion_fast);
        // startDelay 会残留在 ViewPropertyAnimator 单例上，显式清零，
        // 否则之后的淡出每次都要先静止 200ms。
        out.animate().cancel();
        out.animate().setStartDelay(0).alpha(0f).setDuration(fast)
                .withEndAction(() -> out.setVisibility(View.GONE)).start();
        in.setAlpha(0f);
        in.setVisibility(View.VISIBLE);
        in.animate().cancel();
        in.animate().alpha(1f).setDuration(fast).setStartDelay(fast).start();
    }

    /** 调试用模拟数据：车不在身边时也能看到数据区与动效，不写入数据库。 */
    private void startDebugSimulation() {
        if (!com.example.c2monitor.debug.DebugSettings.isEnabled(this)) return;
        if (debugSimulating) { toast(getString(R.string.debug_sim_running)); return; }
        debugSimulating = true;
        scanIndicator.setScanning(true);
        btnDebugStop.setVisibility(View.VISIBLE);
        // 模拟时状态卡也切到“已连接”的视觉，避免数据区和“未连接”并存。
        tvStatus.setText(R.string.debug_sim_status);
        setStatusBusy(false);
        tvStatusDot.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                getColorCompat(R.color.brand_primary)));
        refreshLiveData();
        debugSimTick = 0;
        debugSimRunnable = () -> {
            if (!debugSimulating) return;
            double speed = 12 + 6 * Math.sin(debugSimTick / 6.0) + 1.2 * Math.sin(debugSimTick / 1.7);
            speed = Math.max(0, speed);
            debugSimKm += speed / 3600.0; // 每秒一个采样
            debugSimTick++;
            setSpeedText(com.example.c2monitor.ui.RideViewData.formatSpeedValue(speed));
            tvTrip.setText(String.format(Locale.US, "%.2f km", debugSimKm));
            tvTime.setText(com.example.c2monitor.ui.RideViewData.formatDuration(debugSimTick * 1000L));
            int bat = Math.max(5, 86 - debugSimTick / 90);
            tvBattery.setText(getString(R.string.battery_pct, bat));
            if (tvBattery.getVisibility() != View.VISIBLE) {
                tvBattery.setAlpha(0f);
                tvBattery.setVisibility(View.VISIBLE);
                tvBattery.animate().alpha(1f)
                        .setDuration(getResources().getInteger(R.integer.motion_fast)).start();
            }
            tvGps.setText(getString(R.string.debug_sim_gps));
            tvExtra.setText(getString(R.string.live_extra_fmt, getString(R.string.label_pulse_raw),
                    "78", getString(R.string.label_avg_speed), 13.4));
            mainHandler.postDelayed(debugSimRunnable, 1000);
        };
        toast(getString(R.string.debug_sim_started));
        mainHandler.post(debugSimRunnable);
    }

    /**
     * 连接中/扫描中/重连中这类过渡状态让状态点轻微呼吸，
     * 已连接、记录中保持常亮，避免骑行中一直闪动分散注意力。
     */
    private void setStatusBusy(boolean busy) {
        if (busy == statusBusy) return;
        statusBusy = busy;
        if (statusPulse != null) { statusPulse.cancel(); statusPulse = null; }
        tvStatusDot.setAlpha(1f);
        if (!busy) return;
        // 最低只淡到 0.55：0.35 时品牌绿在白卡上对比不足 2:1，户外几乎看不见；
        // 0.55 仍能看出呼吸，同时保住状态点作为唯一常驻连接提示的可辨识度。
        statusPulse = ValueAnimator.ofFloat(1f, 0.55f, 1f);
        statusPulse.setDuration(1300);
        statusPulse.setRepeatCount(ValueAnimator.INFINITE);
        statusPulse.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
        statusPulse.addUpdateListener(a -> tvStatusDot.setAlpha((float) a.getAnimatedValue()));
        statusPulse.start();
    }

    private void stopStatusPulse() {
        if (statusPulse != null) { statusPulse.cancel(); statusPulse = null; }
        tvStatusDot.setAlpha(1f);
        // 必须清标志：否则回前台后新的过渡态会因 busy == statusBusy 直接返回，
        // 圆点再也不呼吸（QUERY_STATE 不重发 STATUS，没人能纠正）。
        statusBusy = false;
    }

    /** 过渡态判定只看已有文案，避免为状态机新增事件通道。 */
    private boolean isTransientStatus(String text) {
        if (text == null) return false;
        return text.equals(getString(R.string.st_connecting))
                || text.equals(getString(R.string.st_scanning))
                || text.equals(getString(R.string.st_bind_scanning))
                || text.equals(getString(R.string.st_rescan))
                || text.equals(getString(R.string.st_disconnected))
                || text.startsWith(getString(R.string.st_reconnecting_short));
    }

    /** 实时速度允许的字号阶梯：72 → 64 → 56 sp，与设计规范登记的一致，不再往下缩。 */
    private static final float[] SPEED_STEPS_SP = {72f, 64f, 56f};

    /**
     * 速度数字按可用宽度沿登记阶梯收敛字号。
     * 布局里的 autoSizeTextType 只有 API 26+ 生效，minSdk 23 上会静默失效，
     * 所以窄屏和大字号统一由这里兜底，避免数字把单位挤出屏幕。
     */
    private void fitSpeedText() {
        if (tvSpeedValue == null || tvSpeedUnit == null) return;
        View row = (View) tvSpeedValue.getParent();
        int avail;
        if (row != null && row.getWidth() > 0) {
            avail = row.getWidth() - row.getPaddingStart() - row.getPaddingEnd();
        } else {
            avail = getResources().getDisplayMetrics().widthPixels
                    - 2 * getResources().getDimensionPixelSize(R.dimen.space_4);
        }
        if (avail <= 0) return;
        int unitW = tvSpeedUnit.getMeasuredWidth();
        if (unitW <= 0) unitW = (int) Math.ceil(tvSpeedUnit.getPaint().measureText(getString(R.string.unit_kmh)));
        avail -= unitW + getResources().getDimensionPixelSize(R.dimen.space_2);
        if (avail <= 0) return;
        float sp = SPEED_STEPS_SP[SPEED_STEPS_SP.length - 1];
        for (float candidate : SPEED_STEPS_SP) {
            tvSpeedValue.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, candidate);
            if (tvSpeedValue.getPaint().measureText("888.8") <= avail) { sp = candidate; break; }
        }
        tvSpeedValue.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, sp);
        // values-v28 里写死的 76sp 行高按同一比例收缩，否则小字号会顶出一段空白。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            tvSpeedValue.setLineHeight(Math.round(sp * 76f / 72f
                    * getResources().getDisplayMetrics().scaledDensity));
        }
        // 按当前字号预留最宽数值的宽度，数字变化时行宽不变。
        tvSpeedValue.setMinWidth((int) Math.ceil(tvSpeedValue.getPaint().measureText("888.8")));
    }

    /** 速度数值变化时做一次短促淡入；值没变不触发，避免每秒闪一下。 */
    private void setSpeedText(String text) {
        if (text.equals(tvSpeedValue.getText().toString())) return;
        tvSpeedValue.setText(text);
        tvSpeedValue.animate().cancel();
        tvSpeedValue.setAlpha(0.55f);
        tvSpeedValue.animate().alpha(1f).setDuration(getResources().getInteger(R.integer.motion_fast))
                .setInterpolator(new android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f))
                .start();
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
            pulse.setDuration(getResources().getInteger(R.integer.motion_standard));
            pulse.setInterpolator(new android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f));
            btnRecord.startAnimation(pulse);
        }
        int dotColor;
        if (recording && !paused) dotColor = R.color.state_recording;
        else if (recording && paused) dotColor = R.color.state_warning;
        else dotColor = deviceConnected ? R.color.brand_primary : R.color.text_disabled;
        tvStatusDot.setBackgroundTintList(android.content.res.ColorStateList.valueOf(getColorCompat(dotColor)));
    }

    private void refreshHistory() {
        List<RideRepository.RideSummary> rides = repo.listRides();
        LinearLayout list = historyView.findViewById(R.id.historyList);
        list.removeAllViews();
        for (RideRepository.RideSummary r : rides) {
            final long id = r.id;
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(android.view.Gravity.CENTER_VERTICAL);
            card.setBackgroundResource(R.drawable.bg_list_item);

            String distance = String.format(Locale.US, "%.2f km", r.distanceM / 1000);
            String duration = com.example.c2monitor.ui.RideViewData.formatDuration(r.elapsedMs);
            String avg = String.format(Locale.US, "%.1f km/h", r.avgMovingKmh);
            // 日期为主、时间为辅：列表里先看到哪天骑的，再看具体时刻。
            String date = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US)
                    .format(new java.util.Date(r.startMs));
            String time = new java.text.SimpleDateFormat("HH:mm", Locale.US)
                    .format(new java.util.Date(r.startMs));

            // 左右分栏：左边里程（主）+ 日期（次），右边时长、均速右对齐。
            // 里程占视觉重心，右栏把空白收掉，读起来是一条清晰的“主-辅”结构。
            LinearLayout info = new LinearLayout(this);
            info.setOrientation(LinearLayout.HORIZONTAL);
            info.setGravity(android.view.Gravity.BOTTOM);

            LinearLayout left = new LinearLayout(this);
            left.setOrientation(LinearLayout.VERTICAL);
            left.setGravity(android.view.Gravity.START);

            TextView tvDistance = new TextView(this);
            tvDistance.setText(distance);
            tvDistance.setTextAppearance(R.style.TextAppearance_C2Monitor_DataLarge);
            tvDistance.setTextColor(getColorCompat(R.color.text_primary));
            tvDistance.setSingleLine(true);
            // 里程是左栏主信息：窄屏或大字号时沿 28→20sp 收敛，不省略成 “…”。
            // autoSizeTextType 只有 API 26+，旧版本退到设计规范的小屏档 24sp。
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                tvDistance.setAutoSizeTextTypeUniformWithConfiguration(
                        20, 28, 2, android.util.TypedValue.COMPLEX_UNIT_SP);
            } else {
                tvDistance.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 24f);
            }
            left.addView(tvDistance);

            TextView tvDate = new TextView(this);
            tvDate.setText(date);
            tvDate.setTextAppearance(R.style.TextAppearance_C2Monitor_BodyCompact);
            tvDate.setTextColor(getColorCompat(R.color.text_primary));
            tvDate.setSingleLine(true);
            tvDate.setPadding(0, (int) (3 * getResources().getDisplayMetrics().density), 0, 0);
            left.addView(tvDate);

            TextView tvTime = new TextView(this);
            tvTime.setText(time);
            tvTime.setTextAppearance(R.style.TextAppearance_C2Monitor_Caption);
            tvTime.setSingleLine(true);
            left.addView(tvTime);

            LinearLayout.LayoutParams leftParams = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            left.setLayoutParams(leftParams);
            info.addView(left);

            LinearLayout right = new LinearLayout(this);
            right.setOrientation(LinearLayout.VERTICAL);
            right.setGravity(android.view.Gravity.END);

            TextView tvDuration = new TextView(this);
            tvDuration.setText(duration);
            tvDuration.setTextAppearance(R.style.TextAppearance_C2Monitor_BodyCompact);
            tvDuration.setSingleLine(true);
            tvDuration.setEllipsize(android.text.TextUtils.TruncateAt.END);
            right.addView(tvDuration);

            TextView tvAvg = new TextView(this);
            tvAvg.setText(avg);
            tvAvg.setTextAppearance(R.style.TextAppearance_C2Monitor_BodyCompact);
            tvAvg.setSingleLine(true);
            tvAvg.setEllipsize(android.text.TextUtils.TruncateAt.END);
            tvAvg.setPadding(0, (int) (2 * getResources().getDisplayMetrics().density), 0, 0);
            right.addView(tvAvg);

            LinearLayout.LayoutParams rightParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            // 右栏底部对齐左栏的日期行基线，而不是整体居中。
            int rightBottom = (int) (2 * getResources().getDisplayMetrics().density);
            rightParams.setMargins(0, 0, 0, rightBottom);
            right.setLayoutParams(rightParams);
            info.addView(right);

            LinearLayout.LayoutParams iParams = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            iParams.setMargins(0, 0, 8, 0);
            info.setLayoutParams(iParams);
            card.setClickable(true);
            card.setFocusable(true);
            card.setOnClickListener(v -> {
                Intent i = new Intent(this, com.example.c2monitor.ui.RideSummaryActivity.class);
                i.putExtra("ride_id", id);
                startActivity(i);
                overridePendingTransition(R.anim.activity_fade_in, R.anim.activity_fade_out);
            });
            card.addView(info);
            Button del = new Button(this);
            del.setText(R.string.delete);
            del.setTextSize(12);
            del.setBackgroundResource(R.drawable.bg_button_text);
            del.setTextColor(getColorCompat(R.color.state_danger));
            del.setMinWidth(0);
            del.setMinimumWidth(0);
            del.setMinHeight((int) (48 * getResources().getDisplayMetrics().density));
            del.setAllCaps(false);
            del.setContentDescription(getString(R.string.delete) + " " + distance);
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
            card.addView(del);

            int cardPad = (int) (14 * getResources().getDisplayMetrics().density);
            card.setPadding(cardPad, cardPad, (int) (6 * getResources().getDisplayMetrics().density), cardPad);
            LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cardParams.setMargins(0, 0, 0, (int) (12 * getResources().getDisplayMetrics().density));
            card.setContentDescription(distance + ", " + duration + ", " + avg + ", " + date + " " + time);
            // 卡片已有一句完整的朗读文案，内部文字不再单独聚焦，避免 TalkBack 连读两遍；
            // 删除按钮仍保持可聚焦，是独立操作。
            info.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            card.setLayoutParams(cardParams);
            list.addView(card);
        }
        tvHistoryEmpty.setVisibility(rides.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void generateDemoRide() {
        if (!com.example.c2monitor.debug.DebugSettings.isEnabled(this)) return;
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
        overridePendingTransition(R.anim.activity_fade_in, R.anim.activity_fade_out);
    }

    private int movingSamples(com.example.c2monitor.debug.DebugRide.Sample[] samples) {
        int n = 0;
        for (com.example.c2monitor.debug.DebugRide.Sample s : samples) if (s.moving) n++;
        return Math.max(1, n);
    }

    private void refreshStats() {
        List<RideRepository.RideSummary> rides = repo.listRides();
        TextView total = statsView.findViewById(R.id.tvStatsTotal);
        TextView count = statsView.findViewById(R.id.tvStatsRides);
        TextView best = statsView.findViewById(R.id.tvStatsBest);
        total.setText(getString(R.string.stats_total_fmt, repo.totalDistanceM() / 1000));
        count.setText(getString(R.string.stats_rides_fmt, rides.size()));
        best.setText(getString(R.string.stats_best_fmt, repo.maxDistanceM() / 1000));
        // 三个指标依次淡入，和柱状图的逐条生长同一个节奏。
        TextView[] cards = {total, count, best};
        int fast = getResources().getInteger(R.integer.motion_fast);
        for (int i = 0; i < cards.length; i++) {
            cards[i].animate().cancel();
            cards[i].setAlpha(0.4f);
            cards[i].animate().alpha(1f).setStartDelay(i * 60L).setDuration(fast)
                    .setInterpolator(new android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f))
                    .start();
        }
        tvStatsEmpty.setVisibility(rides.isEmpty() ? View.VISIBLE : View.GONE);
        com.example.c2monitor.ui.ChartView chart = statsView.findViewById(R.id.statsChart);
        chart.setUnit("km");
        java.util.List<RideRepository.RideSummary> chronological = new java.util.ArrayList<>(rides);
        java.util.Collections.reverse(chronological); // 时间正序，柱状图从上到下
        ((TextView) statsView.findViewById(R.id.tvStatsChartTitle)).setText(
                com.example.c2monitor.domain.ChartLayout.aggregateByMonth(chronological.size())
                        ? R.string.stats_chart_title_month : R.string.stats_chart_title_ride);
        java.util.List<Double> values = new java.util.ArrayList<>();
        java.util.List<String> labels = new java.util.ArrayList<>();
        if (com.example.c2monitor.domain.ChartLayout.aggregateByMonth(chronological.size())) {
            // 数据多了自动按月份汇总：一根柱 = 一个月总里程，一屏可读。
            java.util.LinkedHashMap<String, Double> byMonth = new java.util.LinkedHashMap<>();
            for (RideRepository.RideSummary r : chronological) {
                String key = new java.text.SimpleDateFormat("yyyy-MM", Locale.US)
                        .format(new java.util.Date(r.startMs));
                double sum = byMonth.containsKey(key) ? byMonth.get(key) : 0d;
                byMonth.put(key, sum + r.distanceM / 1000);
            }
            for (java.util.Map.Entry<String, Double> e : byMonth.entrySet()) {
                values.add(e.getValue());
                labels.add(e.getKey().substring(2));
            }
        } else {
            java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("MM-dd", Locale.US);
            for (RideRepository.RideSummary r : chronological) {
                values.add(r.distanceM / 1000);
                labels.add(fmt.format(new java.util.Date(r.startMs)));
            }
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
            tabs[i].setElevation(0f);
            tabs[i].setActivated(active);
            tabs[i].setSelected(active);
            int color = getColorCompat(active ? R.color.brand_primary : R.color.text_secondary);
            tabs[i].setTextColor(color);
            // 图标默认是品牌绿，未选中时必须跟着文字一起变灰，否则是“绿图标 + 灰文字”。
            for (android.graphics.drawable.Drawable d : tabs[i].getCompoundDrawables()) {
                if (d != null) d.mutate().setTint(color);
            }
        }
        tabContainer.removeAllViews();
        tabContainer.addView(view);
        // 切页：淡入 + 轻微上移；时长与全局动效令牌一致，不再“傻快”。
        int motion = getResources().getInteger(R.integer.motion_standard);
        Animation fade = new AlphaAnimation(0f, 1f);
        fade.setDuration(motion);
        fade.setInterpolator(new android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f));
        view.startAnimation(fade);
        view.setTranslationY(12f * getResources().getDisplayMetrics().density);
        view.animate().translationY(0f).setDuration(motion)
                .setInterpolator(new android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f))
                .start();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
