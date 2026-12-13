package com.example.c2monitor.service;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.content.Intent;
import android.content.BroadcastReceiver;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import com.example.c2monitor.domain.BackgroundRecordingPolicy;
import com.example.c2monitor.domain.AutoStartConfirmation;
import com.example.c2monitor.domain.RideStartBuffer;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import com.example.c2monitor.C2FrameParser;
import com.example.c2monitor.C2Protocol;
import com.example.c2monitor.C2StatusFrame;
import com.example.c2monitor.R;
import com.example.c2monitor.data.RideRepository;
import com.example.c2monitor.domain.RideMath;
import com.example.c2monitor.domain.AutoRideLogic;

import java.util.Locale;
import java.util.UUID;

/**
 * 前台记录服务：BLE 只读订阅 + GPS + 1Hz 骑行记录。
 * 保持原仪表的扫描/连接/订阅/5s 重连/15s 扫描超时语义；只增加记录，不写车辆。
 */
@SuppressLint("MissingPermission")
public class RideRecorderService extends Service {
    /** 同进程内标记服务是否已运行，避免改设置时被动拉起定位/扫描。 */
    public static boolean isRunning;
    private static volatile boolean recordingNow;
    /** 导入前只读检查：活动骑行存在时禁止改库。 */
    public static boolean isRecordingNow() { return recordingNow; }
    public static final String ACTION_TELEMETRY = "com.example.c2monitor.TELEMETRY";
    public static final String EXTRA_EVENT = "event";
    public static final String EVENT_FRAME = "frame";
    public static final String EVENT_STATE = "state";
    public static final String EVENT_STATUS = "status";
    public static final String EVENT_CONNECTION = "connection";
    public static final String EXTRA_BATTERY = "battery";
    public static final String EXTRA_SPEED = "speed";
    public static final String EXTRA_TRIP = "trip";
    public static final String EXTRA_TIME = "time"; // 移动时长
    public static final String EXTRA_ELAPSED = "elapsed"; // 记录时长（墙上时间，含暂停）
    public static final String EXTRA_PULSE = "pulse";
    public static final String EXTRA_AVG = "avg";
    public static final String EXTRA_GPS_LAT = "gps_lat";
    public static final String EXTRA_GPS_LNG = "gps_lng";
    public static final String EXTRA_GPS_READY = "gps_ready";
    public static final String EXTRA_GPS_ACCURACY = "gps_accuracy";
    public static final String EXTRA_GPS_AGE = "gps_age_ms";
    public static final String EXTRA_LOG = "log";
    public static final String EXTRA_STATE = "state";
    public static final String EXTRA_STATUS = "status";
    public static final String EXTRA_CONNECTED = "connected";
    public static final String ACTION_START = "com.example.c2monitor.START";
    public static final String ACTION_PAUSE = "com.example.c2monitor.PAUSE";
    public static final String ACTION_FINISH = "com.example.c2monitor.FINISH";
    public static final String ACTION_AUTO_FINISH = "com.example.c2monitor.AUTO_FINISH";
    public static final String ACTION_KEEP_RIDING = "com.example.c2monitor.KEEP_RIDING";
    public static final String ACTION_AUTO_SETTINGS_CHANGED = "com.example.c2monitor.AUTO_SETTINGS_CHANGED";
    public static final String ACTION_QUERY_STATE = "com.example.c2monitor.QUERY_STATE";
    /** 仅由可见 Activity 发送，允许以“使用期间”权限启用定位前台服务。 */
    public static final String ACTION_REFRESH_LOCATION = "com.example.c2monitor.REFRESH_LOCATION";
    public static final String ACTION_BIND = "com.example.c2monitor.BIND";
    public static final String ACTION_UNBIND = "com.example.c2monitor.UNBIND";
    public static final String ACTION_RESCAN_BIND = "com.example.c2monitor.RESCAN_BIND";
    public static final String ACTION_STOP_BIND_SCAN = "com.example.c2monitor.STOP_BIND_SCAN";
    public static final String EXTRA_BIND_ADDRESS = "bind_address";
    public static final String EXTRA_BIND_NAME = "bind_name";
    public static final String EVENT_SCAN_RESULTS = "scan_results";
    public static final String EXTRA_SCAN_NAMES = "scan_names";
    public static final String EXTRA_SCAN_ADDRESSES = "scan_addresses";
    public static final String EVENT_BOUND = "bound";

    private static final int NOTIF_ID = 1001;
    private static final int NOTIF_AUTO_CONFIRM = 1002;
    private static final String CHANNEL = "c2_ride";
    private static final String CHANNEL_ALERT = "c2_ride_alert";
    private static final long GPS_MIN_MS = 1000;
    private static final long SCAN_RENEW_MS = 120_000;
    private static final long FIRST_FRAME_TIMEOUT_MS = 8000;
    private static final long STATUS_STREAM_TIMEOUT_MS = 10_000;
    private static final String BLE_LOG = "C2RideTiming";

    private final Handler main = new Handler(Looper.getMainLooper());
    private final C2FrameParser parser = new C2FrameParser();
    private RideRepository repo;

    private BluetoothLeScanner scanner;
    private volatile BluetoothGatt gatt;
    private volatile BluetoothGatt connectAttemptGatt;
    // Android 等待已绑定设备的长期请求；它还不是在途直连，不启动 GPS 或唤醒锁。
    private BluetoothGatt standbyGatt;
    private long standbyArmedElapsed;
    private long lastStatusElapsed;
    private boolean startupMovingLogged;
    private String targetAddress;
    private boolean scanning;
    private boolean bindScanning;        // 未绑定：扫描并把候选车广播给界面供用户选择
    private boolean bindCancelled;       // 用户主动取消选择，未显式重扫前不再自动扫描
    private String lastStatusText;       // 最近一次状态文案，供 QUERY_STATE 补发
    private volatile String pendingBindAddress;   // 用户已选、等待收到数据后确认绑定
    private volatile String pendingBindName;
    private final java.util.LinkedHashMap<String, String> scanHits = new java.util.LinkedHashMap<>();
    private final Runnable bindScanTimeout = this::onBindScanTimeout;
    private final Runnable bindConfirmTimeout = this::onBindConfirmTimeout;
    private final Runnable bleScanTimeout = this::onBleScanTimeout;
    private volatile boolean reconnecting; // 已排定重连/直连重试，通知栏据此显示“重连中”
    private volatile boolean deviceConnected;

    private volatile RecordingState state = RecordingState.IDLE;
    private String rideOrigin = "MANUAL";
    private String pauseReason = "NONE";
    private boolean autoStopPending;
    private final AutoStartConfirmation autoStart = new AutoStartConfirmation();
    private long autoStopHeldMs, awayHeldMs, lastAwayCheckMs;
    private long scanStartedElapsed, connectStartedElapsed, linkReadyElapsed;
    private boolean awayArmed;
    private long disconnectedSinceMs;
    private long disconnectGraceUntilMs;
    private int validAwayPoints;
    private Double awayAnchorLat, awayAnchorLng;
    private long activeRideId = -1;
    private long rideStartTime, elapsedMs, movingMs, lowSpeedMs, highSpeedMs;
    private volatile long lastFrameTime;
    private double tripKm, speedSum, maxSpeed;
    private int speedSamples;
    private volatile double lastSpeed;
    private volatile String lastSource = "NONE";
    private String sourceBits = "";

    private Double lastLat, lastLng; // 显示用：任意定位
    private Float lastAccuracy;
    private volatile long lastGpsFixMs;
    private Double lastTrackLat, lastTrackLng; // 轨迹用：严格过滤后的定位
    private long lastTrackFixMs;
    private double gpsSpeedKmh;
    private int lastBattery = -1, lastPulse = -1;
    private double gpsEma = -1;

    private final RideStartBuffer startupBuffer = new RideStartBuffer();
    private long gpsPreparationUntilElapsed;
    private boolean gpsStarted;
    private boolean locationForeground;
    private boolean locationPermissionBlocked;
    private long lastGpsRequestElapsed = -1, lastGpsFixElapsed = -1;
    private PowerManager.WakeLock recordingWakeLock;
    private long lastWakeRenewElapsed;
    private volatile boolean autoRecordEnabled; // 内存缓存，避免每帧查 SQLite

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(com.example.c2monitor.ui.LocaleManager.attach(base));
    }

    /** 按用户当前语言选择取字符串：服务常驻，语言切换后不必重建也能刷新通知文案。 */
    private String lstr(int resId) {
        return com.example.c2monitor.ui.LocaleManager.attach(this).getString(resId);
    }
    private String lstr(int resId, Object... args) {
        return com.example.c2monitor.ui.LocaleManager.attach(this).getString(resId, args);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        isRunning = true;
        repo = new RideRepository(this);
        repo.ensureRideIdentity(); // v5 启动只补 UUID；内容哈希在后台导出前补齐
        autoRecordEnabled = repo.isAutoRecordEnabled();
        createChannel();
        lastNotificationText = initialNotificationText();
        // 后台自启时先只启用 BLE 类型；Android 11+ 的“使用期间”位置权限
        // 不足以在后台创建可访问 GPS 的服务，不能隐式一次启动两种类型。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, buildNotification(lastNotificationText),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        } else {
            startForeground(NOTIF_ID, buildNotification(lastNotificationText));
        }
        IntentFilter bluetoothFilter = new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(bluetoothStateReceiver, bluetoothFilter, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(bluetoothStateReceiver, bluetoothFilter);
        }
        recoverActiveRide();
        refreshGpsDemand(false); // 无车待机不注册 GPS，恢复活动行程时才立即定位
        // 已绑定则持续过滤扫描该地址；未绑定先扫描候选车让用户选择（除非用户上次已取消）。
        targetAddress = com.example.c2monitor.data.DeviceBinding.getAddress(this);
        bindCancelled = com.example.c2monitor.data.DeviceBinding.isScanCancelled(this);
        if (targetAddress != null) startBle();
        else if (!bindCancelled) startBindScan();
        rescheduleMonitor();
    }

    private final Runnable monitorRunnable = new Runnable() {
        @Override public void run() {
            checkDisconnectFinish();
            updateRecordingWakeLock();
            refreshGpsDemand(false);
            long now = System.currentTimeMillis();
            boolean bleFresh = lastFrameTime > 0 && now - lastFrameTime <= 5000;
            // 速度来源永远只有 BLE：GPS 只用于轨迹/远离/停稳辅助，绝不参与里程积分。
            // BLE 失联（断连）时按 0 速度计，不用 GPS 速度，也不沿用断连前的旧速度。
            if (RideMath.stateAllowsTick(state.name()) && now - lastTickCallMs >= 1500) {
                double speedForTick = bleFresh ? lastSpeed : 0;
                String sourceForTick = bleFresh ? "BLE" : "NONE";
                // BLE 失联时把显示速度也归零；用帧时间二次校验，避免刚到的帧被误清（显示闪烁）。
                if (!bleFresh && System.currentTimeMillis() - lastFrameTime > 5000) {
                    lastSpeed = 0; lastSource = "NONE";
                }
                tick(speedForTick, sourceForTick, now);
            } else if (state == RecordingState.IDLE) {
                // 自动开始只认 BLE：没有新鲜 BLE 速度时按 0 计，绝不用 GPS 兜底。
                if (!bleFresh && System.currentTimeMillis() - lastFrameTime > 5000) {
                    lastSpeed = 0; lastSource = "NONE";
                }
                if (!bleFresh && autoStart.isPending()) Log.i(BLE_LOG, "auto-start reset after frame gap");
                if (!bleFresh) autoStart.reset();
            }
            if ((state == RecordingState.RECORDING || state == RecordingState.PAUSED) && deviceConnected) {
                emitTelemetry();
            }
            rescheduleMonitor();
        }
    };

    private boolean gpsNeeded() {
        return BackgroundRecordingPolicy.needsGps(state.name(), SystemClock.elapsedRealtime(),
                gpsPreparationUntilElapsed);
    }

    private void rescheduleMonitor() {
        main.removeCallbacks(monitorRunnable);
        main.postDelayed(monitorRunnable, BackgroundRecordingPolicy.monitorDelayMs(state.name(),
                deviceConnected, lastSpeed, lastFrameTime > 0 ? System.currentTimeMillis() - lastFrameTime : -1,
                gpsNeeded()));
    }

    private void prepareForVehicle() {
        gpsPreparationUntilElapsed = SystemClock.elapsedRealtime() + BackgroundRecordingPolicy.GPS_ACQUISITION_MS;
        refreshGpsDemand(false);
        rescheduleMonitor();
    }

    private void refreshGpsDemand(boolean visibleActivity) {
        if (gpsNeeded()) startGps(visibleActivity);
        else stopGps();
    }

    private void clearIdlePreparation() {
        startupBuffer.clear();
        autoStart.reset();
        if (state == RecordingState.IDLE) {
            gpsPreparationUntilElapsed = 0;
            lastFrameTime = 0; lastSpeed = 0; lastSource = "NONE";
            parser.reset();
            refreshGpsDemand(false);
        }
        updateRecordingWakeLock();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null) {
            String a = intent.getAction();
            if (ACTION_REFRESH_LOCATION.equals(a)) {
                // 前台可建立定位服务能力；无车时仍不请求 GPS 更新。
                ensureLocationForeground(true);
                refreshGpsDemand(true);
                rescheduleMonitor();
                return START_STICKY;
            }
            if (ACTION_START.equals(a)) startRecording();
            else if (ACTION_PAUSE.equals(a)) pauseRecording();
            else if (ACTION_FINISH.equals(a)) finishRecording();
            // 自动停稳确认通知里的「结束」由自动规则触发，必须标 AUTO，不能走默认 MANUAL。
            else if (ACTION_AUTO_FINISH.equals(a)) finishRecording("AUTO");
            else if (ACTION_KEEP_RIDING.equals(a)) { cancelConfirmNotification(); keepRidingAfterAutoStop(); }
            else if (ACTION_QUERY_STATE.equals(a)) {
                // 前台恢复时主动同步：Activity 可能错过了自动开始的状态广播。
                emitState();
                emitConnection();
                emitLastStatus();
                emitTelemetry();
                emitBindingState();
                // 未绑定：界面回来时确保扫描在进行、并把已有候选再广播一次（注册接收器前可能错过）。
                // 待确认（已选车）期间不广播，避免又弹列表让用户改选。
                ensureBoundScan();
                if (!com.example.c2monitor.data.DeviceBinding.isBound(this) && !deviceConnected
                        && !bindCancelled && pendingBindAddress == null) {
                    if (scanHits.isEmpty() && !bindScanning) startBindScan();
                    else if (!scanHits.isEmpty()) emitScanResults();
                }
                return START_STICKY; // 已显式处理，绝不落入兜底扫描
            }
            else if (ACTION_RESCAN_BIND.equals(a)) {
                // 已绑定：重扫无意义，直接连回绑定地址（不破坏已绑定连接）。
                if (com.example.c2monitor.data.DeviceBinding.isBound(this)) {
                    targetAddress = com.example.c2monitor.data.DeviceBinding.getAddress(this);
                    if (!deviceConnected) startBle();
                    return START_STICKY;
                }
                abortPendingBind();
                bindCancelled = false;
                com.example.c2monitor.data.DeviceBinding.setScanCancelled(this, false);
                startBindScan();
                return START_STICKY;
            }
            else if (ACTION_STOP_BIND_SCAN.equals(a)) {
                // 用户取消选择：停止扫描、中止在途连接，等下次显式重扫。
                if (com.example.c2monitor.data.DeviceBinding.isBound(this)) return START_STICKY; // 已绑定无需停止
                abortPendingBind();
                main.removeCallbacks(bindScanTimeout);
                main.removeCallbacks(reconnectRunnable);
                scanning = false;
                bindScanning = false;
                bindCancelled = true;
                com.example.c2monitor.data.DeviceBinding.setScanCancelled(this, true);
                reconnecting = false;
                if (scanner != null) { try { scanner.stopScan(scanCb); } catch (Exception ignored) {} }
                emitStatus(lstr(R.string.st_bind_cancelled));
                updateNotification();
                return START_STICKY;
            }
            else if (ACTION_BIND.equals(a)) {
                if (com.example.c2monitor.data.DeviceBinding.isBound(this)) return START_STICKY; // 已绑定忽略改绑
                if (pendingBindAddress != null) return START_STICKY; // 已在连接待确认，忽略重复选择
                String addr = intent.getStringExtra(EXTRA_BIND_ADDRESS);
                String name = intent.getStringExtra(EXTRA_BIND_NAME);
                bindTo(addr, name);
                return START_STICKY; // 正在连接待确认，绝不能兜底扫描把它清掉
            }
            else if (ACTION_UNBIND.equals(a)) {
                unbindVehicle();
                return START_STICKY;
            }
            else if (ACTION_AUTO_SETTINGS_CHANGED.equals(a)) {
                autoRecordEnabled = repo.isAutoRecordEnabled();
                if (!autoRecordEnabled) {
                    autoStart.reset();
                    autoStopHeldMs = 0;
                    startupBuffer.clear();
                    awayArmed = false;
                    awayAnchorLat = null; awayAnchorLng = null;
                    resetAway();
                    cancelConfirmNotification(); // 关掉总开关即撤销所有待执行的自动结束
                }
                updateRecordingWakeLock();
                refreshGpsDemand(false);
                rescheduleMonitor();
                return START_STICKY;
            }
        }
        // 仅在无 action 的启动（如授权后 startService）且确实没在扫描/连接/待确认时，补一次扫描。
        if (!com.example.c2monitor.data.DeviceBinding.isBound(this)
                && !deviceConnected && !scanning && !bindScanning
                && pendingBindAddress == null && !bindCancelled && scanHits.isEmpty()) {
            startBindScan();
        } else if (!com.example.c2monitor.data.DeviceBinding.isBound(this)
                && !deviceConnected && pendingBindAddress == null && !bindCancelled
                && !scanHits.isEmpty()) {
            emitScanResults(); // Activity 重建：有候选就补广播，不重扫
        }
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onDestroy() {
        isRunning = false;
        unregisterReceiver(bluetoothStateReceiver);
        scanning = false;
        bindScanning = false;
        if (scanner != null) { try { scanner.stopScan(scanCb); } catch (Exception ignored) {} }
        closeStandbyConnection();
        main.removeCallbacksAndMessages(null); // 停掉 1s 遥测循环与待执行的自动结束
        cancelConfirmNotification();
        stopGps();
        if (recordingWakeLock != null && recordingWakeLock.isHeld()) recordingWakeLock.release();
        // 先把引用置空再关闭，让迟到的 GATT 回调因 g != gatt 被丢弃，不会重新排重连。
        BluetoothGatt g = gatt;
        gatt = null;
        connectAttemptGatt = null;
        targetAddress = null;
        pendingBindAddress = null;
        if (g != null) { try { g.disconnect(); g.close(); } catch (Exception ignored) {} }
        super.onDestroy();
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            NotificationChannel ch = new NotificationChannel(CHANNEL, lstr(R.string.notif_channel_name), NotificationManager.IMPORTANCE_LOW);
            if (nm != null) nm.createNotificationChannel(ch);
            // 自动结束确认需要用户及时看到：单独高优先级通道，带提示音/振动。
            NotificationChannel alert = new NotificationChannel(
                    CHANNEL_ALERT, lstr(R.string.notif_alert_channel), NotificationManager.IMPORTANCE_HIGH);
            alert.enableVibration(true);
            if (nm != null) nm.createNotificationChannel(alert);
        }
    }

    private Notification buildNotification(String text) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return new Notification.Builder(this, CHANNEL)
                    .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                    .setContentTitle("QiCYCLE C2")
                    .setContentText(text)
                    .setOngoing(true)
                    .build();
        }
        return new Notification.Builder(this)
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentTitle("QiCYCLE C2")
                .setContentText(text)
                .setOngoing(true)
                .build();
    }

    private volatile String lastNotificationText;

    /** 初始通知与后续同格式：状态 + 距离/时长两行，避免启动瞬间只有一行。 */
    private String initialNotificationText() {
        return com.example.c2monitor.domain.NotificationStatus.label(this, "IDLE", false, false, false)
                + "\n" + String.format(Locale.US, "%.2f km · %d:%02d", 0.0, 0, 0);
    }

    private void updateNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null || autoStopPending) return;
        // 用当前语言新建的 Context 取文案：服务常驻，语言切换后无需重建也能刷新通知。
        android.content.Context lc = com.example.c2monitor.ui.LocaleManager.attach(this);
        String status = com.example.c2monitor.domain.NotificationStatus.label(
                lc, state.name(), deviceConnected, scanning, reconnecting);
        String km = String.format(Locale.US, "%.2f km · %d:%02d",
                tripKm, (int) (movingMs / 60000), (int) (movingMs / 1000) % 60);
        String text = status + "\n" + km;
        if (locationPermissionBlocked) text += "\n" + lc.getString(R.string.gps_background_required);
        publishNotification(nm, text);
    }

    /** 去重的“比较+赋值+notify”必须原子，避免 BLE 线程与主线程并发时旧文案回退。 */
    private synchronized void publishNotification(NotificationManager nm, String text) {
        if (text.equals(lastNotificationText)) return;
        lastNotificationText = text;
        nm.notify(NOTIF_ID, buildNotification(text));
    }

    private void recoverActiveRide() {
        long id = repo.getActiveRideId();
        if (id > 0) {
            activeRideId = id;
            String restoredOrigin = repo.getRideOrigin(id);
            rideOrigin = "AUTO".equals(restoredOrigin) ? "AUTO" : "MANUAL";
            String restoredPause = repo.getPauseReason(id);
            pauseReason = restoredPause == null ? "NONE" : restoredPause;
            state = "NONE".equals(pauseReason) ? RecordingState.RECORDING : RecordingState.PAUSED;
            rideStartTime = repo.getRideStartMs(id);
            if (rideStartTime <= 0) rideStartTime = System.currentTimeMillis();
            // 从已落库样本重算累计，避免进程被杀后丢失之前的里程/最高速。
            // 经过时长必须始终以持久化的 start_ms 为唯一基准：样本可能还没开始落库（恢复早于第一次
            // 采样），样本时间跨度不能覆盖经过时长，否则会把空档和暂停时间误删。
            double[] agg = repo.recomputeAggregates(id);
            tripKm = agg[0]; movingMs = (long) agg[1];
            maxSpeed = agg[2]; speedSum = agg[3]; speedSamples = (int) agg[4];
            sourceBits = repo.getSourceBits(id); // 续骑后结束仍能反映整段来源
            tickLastMs = System.currentTimeMillis();
            long lastSampleMs = repo.getLastSampleMs(id);
            // 没有任何样本时以 start_ms 作为最后活动时间，否则刚开录就被杀会恢复出巨额时长。
            long lastActivityMs = lastSampleMs > 0 ? lastSampleMs : rideStartTime;
            // 方案 A：被杀期间过长则以最后活动时间收尾，避免空档虚增记录时长。
            // 不管恢复成记录中还是暂停，被杀空档超过阈值都按最后样本收尾，避免时长虚增。
            if (lastActivityMs > 0 && AutoRideLogic.shouldFinishOnRecovery(
                    System.currentTimeMillis() - lastActivityMs)) {
                long endMs = lastActivityMs;
                saveFinishedRide(endMs, sourceBits, "AUTO");
                activeRideId = -1;
                state = RecordingState.IDLE;
                resetRideMetrics();
                emitLog(lstr(R.string.log_kill_recovery));
                return;
            }
            // 恢复时 BLE 一定还没连上：给扫描和重连留出宽限，避免刚恢复就被 20 秒规则结束。
            disconnectedSinceMs = deviceConnected ? 0 : System.currentTimeMillis();
            disconnectGraceUntilMs = System.currentTimeMillis() + 45000;
            // 主动广播恢复出的状态：Activity 可能还没注册接收器，随后还会用 QUERY_STATE 补一次。
            emitState();
            emitConnection();
            emitTelemetry();
        }
    }

    private boolean hasBlePerms() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return checkSelfPermission(android.Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
                    && checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    /** 系统蓝牙广播是受保护广播；蓝牙进程可能不使用 system UID，因此允许该系统发送方。 */
    private final BroadcastReceiver bluetoothStateReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (!isRunning || !BluetoothAdapter.ACTION_STATE_CHANGED.equals(intent.getAction())) return;
            int bluetoothState = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR);
            if (bluetoothState == BluetoothAdapter.STATE_OFF) {
                scanning = false; bindScanning = false; scanner = null;
                closeStandbyConnection();
                main.removeCallbacks(bleScanTimeout);
                main.removeCallbacks(reconnectRunnable);
                if (gatt != null) gattCb.onConnectionStateChange(gatt, BluetoothGatt.GATT_FAILURE,
                        BluetoothProfile.STATE_DISCONNECTED);
                else { clearIdlePreparation(); rescheduleMonitor(); }
                emitStatus(lstr(R.string.st_bt_off));
            } else if (bluetoothState == BluetoothAdapter.STATE_ON && !deviceConnected) {
                if (targetAddress != null) startBle();
                else if (!bindCancelled && pendingBindAddress == null) startBindScan();
            }
        }
    };

    private BluetoothAdapter adapter() {
        BluetoothManager m = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        return m == null ? null : m.getAdapter();
    }

    private void ensureBoundScan() {
        if (!scanning && gatt == null && targetAddress != null
                && pendingBindAddress == null && !deviceConnected) startBle();
    }

    private void startBle() {
        if (gatt != null || deviceConnected || targetAddress == null) return;
        main.removeCallbacks(bleScanTimeout);
        main.removeCallbacks(bindScanTimeout);
        main.removeCallbacks(bindConfirmTimeout);
        if (!hasBlePerms()) { emitStatus(lstr(R.string.st_wait_permission)); scheduleReconnect(10000); return; }
        BluetoothAdapter a = adapter();
        if (a == null || !a.isEnabled()) {
            emitStatus(lstr(R.string.st_bt_off));
            return; // 由 STATE_ON 广播恢复，关闭蓝牙期间不反复轮询

        }
        armStandbyConnection(a);
        if (scanner != null) { try { scanner.stopScan(scanCb); } catch (Exception ignored) {} }
        scanning = true;
        bindScanning = false;
        reconnecting = false; // 已转为扫描态，通知栏显示“扫描中”而非“重连中”
        main.removeCallbacks(reconnectRunnable);
        scanner = a.getBluetoothLeScanner();
        if (scanner == null) { scanning = false; emitStatus(lstr(R.string.st_scan_unavailable)); scheduleReconnect(10000); return; }
        emitStatus(lstr(R.string.st_scanning));
        // 无过滤扫描在熄屏时会被 Android 暂停；已绑定必须把 MAC 过滤下推给系统。
        ScanFilter filter = new ScanFilter.Builder().setDeviceAddress(targetAddress).build();
        ScanSettings settings = new ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build();
        scanCb = new VehicleScanCallback();
        try {
            scanner.startScan(java.util.Collections.singletonList(filter), settings, scanCb);
        } catch (SecurityException | IllegalStateException e) {
            scanning = false;
            Log.w(BLE_LOG, "scan registration failed", e);
            scheduleReconnect(10000);
            return;
        }
        scanStartedElapsed = SystemClock.elapsedRealtime();
        Log.i(BLE_LOG, "bound scan armed");
        // 较早续订，避免长时间注册被系统降级；不插入无扫描等待窗口。
        main.postDelayed(bleScanTimeout, SCAN_RENEW_MS);
    }

    private void armStandbyConnection(BluetoothAdapter adapter) {
        if (standbyGatt != null || gatt != null || targetAddress == null || pendingBindAddress != null) return;
        try {
            BluetoothDevice device = adapter.getRemoteDevice(targetAddress);
            standbyGatt = device.connectGatt(this, true, gattCb, BluetoothDevice.TRANSPORT_LE);
            if (standbyGatt != null) {
                standbyArmedElapsed = SystemClock.elapsedRealtime();
                Log.i(BLE_LOG, "standby autoConnect armed");
            }
        } catch (SecurityException | IllegalStateException | IllegalArgumentException e) {
            Log.w(BLE_LOG, "standby autoConnect registration failed: " + e.getClass().getSimpleName());
        }
    }

    private void closeStandbyConnection() {
        BluetoothGatt waiting = standbyGatt;
        standbyGatt = null;
        if (waiting != null) {
            try { waiting.disconnect(); } catch (RuntimeException ignored) {}
            try { waiting.close(); } catch (RuntimeException ignored) {}
        }
    }

    private boolean promoteStandbyConnection(BluetoothGatt g, int status, int newState) {
        if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
            standbyGatt = null; // 交接给活动连接，不能再通过待机引用关闭它
            scanning = false;
            main.removeCallbacks(bleScanTimeout);
            if (scanner != null) { try { scanner.stopScan(scanCb); } catch (Exception ignored) {} }
            resetConnectionTelemetry();
            gatt = g;
            connectAttemptGatt = g;
            Log.i(BLE_LOG, "standby autoConnect linked waitMs=" + (SystemClock.elapsedRealtime() - standbyArmedElapsed));
            updateRecordingWakeLock();
            return true;
        }
        if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
            Log.w(BLE_LOG, "standby autoConnect ended status=" + status);
            closeStandbyConnection();
            if (!scanning) scheduleReconnect(3000);
            // 已在扫描则保留这条发现路径，下次续订再补待机请求。
        }
        return false;
    }

    private void onBleScanTimeout() {
        // 只有仍在“已绑定扫描”时才处理：已找到设备或已切到绑定扫描时，这个旧回调不能来捣乱。
        if (scanning && !bindScanning) {
            scanning = false;
            if (scanner != null) { try { scanner.stopScan(scanCb); } catch (Exception ignored) {} }
            // 仅续订扫描，不安排无车直连或额外等待窗口。
            if (!deviceConnected) startBle();
        }
    }

    private void scheduleReconnect(long delayMs) {
        reconnecting = true;
        main.removeCallbacks(reconnectRunnable);
        main.postDelayed(reconnectRunnable, delayMs);
        updateNotification(); // 进入重连态后刷新通知栏
    }

    private final Runnable reconnectRunnable = new Runnable() {
        @Override public void run() {
            if (deviceConnected) return;
            // 未绑定：不进直连重连循环；用户已取消则保持静默，等显式重扫。
            if (com.example.c2monitor.data.DeviceBinding.getAddress(RideRecorderService.this) == null) {
                if (!bindCancelled) startBindScan();
                return;
            }
            if (!hasBlePerms()) { scheduleReconnect(10000); return; }
            BluetoothAdapter a = adapter();
            if (a == null || !a.isEnabled()) {
                emitStatus(lstr(R.string.st_bt_off));
                return; // 等待系统蓝牙开启事件
            }
            targetAddress = com.example.c2monitor.data.DeviceBinding.getAddress(RideRecorderService.this);
            startBle(); // 待机连接仅挂起一次；快速直连仍由车辆广播触发
        }
    };

    private final Runnable connectTimeoutRunnable = new Runnable() {
        @Override public void run() {
            BluetoothGatt attempt = connectAttemptGatt;
            if (attempt == null || attempt != gatt) return;
            emitLog(lstr(R.string.log_connect_timeout));
            retryBleAttempt(attempt, linkReadyElapsed < 0 ? "link timeout" : "first status frame timeout");
        }
    };

    private ScanCallback scanCb;

    private final class VehicleScanCallback extends ScanCallback {
        @Override
        public void onScanResult(int callbackType, ScanResult result) {
            if (scanCb != this || !scanning) return;
            BluetoothDevice d = result.getDevice();
            if (d == null) return;
            // 广播里设备名常在 ScanRecord 里，d.getName() 往往为 null；两者都取。
            String name = d.getName();
            if (name == null && result.getScanRecord() != null) name = result.getScanRecord().getDeviceName();
            String addr = d.getAddress();

            // 未绑定：只收集“像 C2 的车”，广播给界面让用户选择，不自动连接。
            if (bindScanning) {
                boolean looksC2 = name != null
                        && (name.equals(C2Protocol.TARGET_NAME) || name.toUpperCase(java.util.Locale.US).contains("C2")
                        || name.toUpperCase(java.util.Locale.US).contains("EC2"));
                if (!looksC2) return;
                String display = name == null ? addr : name;
                String prev = scanHits.put(addr, display);
                if (prev == null || !prev.equals(display)) emitScanResults();
                return;
            }

            // 已绑定：只连接绑定地址，绝不按名字连到别的车。
            if (!scanning || targetAddress == null) return;
            if (!targetAddress.equals(addr)) return;
            scanning = false;
            main.removeCallbacks(bleScanTimeout);
            if (scanner != null) { try { scanner.stopScan(scanCb); } catch (Exception ignored) {} }
            long now = SystemClock.elapsedRealtime();
            Log.i(BLE_LOG, "vehicle discovered scanMs=" + (now - scanStartedElapsed)
                    + " deliveryMs=" + Math.max(0, now - result.getTimestampNanos() / 1_000_000));
            emitLog(lstr(R.string.log_found_bike, name == null ? targetAddress : name, targetAddress));
            connect(d);
        }

        @Override
        public void onScanFailed(int errorCode) {
            if (scanCb != this || !scanning) return;
            Log.w(BLE_LOG, "scan failed code=" + errorCode);
            main.removeCallbacks(bleScanTimeout);
            // 扫描被系统拒绝（过于频繁/资源不足等）：复位状态。
            scanning = false;
            bindScanning = false;
            main.removeCallbacks(bindScanTimeout);
            if (scanner != null) { try { scanner.stopScan(scanCb); } catch (Exception ignored) {} }
            if (com.example.c2monitor.data.DeviceBinding.isBound(RideRecorderService.this)) {
                scheduleReconnect(10000); // 已绑定：别让车永久失联
            } else if (pendingBindAddress == null && !bindCancelled) {
                emitStatus(lstr(R.string.st_no_vehicle_retry));
                emitScanResults();
            }
        }
    }

    /** 未绑定流程：扫描候选车并广播列表，等待用户选择。 */
    private void startBindScan() {
        if (deviceConnected) return;
        // 已绑定却误入绑定扫描：自愈回绑定连接，避免把 targetAddress 清空后永远连不上。
        String bound = com.example.c2monitor.data.DeviceBinding.getAddress(this);
        if (bound != null) { targetAddress = bound; startBle(); return; }
        main.removeCallbacks(bindScanTimeout);
        main.removeCallbacks(bindConfirmTimeout);
        main.removeCallbacks(bleScanTimeout);
        main.removeCallbacks(reconnectRunnable); // 避免旧重连把本次扫描撞成 ALREADY_STARTED
        pendingBindAddress = null;
        pendingBindName = null;
        reconnecting = false;
        // 先停掉可能仍在跑的旧扫描：同一个 scanCb 重复 startScan 会被系统拒绝。
        if (scanner != null) { try { scanner.stopScan(scanCb); } catch (Exception ignored) {} }
        scanning = false;
        bindScanning = false;
        if (!hasBlePerms()) { emitStatus(lstr(R.string.st_wait_permission)); scheduleReconnect(10000); return; }
        BluetoothAdapter a = adapter();
        if (a == null || !a.isEnabled()) { emitStatus(lstr(R.string.st_bt_off)); scheduleReconnect(10000); return; }
        scanning = true;
        bindScanning = true;
        scanHits.clear();
        scanner = a.getBluetoothLeScanner();
        if (scanner == null) { scanning = false; bindScanning = false; emitStatus(lstr(R.string.st_scan_unavailable)); return; }
        emitStatus(lstr(R.string.st_bind_scanning));
        scanCb = new VehicleScanCallback();
        try { scanner.startScan(scanCb); } catch (Exception ignored) {}
        // 20 秒扫描窗口，期间发现候选就实时广播；结束后若仍无选择则提示可重扫。
        main.postDelayed(bindScanTimeout, 20000);
    }

    /** 中止“已选车、待确认”的在途连接：清定时器、清 pending、断开 GATT、清地址。 */
    private void abortPendingBind() {
        main.removeCallbacks(bindConfirmTimeout);
        main.removeCallbacks(connectTimeoutRunnable);
        pendingBindAddress = null;
        pendingBindName = null;
        if (gatt != null) { try { gatt.disconnect(); gatt.close(); } catch (Exception ignored) {} }
        gatt = null;
        connectAttemptGatt = null;
        deviceConnected = false;
        targetAddress = null;
        clearIdlePreparation();
        rescheduleMonitor();
        // 必须主动广播：GATT 已置空，断开回调会被丢弃，界面否则一直停在“已连接”的数据区。
        emitConnection();
    }

    private void onBindScanTimeout() {
        if (bindScanning && scanning) {
            scanning = false;
            bindScanning = false;
            if (scanner != null) { try { scanner.stopScan(scanCb); } catch (Exception ignored) {} }
            if (scanHits.isEmpty()) {
                emitStatus(lstr(R.string.st_no_vehicle_retry));
                emitScanResults(); // 空列表触发界面“未发现车辆”提示
            } else {
                emitStatus(lstr(R.string.st_bind_select));
                emitScanResults();
            }
        }
    }

    /** 用户选择某台车：停止扫描，连接该地址，收到第一帧数据后确认绑定。 */
    private void bindTo(String address, String name) {
        if (address == null || address.isEmpty()) return;
        main.removeCallbacks(bindScanTimeout);
        main.removeCallbacks(bindConfirmTimeout);
        BluetoothAdapter a = adapter();
        if (a == null) { startBindScan(); return; }
        if (scanner != null) { try { scanner.stopScan(scanCb); } catch (Exception ignored) {} }
        scanning = false;
        bindScanning = false;
        scanHits.clear(); // 选定后不再保留候选，避免 QUERY_STATE 又弹列表
        pendingBindAddress = address;
        pendingBindName = name;
        targetAddress = address;
        try { connect(a.getRemoteDevice(address)); }
        catch (Exception e) {
            emitLog(lstr(R.string.log_reconnect_failed, e.getMessage()));
            pendingBindAddress = null; pendingBindName = null; targetAddress = null;
            startBindScan();
            return;
        }
        // 绑定确认超时：连上但 15 秒内收不到任何状态帧，视为选错设备，断开并回到扫描。
        main.postDelayed(bindConfirmTimeout, 15000);
    }

    /** 在主线程确认绑定：收到首帧有效数据即持久化，并取消确认超时。 */
    private void confirmBindingIfPending() {
        String addr = pendingBindAddress;
        if (addr == null) return;
        if (!addr.equals(targetAddress)) return;
        com.example.c2monitor.data.DeviceBinding.bind(this, addr, pendingBindName);
        com.example.c2monitor.data.DeviceBinding.setScanCancelled(this, false);
        bindCancelled = false;
        pendingBindAddress = null;
        pendingBindName = null;
        main.removeCallbacks(bindConfirmTimeout);
        emitBindingState();
        emitStatus(lstr(R.string.st_bound));
    }

    private void onBindConfirmTimeout() {
        if (pendingBindAddress == null) return; // 已确认或已取消
        pendingBindAddress = null;
        pendingBindName = null;
        try { if (gatt != null) { gatt.disconnect(); gatt.close(); } } catch (Exception ignored) {}
        gatt = null;
        connectAttemptGatt = null;
        deviceConnected = false;
        targetAddress = null;
        clearIdlePreparation();
        rescheduleMonitor();
        emitConnection();
        emitStatus(lstr(R.string.st_bind_timeout));
        startBindScan();
    }

    /** 解绑：清除绑定地址，断开并回到扫描选择流程。 */
    private void unbindVehicle() {
        // 骑行中解绑（含手动暂停）：一律收尾，避免僵尸记录或把下一台车的数据混入同一段。
        if (state != RecordingState.IDLE) {
            finishRecording("MANUAL"); // 用户主动解绑，记为手动结束
        }
        com.example.c2monitor.data.DeviceBinding.unbind(this);
        closeStandbyConnection();
        main.removeCallbacks(statusStreamWatchdog);
        main.removeCallbacks(reconnectRunnable);
        main.removeCallbacks(connectTimeoutRunnable);
        main.removeCallbacks(bindScanTimeout);
        main.removeCallbacks(bindConfirmTimeout);
        main.removeCallbacks(bleScanTimeout);
        try { if (gatt != null) { gatt.disconnect(); gatt.close(); } } catch (Exception ignored) {}
        gatt = null;
        connectAttemptGatt = null;
        deviceConnected = false;
        disconnectedSinceMs = 0;
        disconnectGraceUntilMs = 0;
        targetAddress = null;
        pendingBindAddress = null;
        pendingBindName = null;
        scanning = false;
        bindScanning = false;
        bindCancelled = false;
        reconnecting = false;
        // 清掉上一辆车的运行态，避免解绑后仍显示旧速度/电量或提前触发自动开始。
        lastFrameTime = 0; lastSpeed = 0; lastSource = "NONE";
        lastBattery = -1; lastPulse = -1; gpsEma = -1;
        clearIdlePreparation();
        rescheduleMonitor();
        emitConnection();
        emitTelemetry(); // 让实时页速度/电量归零，不残留上一辆车的数据
        emitBindingState();
        startBindScan();
    }

    private void emitScanResults() {
        Intent i = telemetryIntent();
        i.putExtra(EXTRA_EVENT, EVENT_SCAN_RESULTS);
        i.putStringArrayListExtra(EXTRA_SCAN_NAMES, new java.util.ArrayList<>(scanHits.values()));
        i.putStringArrayListExtra(EXTRA_SCAN_ADDRESSES, new java.util.ArrayList<>(scanHits.keySet()));
        sendBroadcast(i);
    }

    private void emitBindingState() {
        Intent i = telemetryIntent();
        i.putExtra(EXTRA_EVENT, EVENT_BOUND);
        String addr = com.example.c2monitor.data.DeviceBinding.getAddress(this);
        i.putExtra(EXTRA_BIND_ADDRESS, addr == null ? "" : addr);
        i.putExtra(EXTRA_BIND_NAME, com.example.c2monitor.data.DeviceBinding.getName(this));
        sendBroadcast(i);
    }

    private void retryBleAttempt(BluetoothGatt attempt, String reason) {
        if (attempt != gatt) return;
        Log.w(BLE_LOG, reason + " attemptMs=" + (SystemClock.elapsedRealtime() - connectStartedElapsed));
        main.removeCallbacks(connectTimeoutRunnable);
        main.removeCallbacks(statusStreamWatchdog);
        gatt = null;
        connectAttemptGatt = null;
        if (attempt != null) {
            try { attempt.disconnect(); } catch (RuntimeException ignored) {}
            try { attempt.close(); } catch (RuntimeException ignored) {}
        }
        if (pendingBindAddress != null) {
            onBindConfirmTimeout();
            return;
        }
        boolean wasConnected = deviceConnected;
        deviceConnected = false;
        lastFrameTime = 0;
        if (wasConnected) {
            emitConnection();
            emitStatus(lstr(R.string.st_disconnected));
        }
        if (RideMath.stateAllowsTick(state.name()) && disconnectedSinceMs <= 0) {
            disconnectedSinceMs = System.currentTimeMillis();
        }
        clearIdlePreparation();
        rescheduleMonitor();
        scheduleReconnect(3000);
    }

    private void resetConnectionTelemetry() {
        parser.reset();
        startupBuffer.clear();
        startupMovingLogged = false;
        autoStart.reset();
        lastFrameTime = 0; lastSpeed = 0; lastSource = "NONE";
        connectStartedElapsed = SystemClock.elapsedRealtime();
        linkReadyElapsed = -1;
    }

    private void connect(BluetoothDevice device) {
        closeStandbyConnection(); // scan fast path wins before the pending link is delivered
        resetConnectionTelemetry();
        emitStatus(lstr(R.string.st_connecting));
        main.removeCallbacks(reconnectRunnable); // 正在连接时不要再排重连
        // 新连接前先关掉旧的 GATT，避免遗留客户端和旧回调干扰。
        if (gatt != null) { try { gatt.close(); } catch (Exception ignored) {} gatt = null; }
        try {
            gatt = device.connectGatt(this, false, gattCb, BluetoothDevice.TRANSPORT_LE);
        } catch (SecurityException | IllegalStateException e) {
            retryBleAttempt(null, "connect request failed: " + e.getClass().getSimpleName());
            return;
        }
        connectAttemptGatt = gatt;
        if (gatt == null) {
            emitLog(lstr(R.string.log_connectgatt_null));
            retryBleAttempt(null, "connect request returned null");
            return;
        }
        updateRecordingWakeLock();
        // 先等链路，连上后再限时等订阅与首个有效状态帧。
        main.removeCallbacks(connectTimeoutRunnable);
        main.postDelayed(connectTimeoutRunnable, 10000);
        prepareForVehicle(); // 先发起 BLE 连接，再请求定位，避免定位注册挡住连接请求
    }

    private final BluetoothGattCallback gattCb = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
            main.post(() -> handleConnectionState(g, status, newState));
        }

        private void handleConnectionState(BluetoothGatt g, int status, int newState) {
            boolean fromStandby = g == standbyGatt;
            if (g == standbyGatt && !promoteStandbyConnection(g, status, newState)) return;
            // 旧 GATT 的回调不能影响当前这次连接。
            if (g != gatt) {
                try { g.close(); } catch (Exception ignored) {}
                return;
            }
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    retryBleAttempt(g, "link failed status=" + status);
                    return;
                }
                if (linkReadyElapsed >= 0) return; // 重复连接回调不重复发现或续期
                linkReadyElapsed = SystemClock.elapsedRealtime();
                Log.i(BLE_LOG, "GATT linked connectMs=" + (linkReadyElapsed - connectStartedElapsed));
                main.removeCallbacks(connectTimeoutRunnable);
                main.postDelayed(connectTimeoutRunnable, FIRST_FRAME_TIMEOUT_MS);
                emitStatus(lstr(R.string.st_connected_discover));
                try {
                    if (!g.discoverServices()) retryBleAttempt(g, "service discovery not started");
                    else if (fromStandby) prepareForVehicle();
                } catch (SecurityException | IllegalStateException e) {
                    retryBleAttempt(g, "service discovery failed: " + e.getClass().getSimpleName());
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                if (g == connectAttemptGatt) {
                    retryBleAttempt(g, "disconnected before first frame status=" + status);
                    return;
                }
                deviceConnected = false;
                lastFrameTime = 0;
                connectAttemptGatt = null;
                if (disconnectedSinceMs <= 0) disconnectedSinceMs = System.currentTimeMillis();
                emitConnection();
                emitStatus(lstr(R.string.st_disconnected));
                emitLog(lstr(R.string.log_gatt_disconnected, status));
                main.removeCallbacks(connectTimeoutRunnable);
                main.removeCallbacks(statusStreamWatchdog);
                try { g.close(); } catch (Exception ignored) {}
                if (g == gatt) gatt = null;
                clearIdlePreparation();
                rescheduleMonitor();
                // 已收到过车速的连接，无论断开状态码，均立即恢复扫描。
                // 只有未收到首帧的失败尝试才退避，避免重复启动扫描被限流。
                ensureBoundScan();
            }
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt g, int status) {
            main.post(() -> {
                if (g != gatt || g != connectAttemptGatt) return;
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    retryBleAttempt(g, "service discovery status=" + status);
                    return;
                }
                subscribeToTelemetry(g);
            });
        }

        @Override
        public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor descriptor, int status) {
            if (!UUID.fromString(C2Protocol.CCCD_UUID).equals(descriptor.getUuid())) return;
            main.post(() -> {
                if (g != gatt || g != connectAttemptGatt) return;
                if (status != BluetoothGatt.GATT_SUCCESS) retryBleAttempt(g, "CCCD write status=" + status);
                else Log.i(BLE_LOG, "status notifications subscribed linkMs="
                        + (SystemClock.elapsedRealtime() - linkReadyElapsed));
            });
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
            if (g != gatt) return; // 旧连接的迟到帧不得触发绑定确认/遥测
            byte[] v = c.getValue();
            if (v != null) {
                byte[] frame = v.clone();
                // 与 1Hz 定时器和 GPS 同线程，避免起步累计/状态切换在两个线程交错。
                main.post(() -> { if (g == gatt) onFrame(frame); });
            }
        }
    };

    private void subscribeToTelemetry(BluetoothGatt g) {
        try {
            BluetoothGattService svc = g.getService(UUID.fromString(C2Protocol.SERVICE_UUID));
            BluetoothGattCharacteristic c = svc == null ? null
                    : svc.getCharacteristic(UUID.fromString(C2Protocol.NOTIFY_UUID));
            BluetoothGattDescriptor d = c == null ? null : c.getDescriptor(UUID.fromString(C2Protocol.CCCD_UUID));
            if (d == null) {
                emitStatus(lstr(R.string.st_service_mismatch));
                retryBleAttempt(g, "status characteristic or CCCD missing");
            } else if (!g.setCharacteristicNotification(c, true)
                    || !d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) || !g.writeDescriptor(d)) {
                retryBleAttempt(g, "status notification subscription not started");
            }
        } catch (SecurityException | IllegalStateException e) {
            retryBleAttempt(g, "subscription failed: " + e.getClass().getSimpleName());
        }
    }

    private final Runnable statusStreamWatchdog = new Runnable() {
        @Override public void run() {
            BluetoothGatt active = gatt;
            if (active == null || !deviceConnected) return;
            long remaining = STATUS_STREAM_TIMEOUT_MS - (SystemClock.elapsedRealtime() - lastStatusElapsed);
            if (remaining > 0) main.postDelayed(this, remaining);
            else retryBleAttempt(active, "status stream timed out");
        }
    };

    private void onFirstStatusFrame(long elapsed) {
        connectAttemptGatt = null;
        main.removeCallbacks(connectTimeoutRunnable);
        deviceConnected = true;
        reconnecting = false;
        disconnectedSinceMs = 0;
        disconnectGraceUntilMs = 0;
        main.removeCallbacks(statusStreamWatchdog);
        main.postDelayed(statusStreamWatchdog, STATUS_STREAM_TIMEOUT_MS);
        Log.i(BLE_LOG, "first status frame connectMs=" + (elapsed - connectStartedElapsed)
                + " linkMs=" + (elapsed - linkReadyElapsed));
        emitConnection();
        emitStatus(lstr(R.string.st_monitoring));
    }

    private void onFrame(byte[] raw) {
        long now = System.currentTimeMillis();
        long elapsed = SystemClock.elapsedRealtime();
        // 重复帧会被 parser 过滤掉，但车还在发数据：先按 CRC 刷新“BLE 新鲜”时间，
        // 否则静止时会被误判为 BLE 失联并切到 GPS 漂移速度。
        byte[] decoded = C2Protocol.slipDecode(raw);
        C2StatusFrame f = parser.parseDecoded(decoded, now);
        boolean crcValid = parser.lastCrcValid();
        if (crcValid) lastFrameTime = now; // 复用 parser 的 CRC 结果，只算一次
        if (crcValid) lastStatusElapsed = elapsed;
        if (f != null && connectAttemptGatt != null) onFirstStatusFrame(elapsed);
        // 帧处理和绑定超时均在主线程；首次有效 0x86 帧立即确认绑定。
        // 用 crcValid 而非 f != null，静止车重复帧也能确认。
        if (crcValid && pendingBindAddress != null) confirmBindingIfPending();
        if (f == null) {
            if (crcValid) {
                // 重复速度帧也是实测数据；去重不能令起步确认停摆。
                if (state == RecordingState.IDLE) {
                    cacheStartupSample(now, elapsed);
                    evaluateAutoStart(lastSpeed, elapsed);
                }
                updateRecordingWakeLock();
                refreshGpsDemand(false);
                rescheduleMonitor();
            }
            return;
        }
        lastBattery = f.batteryPct;
        lastPulse = f.pulseRaw;
        lastSource = "BLE";
        lastSpeed = f.speedKmh;
        updateRecordingWakeLock();
        // 最高速只在 tick() 内按本次骑行状态与采用的速度源更新
        if (RideMath.stateAllowsTick(state.name())) {
            tick(f.speedKmh, "BLE", now);
        } else if (state == RecordingState.IDLE) {
            cacheStartupSample(now, elapsed);
            evaluateAutoStart(f.speedKmh, elapsed);
        }
        refreshGpsDemand(false);
        rescheduleMonitor();
        emitTelemetry();
    }

    private void cacheStartupSample(long now, long elapsed) {
        if (state != RecordingState.IDLE || !deviceConnected || !autoRecordEnabled) {
            startupBuffer.clear();
            return;
        }
        if (lastFrameTime <= 0 || now - lastFrameTime < 0 || now - lastFrameTime > 5000) return;
        if (lastSpeed > RideMath.PAUSE_KMH) {
            if (!startupMovingLogged) {
                startupMovingLogged = true;
                Log.i(BLE_LOG, "startup first moving frame speedKmh=" + lastSpeed);
            }
            gpsPreparationUntilElapsed = elapsed + BackgroundRecordingPolicy.GPS_ACQUISITION_MS;
        }
        boolean freshGps = lastGpsFixMs > 0 && now - lastGpsFixMs >= 0 && now - lastGpsFixMs <= 10_000;
        startupBuffer.add(new RideStartBuffer.Sample(now, elapsed, lastSpeed,
                freshGps ? lastLat : null, freshGps ? lastLng : null,
                freshGps ? lastAccuracy : null, freshGps ? (float) (gpsSpeedKmh / 3.6) : null,
                Math.max(0, lastBattery), Math.max(0, lastPulse)));
    }

    private void updateRecordingWakeLock() {
        boolean needed = connectAttemptGatt != null || BackgroundRecordingPolicy.needsCpu(state.name(), pauseReason,
                autoRecordEnabled, autoStopPending, deviceConnected, lastSpeed,
                lastFrameTime > 0 ? System.currentTimeMillis() - lastFrameTime : -1);
        if (!needed) {
            if (recordingWakeLock != null && recordingWakeLock.isHeld()) recordingWakeLock.release();
            return;
        }
        if (recordingWakeLock == null) {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm == null) return;
            recordingWakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "c2monitor:ride");
            recordingWakeLock.setReferenceCounted(false);
        }
        long now = SystemClock.elapsedRealtime();
        if (!recordingWakeLock.isHeld() || now - lastWakeRenewElapsed >= 60_000) {
            recordingWakeLock.acquire(120_000); // 有上限；只在起步确认/活动行程期间续期
            lastWakeRenewElapsed = now;
        }
    }

    private void startGps() { startGps(false); }

    private boolean ensureLocationForeground(boolean visibleActivity) {
        boolean fine = checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        boolean background = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
                || checkSelfPermission(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        if (!fine || (!locationForeground && !BackgroundRecordingPolicy.canStartLocation(
                Build.VERSION.SDK_INT, fine, background, visibleActivity))) {
            locationPermissionBlocked = true;
            updateNotification();
            Log.w("C2Recorder", "GPS unavailable: grant precise/always location or open the app");
            return false;
        }
        try {
            if (!locationForeground && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, buildNotification(lastNotificationText),
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                                | ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
            }
            locationForeground = true;
            locationPermissionBlocked = false;
            return true;
        } catch (SecurityException | IllegalStateException e) {
            locationPermissionBlocked = true;
            updateNotification();
            Log.w("C2Recorder", "Location foreground capability unavailable", e);
            return false;
        }
    }

    private void startGps(boolean visibleActivity) {
        if (!gpsNeeded()) return;
        long now = SystemClock.elapsedRealtime();
        if (!(visibleActivity && !gpsStarted)
                && !BackgroundRecordingPolicy.shouldRestartGps(now, lastGpsRequestElapsed,
                lastGpsFixElapsed, gpsStarted, true)) return;
        lastGpsRequestElapsed = now;
        if (!ensureLocationForeground(visibleActivity)) return;
        LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) return;
        try {
            // request 成功只代表注册成功，不代表过夜后仍在回调。陈旧订阅先移除再注册。
            if (gpsStarted) lm.removeUpdates(locListener);
            gpsStarted = false;
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, GPS_MIN_MS, 0f,
                    locListener, Looper.getMainLooper());
            gpsStarted = true;
            locationPermissionBlocked = false;
            updateNotification();
            Log.i("C2Recorder", "GPS subscription registered");
        } catch (SecurityException | IllegalStateException e) {
            gpsStarted = false;
            locationPermissionBlocked = e instanceof SecurityException;
            updateNotification();
            Log.w("C2Recorder", "GPS registration failed; will retry", e);
        }
    }

    private void stopGps() {
        boolean wasStarted = gpsStarted;
        if (gpsStarted) {
            LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
            if (lm != null) { try { lm.removeUpdates(locListener); } catch (SecurityException ignored) {} }
            Log.i("C2Recorder", "GPS subscription stopped: standby");
        }
        gpsStarted = false;
        lastGpsRequestElapsed = -1;
        lastGpsFixElapsed = -1;
        lastGpsFixMs = 0;
        lastLat = null; lastLng = null; lastAccuracy = null;
        lastTrackLat = null; lastTrackLng = null; lastTrackFixMs = 0;
        gpsEma = -1; gpsSpeedKmh = 0;
        locationPermissionBlocked = false;
        if (wasStarted) emitTelemetry(); // 进入待机时同步清除界面上的旧定位状态
        else updateNotification();
    }

    private final LocationListener locListener = new LocationListener() {
        @Override public void onLocationChanged(Location loc) { onGps(loc); }
        @Override public void onStatusChanged(String s, int i, Bundle b) {}
        @Override public void onProviderEnabled(String s) { startGps(); }
        @Override public void onProviderDisabled(String s) {
            lastGpsFixMs = 0;
            lastGpsFixElapsed = -1;
            emitTelemetry();
        }
    };

    private void onGps(Location loc) {
        if (!gpsStarted || !gpsNeeded()) return; // 停止订阅后到达的旧回调不再写入缓存
        long fixElapsed = loc.getElapsedRealtimeNanos() / 1_000_000L;
        long age = SystemClock.elapsedRealtime() - fixElapsed;
        if (age < 0 || age > 10_000) return; // 迟到的缓存定位不能冒充本次骑行的实时坐标
        lastGpsFixElapsed = fixElapsed;
        long now = System.currentTimeMillis();
        float accuracy = loc.getAccuracy();
        double raw = loc.hasSpeed() ? loc.getSpeed() * 3.6 : 0;
        double lat = loc.getLatitude(), lng = loc.getLongitude();

        // 显示用：任何定位都记录，不做精度门槛，让用户看到“位置数据正常”。
        lastLat = lat;
        lastLng = lng;
        lastAccuracy = accuracy;
        lastGpsFixMs = now - age;

        // 轨迹用：严格过滤，低精度/静止抖动/异常速度的点不进入轨迹采样。
        boolean trackOk = true;
        if (lastTrackLat != null && lastTrackLng != null && lastTrackFixMs > 0) {
            float movedM = (float) RideMath.haversineMeters(lastTrackLat, lastTrackLng, lat, lng);
            double implied = movedM * 3.6 / Math.max(1000, now - lastTrackFixMs);
            trackOk = com.example.c2monitor.domain.GpsStatus.trackAcceptable(accuracy, movedM, implied);
        } else {
            trackOk = accuracy <= RideMath.GPS_ACCURACY_MAX_M;
        }
        if (trackOk) {
            lastTrackLat = lat;
            lastTrackLng = lng;
            lastTrackFixMs = now;
            // 只用被质量过滤接受的轨迹点参与远离判定，避免同一个旧点反复累计。
            evaluateAwayVehicle(lat, lng, accuracy, now);
        }
        // 样本坐标由 tick 写样本时读取 lastLat/lastLng（任意新鲜 fix），不在这里覆盖最新样本：
        // 每次 fix 都覆盖会造成样本时间戳与坐标时刻错配，也会把低精度漂移点写进 GPX/CSV。

        if (gpsEma < 0) gpsEma = raw; else gpsEma = RideMath.ema(gpsEma, raw, 0.3);
        gpsSpeedKmh = gpsEma; // 仅作停稳判定与样本记录辅助，绝不作为速度来源
        // 速度来源只认 BLE：GPS 回调不覆盖 lastSpeed，也不触发 tick 积分。
        // 这样断连后速度来源只会是 BLE 或 NONE，不会出现 GPS 来源。
        emitTelemetry();
    }

    /**
     * 远离车辆：停稳满 15 秒后“武装”并把当前位置记为车辆位置；之后用户步行离开时，
     * 即使 GPS 速度让停稳计时归零，武装状态仍保留，直到车速达到骑行阈值才解除。
     */
    private void evaluateAwayVehicle(double lat, double lng, float accuracy, long now) {
        // 远离车辆只在自动记录功能开启时生效，且两种暂停都允许被它结束。
        if (!autoRecordEnabled) { resetAway(); return; }
        if (state != RecordingState.RECORDING && state != RecordingState.PAUSED) {
            resetAway();
            return;
        }
        // BLE 还连着说明人就在车旁，不能判“远离”；也避免 6–7 km/h 慢骑被误结束。
        if (deviceConnected) { awayArmed = false; awayAnchorLat = null; awayAnchorLng = null; resetAway(); return; }
        if (!awayArmed) {
            // 必须先停稳一段时间，避免正常向前骑离起点越来越远被误判。
            if (autoStopHeldMs >= AutoRideLogic.AWAY_STOP_ANCHOR_MS) {
                awayArmed = true;
                awayAnchorLat = lat; awayAnchorLng = lng; // 停稳位置才是车辆位置
                resetAway();
            }
            return;
        }
        if (awayAnchorLat == null || awayAnchorLng == null) {
            awayAnchorLat = lat; awayAnchorLng = lng;
            resetAway();
            return;
        }
        if (accuracy > RideMath.GPS_ACCURACY_MAX_M) { resetAway(); return; } // 信号差时不做远离判断
        double distM = RideMath.haversineMeters(awayAnchorLat, awayAnchorLng, lat, lng);
        validAwayPoints++;
        if (distM < AutoRideLogic.AWAY_METERS) {
            awayHeldMs = 0;
            validAwayPoints = 0;
        } else {
            long dt = lastAwayCheckMs > 0 ? Math.min(5000, now - lastAwayCheckMs) : 1000;
            awayHeldMs += dt;
        }
        lastAwayCheckMs = now;
        if (AutoRideLogic.isAway(distM, awayHeldMs, validAwayPoints,
                accuracy <= RideMath.GPS_ACCURACY_MAX_M)) {
            emitStatus(lstr(R.string.st_away_finish));
            finishRecording("AUTO");
        }
    }

    private void resetAway() {
        awayHeldMs = 0; validAwayPoints = 0; lastAwayCheckMs = 0;
    }

    /** 1Hz 聚合 tick：BLE 距上次 >5 秒则由 GPS 接管；否则以 BLE 为准。 */
    private synchronized void tick(double speed, String source, long now) {
        if (!RideMath.stateAllowsTick(state.name())) return;
        long dt = lastFrameTime > 0 ? Math.min(5000, now - lastFrameTime) : 1000;
        // 使用独立 tick 时间避免 BLE 帧稀疏造成的长间隔
        if (tickLastMs > 0) dt = Math.min(5000, now - tickLastMs); // 卡顿间隙不一次性灌入计时
        tickLastMs = now;
        lastTickCallMs = now;

        boolean moving = speed > RideMath.PAUSE_KMH;

        if (state == RecordingState.RECORDING) {
            double dKm = RideMath.distanceDeltaKm(speed, dt);
            tripKm += dKm;
            // elapsedMs 在 finish 时用 wall-clock 重算，这里不再逐 tick 累加
            if (speed > maxSpeed) maxSpeed = speed;
            if (moving) {
                movingMs += dt;
                speedSum += speed;
                speedSamples++;
                lowSpeedMs = 0;
                highSpeedMs += dt;
            } else {
                lowSpeedMs += dt;
                highSpeedMs = 0;
            }

            sourceBits = AutoRideLogic.addSource(sourceBits, source);

            int bat = lastBattery >= 0 ? lastBattery : 0;
            int pul = lastPulse >= 0 ? lastPulse : 0;
            // 样本坐标用“任意新鲜 fix”（lastGpsFixMs），不要用严格轨迹过滤后的 lastTrackFixMs：
            // 位移<3m 的点会被严格过滤丢掉，但它仍是真实定位，不该让样本坐标整列为空。
            boolean trackFresh = lastGpsFixMs > 0 && now - lastGpsFixMs <= 10000;
            repo.addSample(activeRideId, now, speed, source,
                    trackFresh ? lastLat : null, trackFresh ? lastLng : null,
                    trackFresh ? lastAccuracy : null, (float) (gpsSpeedKmh / 3.6),
                    bat, pul, moving);

            if (RideMath.shouldPause(speed, lowSpeedMs)) {
                state = RecordingState.PAUSED;
                pauseReason = "AUTO";
                if (activeRideId > 0) repo.setPauseReason(activeRideId, pauseReason);
                emitState();
                updateNotification();
            }
            updateAutoStop(speed, source, now, dt, true);
        } else if (state == RecordingState.PAUSED) {
            // 暂停态只检测恢复，不积分、不落库、不计最高速。
            if (moving) lowSpeedMs = 0; else lowSpeedMs += dt;
            // 恢复必须 >2 km/h 持续 5 秒，1 km/h 的溜车不能算。
            if (speed > RideMath.RESUME_KMH) highSpeedMs += dt; else highSpeedMs = 0;
            // 手动暂停不允许被“停稳”自动结束；只有自动暂停才走停稳收尾。
            boolean allowStopFinish = "AUTO".equals(pauseReason);
            updateAutoStop(speed, source, now, dt, allowStopFinish);
            if (deviceConnected && AutoRideLogic.canResumeAutomatically(pauseReason)
                    && RideMath.shouldResume(speed, highSpeedMs)) {
                resumeFromPause();
            }
        }
    }

    /** BLE 断开达到 20 秒即自动结束并保存（用户确认：不要求停稳）。 */
    private void checkDisconnectFinish() {
        if (!autoRecordEnabled || deviceConnected || disconnectedSinceMs <= 0) return;
        if (System.currentTimeMillis() < disconnectGraceUntilMs) return; // 恢复后的重连宽限
        // 记录中和自动暂停都可结束；手动暂停只允许用户自己或远离规则收尾。
        boolean canFinish = state == RecordingState.RECORDING
                || (state == RecordingState.PAUSED && "AUTO".equals(pauseReason));
        if (!canFinish) return;
        if (System.currentTimeMillis() - disconnectedSinceMs < AutoRideLogic.DISCONNECT_FINISH_MS) return;
        emitStatus(lstr(R.string.st_disconnect_finish));
        finishRecording("AUTO");
    }

    /**
     * 停稳计时与自动结束判定，RECORDING / PAUSED 共用。
     * BLE 新鲜时以 BLE 为准，避免 GPS 静止漂移重置计时；allowFinish=false 时只累计不触发。
     */
    private void updateAutoStop(double speed, String source, long now, long dt, boolean allowFinish) {
        boolean bleFreshForStop = lastFrameTime > 0 && now - lastFrameTime <= 5000
                && "BLE".equals(source);
        boolean gpsFreshForStop = lastGpsFixMs > 0 && now - lastGpsFixMs <= 10000;
        // 两个来源都没有新鲜数据时不能推断“停稳”，也不能用 GPS 的 0 当 0 速度。
        if (!bleFreshForStop && !gpsFreshForStop) { autoStopHeldMs = 0; return; }
        double stopSpeedKmh = bleFreshForStop ? speed : gpsSpeedKmh;
        autoStopHeldMs = autoRecordEnabled && stopSpeedKmh <= AutoRideLogic.AUTO_STOP_KMH
                ? autoStopHeldMs + dt : 0;
        // 已弹出“即将结束”但车又动起来：撤销倒计时，避免把一段骑行拆成两段。
        if (autoStopPending && stopSpeedKmh > AutoRideLogic.AUTO_STOP_KMH) {
            cancelConfirmNotification();
        }
        // 真正骑起来才解除远离武装；步行离开（<8 km/h）保持武装，继续累计距离。
        if (speed >= AutoRideLogic.AUTO_START_KMH) {
            awayArmed = false;
            awayAnchorLat = null; awayAnchorLng = null;
            resetAway();
        }
        if (allowFinish && autoRecordEnabled && !autoStopPending
                && AutoRideLogic.shouldAutoStop(stopSpeedKmh, autoStopHeldMs)) {
            requestAutoFinish();
        }
    }

    /** 待机态：BLE 速度达标并持续 10 秒则自动开始记录。 */
    private void evaluateAutoStart(double speedKmh, long now) {
        if (!autoRecordEnabled || !deviceConnected) {
            autoStart.reset();
            return;
        }
        boolean wasPending = autoStart.isPending();
        long heldMs = autoStart.observe(speedKmh, now);
        if (autoStart.isPending() && (!wasPending || heldMs == 0)) {
            Log.i(BLE_LOG, "auto-start candidate" + (wasPending ? " after frame gap" : ""));
        } else if (wasPending && !autoStart.isPending()) {
            Log.i(BLE_LOG, "auto-start reset below speed threshold");
        }
        if (AutoRideLogic.shouldAutoStart(speedKmh, heldMs, deviceConnected, autoRecordEnabled)) {
            Log.i(BLE_LOG, "auto-start confirmed heldMs=" + heldMs);
            startRecordingWithOrigin("AUTO");
            autoStart.reset();
            emitStatus(lstr(R.string.st_auto_start));
        }
    }

    private long tickLastMs;
    private long lastTickCallMs;

    private void startRecording() {
        // 手动按钮始终可继续：手动暂停和自动暂停都允许手动恢复。
        startRecordingWithOrigin("MANUAL");
    }

    /** 从暂停恢复到记录中：自动恢复、手动继续、通知继续三条路径共用。 */
    private void resumeFromPause() {
        cancelConfirmNotification();
        state = RecordingState.RECORDING;
        pauseReason = "NONE";
        if (activeRideId > 0) repo.setPauseReason(activeRideId, pauseReason);
        lowSpeedMs = 0;
        highSpeedMs = 0;
        autoStopHeldMs = 0;
        autoStart.reset();
        tickLastMs = System.currentTimeMillis();
        updateRecordingWakeLock();
        emitState();
        updateNotification();
    }

    private void startRecordingWithOrigin(String origin) {
        // BLE 回调线程没有 Looper，LocationManager 与状态读写统一切回主线程。
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post(() -> startRecordingWithOrigin(origin));
            return;
        }
        if (state == RecordingState.RECORDING) return;
        // 继续记录也必须有 BLE 连接，避免断连后只靠 GPS 空转。
        if (!deviceConnected) {
            emitStatus(lstr(R.string.st_not_connected_start));
            emitState();
            return;
        }
        if (state == RecordingState.PAUSED) {
            resumeFromPause();
            return;
        }
        long now = System.currentTimeMillis();
        rideOrigin = "AUTO".equals(origin) ? "AUTO" : "MANUAL";
        pauseReason = "NONE";
        if (!"AUTO".equals(rideOrigin)) startupBuffer.clear(); // 手动开始不回溯，暂停继续也不消费缓存
        RideStartBuffer.Batch startup = startupBuffer.drain(SystemClock.elapsedRealtime());
        if ("AUTO".equals(rideOrigin)) {
            Log.i(BLE_LOG, "buffered samples=" + startup.samples.size() + " leadMs="
                    + (startup.samples.isEmpty() ? 0 : now - startup.samples.get(0).timeMs));
        }
        long startMs = startup.samples.isEmpty() ? now : startup.samples.get(0).timeMs;
        activeRideId = startup.samples.isEmpty() ? repo.startRide(now, rideOrigin)
                : repo.startRideWithSamples(startMs, rideOrigin, startup.samples);
        if ("AUTO".equals(rideOrigin) && activeRideId > 0) Log.i(BLE_LOG, "auto-start persisted");
        state = RecordingState.RECORDING;
        rideStartTime = startMs;
        elapsedMs = 0; movingMs = 0; tripKm = 0; speedSum = 0; speedSamples = 0;
        maxSpeed = 0; lowSpeedMs = 0; highSpeedMs = 0; autoStopHeldMs = 0;
        awayHeldMs = 0; validAwayPoints = 0; lastAwayCheckMs = 0;
        // 锚点只由本次骑行开始后的第一条有效 GPS 点确定，避免沿用上一段骑行的旧位置。
        awayAnchorLat = null; awayAnchorLng = null;
        awayArmed = false;
        autoStopPending = false;
        disconnectedSinceMs = 0;
        tickLastMs = 0; sourceBits = "";
        if (!startup.samples.isEmpty()) {
            tripKm = startup.distanceKm;
            movingMs = startup.movingMs;
            maxSpeed = startup.maxSpeed;
            speedSum = startup.speedSum;
            speedSamples = startup.speedSamples;
            tickLastMs = startup.samples.get(startup.samples.size() - 1).timeMs;
            lastTickCallMs = tickLastMs;
            sourceBits = "B";
        }
        updateRecordingWakeLock();
        startGps();
        rescheduleMonitor();
        emitState();
        updateNotification();
    }

    private synchronized void pauseRecording() {
        if (state == RecordingState.RECORDING) {
            state = RecordingState.PAUSED;
            pauseReason = "MANUAL"; // 手动暂停优先：只能手动继续
            if (activeRideId > 0) repo.setPauseReason(activeRideId, pauseReason);
            cancelConfirmNotification(); // 撤掉已弹出的自动结束通知，避免它继续生效
            updateRecordingWakeLock();
            emitState();
            updateNotification();
        }
    }

    private void cancelConfirmNotification() {
        autoStopPending = false;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.cancel(NOTIF_AUTO_CONFIRM);
    }

    private void keepRidingAfterAutoStop() {
        if (!deviceConnected) {
            emitStatus(lstr(R.string.st_not_connected_resume));
            return;
        }
        cancelConfirmNotification();
        if (state == RecordingState.PAUSED) resumeFromPause();
        autoStopHeldMs = 0;
        emitStatus(lstr(R.string.st_keep_riding));
        updateNotification();
    }

    /** 停稳达到阈值：先通知，10 秒无操作后自动结束。 */
    private void requestAutoFinish() {
        autoStopPending = true;
        long stopMin = AutoRideLogic.AUTO_STOP_MS / 60000;
        long confirmSec = AutoRideLogic.CONFIRM_WINDOW_MS / 1000;
        emitStatus(lstr(R.string.st_stop_pending, stopMin, confirmSec));
        Intent finish = new Intent(this, RideRecorderService.class).setAction(ACTION_AUTO_FINISH);
        Intent keep = new Intent(this, RideRecorderService.class).setAction(ACTION_KEEP_RIDING);
        int flags = android.app.PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? android.app.PendingIntent.FLAG_IMMUTABLE : 0);
        android.app.PendingIntent piFinish = android.app.PendingIntent.getService(this, 1, finish, flags);
        android.app.PendingIntent piKeep = android.app.PendingIntent.getService(this, 2, keep, flags);
        Notification n;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            n = new Notification.Builder(this, CHANNEL_ALERT)
                    .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                    .setContentTitle(lstr(R.string.notif_alert_title))
                    .setContentText(lstr(R.string.notif_alert_text, stopMin, confirmSec))
                    .setOngoing(true)
                    .addAction(android.R.drawable.ic_menu_save, lstr(R.string.notif_action_finish), piFinish)
                    .addAction(android.R.drawable.ic_media_play, lstr(R.string.notif_action_continue), piKeep)
                    .build();
        } else {
            n = new Notification.Builder(this)
                    .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                    .setPriority(Notification.PRIORITY_HIGH)
                    .setDefaults(Notification.DEFAULT_ALL)
                    .setContentTitle(lstr(R.string.notif_alert_title))
                    .setContentText(lstr(R.string.notif_alert_text, stopMin, confirmSec))
                    .setOngoing(true)
                    .addAction(android.R.drawable.ic_menu_save, lstr(R.string.notif_action_finish), piFinish)
                    .addAction(android.R.drawable.ic_media_play, lstr(R.string.notif_action_continue), piKeep)
                    .build();
        }
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(NOTIF_AUTO_CONFIRM, n);
        main.postDelayed(() -> {
            if (autoStopPending) {
                if (nm != null) nm.cancel(NOTIF_AUTO_CONFIRM);
                finishRecording("AUTO");
            }
        }, AutoRideLogic.CONFIRM_WINDOW_MS);
    }

    private void finishRecording() {
        finishRecording("MANUAL"); // 默认手动结束，自动路径显式传 AUTO
    }

    private synchronized void finishRecording(String reason) {
        cancelConfirmNotification(); // 结束流程统一撤销残留的“自动结束”通知
        if (state == RecordingState.IDLE || state == RecordingState.FINISHED) return;
        long endMs = System.currentTimeMillis();
        saveFinishedRide(endMs, sourceBits, reason);
        activeRideId = -1;
        // 回到 IDLE：同一会话内可继续自动识别下一段骑行。
        state = RecordingState.IDLE;
        autoStopPending = false;
        autoStopHeldMs = 0;
        autoStart.reset(); // 手动结束后不允许下一帧立刻自动重开
        awayHeldMs = 0; validAwayPoints = 0; awayArmed = false;
        awayAnchorLat = null; awayAnchorLng = null;
        disconnectedSinceMs = 0;
        lastTrackLat = null; lastTrackLng = null; // 清除旧轨迹点，避免下一段误用
        gpsPreparationUntilElapsed = 0;
        startupBuffer.clear();
        startupMovingLogged = false;
        parser.reset();
        stopGps();
        resetRideMetrics(); // 通知和实时页不再显示上一段的里程/时长
        updateRecordingWakeLock();
        rescheduleMonitor();
        emitState();
        emitTelemetry(); // 断连结束后也刷新实时页，避免残留上一段数据
        ensureBoundScan(); // 已有扫描或正在重连时不重启，缺失时立即补上
        Log.i(BLE_LOG, "ride finished scan=" + scanning + " linking=" + (connectAttemptGatt != null));
        emitLog(lstr(R.string.ride_saved));
    }

    /** 正常结束与进程恢复共用的落库收尾：经过时长 = wall-clock，移动时长 = tick 累加。 */
    private void saveFinishedRide(long endMs, String bits, String endReason) {
        long wallElapsedMs = rideStartTime > 0 ? Math.max(0, endMs - rideStartTime) : elapsedMs;
        repo.finishRide(activeRideId, endMs, wallElapsedMs, movingMs, tripKm * 1000,
                AutoRideLogic.sourceLabel(bits),
                RideMath.avgElapsedKmh(tripKm, wallElapsedMs),
                RideMath.avgMovingKmh(tripKm, movingMs), maxSpeed, endReason);
    }

    /** 结束保存后清空内存累计，避免 IDLE 通知和实时页残留上一段数据。 */
    private void resetRideMetrics() {
        tripKm = 0; movingMs = 0; maxSpeed = 0; speedSum = 0; speedSamples = 0;
        rideStartTime = 0; elapsedMs = 0; sourceBits = "";
        gpsEma = -1; lastSpeed = 0; lastSource = "NONE"; // 下一段不继承上一段的速度残留
    }

    private void emitTelemetry() {
        Intent i = telemetryIntent();
        i.putExtra(EXTRA_EVENT, EVENT_FRAME);
        i.putExtra(EXTRA_BATTERY, lastBattery);
        i.putExtra(EXTRA_SPEED, lastSpeed);
        i.putExtra(EXTRA_TRIP, tripKm);
        i.putExtra(EXTRA_TIME, state == RecordingState.RECORDING || state == RecordingState.PAUSED ? movingMs : 0);
        boolean active = state == RecordingState.RECORDING || state == RecordingState.PAUSED;
        i.putExtra(EXTRA_ELAPSED, active && rideStartTime > 0
                ? Math.max(0, System.currentTimeMillis() - rideStartTime) : 0);
        i.putExtra(EXTRA_PULSE, lastPulse);
        i.putExtra(EXTRA_AVG, speedSamples > 0 ? speedSum / speedSamples : 0);
        boolean gpsReady = lastLat != null && lastLng != null && lastGpsFixMs > 0;
        i.putExtra(EXTRA_GPS_READY, gpsReady);
        i.putExtra(EXTRA_GPS_LAT, gpsReady ? lastLat : 0.0);
        i.putExtra(EXTRA_GPS_LNG, gpsReady ? lastLng : 0.0);
        i.putExtra(EXTRA_GPS_ACCURACY, gpsReady && lastAccuracy != null ? lastAccuracy : -1f);
        i.putExtra(EXTRA_GPS_AGE, gpsReady ? System.currentTimeMillis() - lastGpsFixMs : -1L);
        sendBroadcast(i);
        updateNotification();
    }

    private void emitStatus(String s) {
        lastStatusText = s; // QUERY_STATE 用它补发，界面重建后不会停在默认“未连接”
        updateNotification(); // 状态变化即时刷新通知栏（含连接状态）
        Intent i = telemetryIntent();
        i.putExtra(EXTRA_EVENT, EVENT_STATUS);
        i.putExtra(EXTRA_STATUS, s);
        sendBroadcast(i);
    }

    /** 补发最近一次状态：Activity 重建/回前台时状态文案与扫描动画靠它校准。 */
    private void emitLastStatus() {
        if (lastStatusText != null) emitStatus(lastStatusText);
    }

    /** 同进程内广播：显式限定包名，避免隐式广播被其他应用接收。 */
    private Intent telemetryIntent() {
        return new Intent(ACTION_TELEMETRY).setPackage(getPackageName());
    }

    private void emitLog(String s) {
        Intent i = telemetryIntent();
        i.putExtra(EXTRA_EVENT, "log");
        i.putExtra(EXTRA_LOG, s);
        sendBroadcast(i);
    }

    private void emitConnection() {
        Intent i = telemetryIntent();
        i.putExtra(EXTRA_EVENT, EVENT_CONNECTION);
        i.putExtra(EXTRA_CONNECTED, deviceConnected);
        sendBroadcast(i);
    }

    private void emitState() {
        recordingNow = state == RecordingState.RECORDING || state == RecordingState.PAUSED;
        Intent i = telemetryIntent();
        i.putExtra(EXTRA_EVENT, EVENT_STATE);
        i.putExtra(EXTRA_STATE, state.name());
        sendBroadcast(i);
    }
}
