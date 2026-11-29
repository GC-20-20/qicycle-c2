package com.example.c2monitor.service;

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
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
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

import java.util.Locale;
import java.util.UUID;

/**
 * 前台记录服务：BLE 只读订阅 + GPS + 1Hz 骑行记录。
 * 保持原仪表的扫描/连接/订阅/5s 重连/15s 扫描超时语义；只增加记录，不写车辆。
 */
public class RideRecorderService extends Service {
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

    private static final int NOTIF_ID = 1001;
    private static final String CHANNEL = "c2_ride";
    private static final long GPS_MIN_MS = 1000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final C2FrameParser parser = new C2FrameParser();
    private RideRepository repo;

    private BluetoothLeScanner scanner;
    private BluetoothGatt gatt;
    private String targetAddress;
    private boolean scanning;
    private boolean deviceConnected;

    private RecordingState state = RecordingState.IDLE;
    private long activeRideId = -1;
    private long rideStartTime, lastFrameTime, elapsedMs, movingMs, lowSpeedMs, highSpeedMs;
    private double tripKm, speedSum, maxSpeed;
    private int speedSamples;
    private double lastSpeed;
    private String lastSource = "NONE";
    private String sourceBits = "";

    private Double lastLat, lastLng; // 显示用：任意定位
    private Float lastAccuracy;
    private long lastGpsFixMs;
    private Double lastTrackLat, lastTrackLng; // 轨迹用：严格过滤后的定位
    private long lastTrackFixMs;
    private double gpsSpeedKmh;
    private int lastBattery = -1, lastPulse = -1;
    private double gpsEma = -1;

    private boolean gpsStarted;

    @Override
    public void onCreate() {
        super.onCreate();
        repo = new RideRepository(this);
        createChannel();
        startForeground(NOTIF_ID, buildNotification("待机 · 未开始记录"));
        recoverActiveRide();
        startGps(); // 服务启动即开始定位，不必等到开始记录
        startBle();
        main.postDelayed(new Runnable() {
            @Override public void run() {
                if ((state == RecordingState.RECORDING || state == RecordingState.PAUSED) && deviceConnected) {
                    emitTelemetry();
                }
                main.postDelayed(this, 1000);
            }
        }, 1000);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null) {
            String a = intent.getAction();
            if (ACTION_START.equals(a)) startRecording();
            else if (ACTION_PAUSE.equals(a)) pauseRecording();
            else if (ACTION_FINISH.equals(a)) finishRecording();
        }
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onDestroy() {
        stopGps();
        if (gatt != null) { try { gatt.disconnect(); gatt.close(); } catch (Exception ignored) {} }
        super.onDestroy();
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "C2 骑行记录", NotificationManager.IMPORTANCE_LOW);
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.createNotificationChannel(ch);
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

    private void updateNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(NOTIF_ID, buildNotification(
                String.format(Locale.US, "%s · %.2f km · %d:%02d",
                        state.name(), tripKm, (int) (movingMs / 60000), (int) (movingMs / 1000) % 60)));
    }

    private void recoverActiveRide() {
        long id = repo.getActiveRideId();
        if (id > 0) {
            activeRideId = id;
            state = RecordingState.RECORDING;
            rideStartTime = repo.getRideStartMs(id);
            if (rideStartTime <= 0) rideStartTime = System.currentTimeMillis();
            // 从已落库样本重算累计，避免进程被杀后丢失之前的里程/最高速。
            // 经过时长必须始终以持久化的 start_ms 为唯一基准：样本可能还没开始落库（恢复早于第一次
            // 采样），样本时间跨度不能覆盖经过时长，否则会把空档和暂停时间误删。
            double[] agg = repo.recomputeAggregates(id);
            tripKm = agg[0]; movingMs = (long) agg[1];
            maxSpeed = agg[2]; speedSum = agg[3]; speedSamples = (int) agg[4];
            tickLastMs = System.currentTimeMillis();
            elapsedMs = rideStartTime > 0 ? Math.max(0, System.currentTimeMillis() - rideStartTime) : 0;
        }
    }

    private boolean hasBlePerms() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return checkSelfPermission(android.Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
                    && checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    private BluetoothAdapter adapter() {
        BluetoothManager m = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        return m == null ? null : m.getAdapter();
    }

    private void startBle() {
        if (!hasBlePerms()) { emitStatus("状态：等待蓝牙权限"); return; }
        BluetoothAdapter a = adapter();
        if (a == null || !a.isEnabled()) { emitStatus("状态：请先开启手机蓝牙"); return; }
        scanning = true;
        scanner = a.getBluetoothLeScanner();
        if (scanner == null) return;
        emitStatus("状态：扫描中…");
        scanner.startScan(scanCb);
        main.postDelayed(() -> {
            scanning = false;
            if (scanner != null) { try { scanner.stopScan(scanCb); } catch (Exception ignored) {} }
        }, 15000);
    }

    private final ScanCallback scanCb = new ScanCallback() {
        @Override
        public void onScanResult(int callbackType, ScanResult result) {
            BluetoothDevice d = result.getDevice();
            if (d == null || d.getName() == null) return;
            if (C2Protocol.TARGET_NAME.equals(d.getName()) && scanning) {
                scanning = false;
                if (scanner != null) { try { scanner.stopScan(scanCb); } catch (Exception ignored) {} }
                targetAddress = d.getAddress();
                emitLog("找到车辆 " + d.getName() + " [" + targetAddress + "]，连接中…");
                connect(d);
            }
        }
    };

    private void connect(BluetoothDevice device) {
        emitStatus("状态：连接中…");
        gatt = device.connectGatt(this, false, gattCb);
    }

    private final BluetoothGattCallback gattCb = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                deviceConnected = true;
                emitConnection();
                emitStatus("状态：已连接，发现服务…");
                g.discoverServices();
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                deviceConnected = false;
                emitConnection();
                emitStatus("状态：断开，5 秒后重连…");
                emitLog("GATT 断开 status=" + status + "，自动重连");
                try { g.close(); } catch (Exception ignored) {}
                if (g == gatt) gatt = null;
                main.postDelayed(() -> {
                    BluetoothAdapter a = adapter();
                    if (a != null && targetAddress != null && hasBlePerms()) {
                        try { connect(a.getRemoteDevice(targetAddress)); }
                        catch (Exception e) { emitLog("重连失败: " + e.getMessage()); }
                    }
                }, 5000);
            }
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt g, int status) {
            if (status != BluetoothGatt.GATT_SUCCESS) { emitLog("服务发现失败 status=" + status); return; }
            BluetoothGattService svc = g.getService(UUID.fromString(C2Protocol.SERVICE_UUID));
            if (svc == null) { emitStatus("状态：服务不匹配"); return; }
            BluetoothGattCharacteristic c = svc.getCharacteristic(UUID.fromString(C2Protocol.NOTIFY_UUID));
            if (c == null) return;
            g.setCharacteristicNotification(c, true);
            for (BluetoothGattDescriptor d : c.getDescriptors()) {
                if (UUID.fromString(C2Protocol.CCCD_UUID).equals(d.getUuid())) {
                    d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                    g.writeDescriptor(d);
                }
            }
            emitStatus("状态：监控中");
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
            byte[] v = c.getValue();
            if (v != null) onFrame(v);
        }
    };

    private void onFrame(byte[] raw) {
        long now = System.currentTimeMillis();
        C2StatusFrame f = parser.parse(raw, now);
        if (parser.lastHex() != null) emitLog("← " + parser.lastHex());
        if (f == null) return;
        lastBattery = f.batteryPct;
        lastPulse = f.pulseRaw;
        lastSource = "BLE";
        lastSpeed = f.speedKmh;
        lastFrameTime = now;
        // 最高速只在 tick() 内按本次骑行状态与采用的速度源更新
        if (RideMath.stateAllowsTick(state.name())) tick(f.speedKmh, "BLE", now);
        emitTelemetry();
    }

    private void startGps() {
        if (gpsStarted) return;
        LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) return;
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, GPS_MIN_MS, 0f, locListener);
            gpsStarted = true;
        } catch (SecurityException ignored) {}
    }

    private void stopGps() {
        if (!gpsStarted) return;
        LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (lm != null) { try { lm.removeUpdates(locListener); } catch (SecurityException ignored) {} }
        gpsStarted = false;
    }

    private final LocationListener locListener = new LocationListener() {
        @Override public void onLocationChanged(Location loc) { onGps(loc); }
        @Override public void onStatusChanged(String s, int i, Bundle b) {}
        @Override public void onProviderEnabled(String s) {}
        @Override public void onProviderDisabled(String s) {}
    };

    private void onGps(Location loc) {
        long now = System.currentTimeMillis();
        float accuracy = loc.getAccuracy();
        double raw = loc.hasSpeed() ? loc.getSpeed() * 3.6 : 0;
        double lat = loc.getLatitude(), lng = loc.getLongitude();

        // 显示用：任何定位都记录，不做精度门槛，让用户看到“位置数据正常”。
        lastLat = lat;
        lastLng = lng;
        lastAccuracy = accuracy;
        lastGpsFixMs = now;

        // 轨迹用：严格过滤，低精度/静止抖动/异常速度的点不进入轨迹采样。
        boolean trackOk = true;
        if (lastTrackLat != null && lastTrackLng != null && lastTrackFixMs > 0) {
            float movedM = (float) RideMath.haversineMeters(lastTrackLat, lastTrackLng, lat, lng);
            double implied = movedM * 3.6 / Math.max(1000, now - lastTrackFixMs);
            trackOk = com.example.c2monitor.domain.GpsStatus.trackAcceptable(accuracy, movedM, implied);
        } else {
            trackOk = accuracy <= 25f;
        }
        if (trackOk) {
            lastTrackLat = lat;
            lastTrackLng = lng;
            lastTrackFixMs = now;
        }

        if (gpsEma < 0) gpsEma = raw; else gpsEma = RideMath.ema(gpsEma, raw, 0.3);
        gpsSpeedKmh = gpsEma;

        boolean bleFresh = lastFrameTime > 0 && now - lastFrameTime <= 5000;
        if (bleFresh) { lastSource = "BLE"; lastSpeed = (lastSpeed > 0 ? lastSpeed : gpsSpeedKmh); }
        else { lastSource = "GPS"; lastSpeed = gpsSpeedKmh; }
        if (RideMath.stateAllowsTick(state.name())) tick(lastSpeed, lastSource, now);
        emitTelemetry();
    }

    /** 1Hz 聚合 tick：BLE 距上次 >5 秒则由 GPS 接管；否则以 BLE 为准。 */
    private void tick(double speed, String source, long now) {
        if (!RideMath.stateAllowsTick(state.name())) return;
        long dt = lastFrameTime > 0 ? now - lastFrameTime : 1000;
        // 使用独立 tick 时间避免 BLE 帧稀疏造成的长间隔
        if (tickLastMs > 0) dt = now - tickLastMs;
        tickLastMs = now;

        boolean moving = speed > 0.5;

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

            String src = sourceBits.length() < 3 ? (sourceBits + source).replace("BLE", "B").replace("GPS", "G") : sourceBits;
            sourceBits = src;

            int bat = lastBattery >= 0 ? lastBattery : 0;
            int pul = lastPulse >= 0 ? lastPulse : 0;
            boolean trackFresh = lastTrackFixMs > 0 && now - lastTrackFixMs <= 10000;
            repo.addSample(activeRideId, now, speed, source,
                    trackFresh ? lastTrackLat : null, trackFresh ? lastTrackLng : null,
                    trackFresh ? lastAccuracy : null, (float) (gpsSpeedKmh / 3.6),
                    bat, pul, moving);

            if (RideMath.shouldPause(speed, lowSpeedMs)) {
                state = RecordingState.PAUSED;
                emitState();
                updateNotification();
            }
        } else if (state == RecordingState.PAUSED) {
            // 暂停态只检测恢复，不积分、不落库、不计最高速
            if (moving) { lowSpeedMs = 0; highSpeedMs += dt; }
            else { lowSpeedMs += dt; highSpeedMs = 0; }
            if (RideMath.shouldResume(speed, highSpeedMs)) {
                state = RecordingState.RECORDING;
                lowSpeedMs = 0;
                highSpeedMs = 0;
                emitState();
                updateNotification();
            }
        }
    }

    private long tickLastMs;

    private void startRecording() {
        if (state == RecordingState.RECORDING) return;
        if (!deviceConnected) {
            emitStatus("状态：未连接 C2，不能开始记录");
            emitState();
            return;
        }
        if (state == RecordingState.PAUSED) {
            state = RecordingState.RECORDING;
            lowSpeedMs = 0;
            highSpeedMs = 0;
            tickLastMs = System.currentTimeMillis();
            emitState();
            updateNotification();
            return;
        }
        long now = System.currentTimeMillis();
        activeRideId = repo.startRide(now);
        state = RecordingState.RECORDING;
        rideStartTime = now;
        elapsedMs = 0; movingMs = 0; tripKm = 0; speedSum = 0; speedSamples = 0;
        maxSpeed = 0; lowSpeedMs = 0; highSpeedMs = 0; tickLastMs = 0; sourceBits = "";
        startGps();
        emitState();
        updateNotification();
    }

    private void pauseRecording() {
        if (state == RecordingState.RECORDING) {
            state = RecordingState.PAUSED;
            emitState();
            updateNotification();
        }
    }

    private void finishRecording() {
        if (state == RecordingState.IDLE || state == RecordingState.FINISHED) return;
        long endMs = System.currentTimeMillis();
        // 经过时长 = wall-clock（含暂停），移动时长 = tick 累加（不含暂停）
        long wallElapsedMs = rideStartTime > 0 ? Math.max(0, endMs - rideStartTime) : elapsedMs;
        double avgElapsed = RideMath.avgElapsedKmh(tripKm, wallElapsedMs);
        double avgMoving = RideMath.avgMovingKmh(tripKm, movingMs);
        repo.finishRide(activeRideId, endMs, wallElapsedMs, movingMs,
                tripKm * 1000, sourceBits.contains("B") && sourceBits.contains("G") ? "MIXED"
                        : (sourceBits.contains("B") ? "BLE" : "GPS"), avgElapsed, avgMoving, maxSpeed);
        activeRideId = -1;
        state = RecordingState.FINISHED;
        stopGps();
        emitState();
        emitLog("骑行已保存");
        updateNotification();
    }

    private void emitTelemetry() {
        Intent i = new Intent(ACTION_TELEMETRY);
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
        Intent i = new Intent(ACTION_TELEMETRY);
        i.putExtra(EXTRA_EVENT, EVENT_STATUS);
        i.putExtra(EXTRA_STATUS, s);
        sendBroadcast(i);
    }

    private void emitLog(String s) {
        Intent i = new Intent(ACTION_TELEMETRY);
        i.putExtra(EXTRA_EVENT, "log");
        i.putExtra(EXTRA_LOG, s);
        sendBroadcast(i);
    }

    private void emitConnection() {
        Intent i = new Intent(ACTION_TELEMETRY);
        i.putExtra(EXTRA_EVENT, EVENT_CONNECTION);
        i.putExtra(EXTRA_CONNECTED, deviceConnected);
        sendBroadcast(i);
    }

    private void emitState() {
        Intent i = new Intent(ACTION_TELEMETRY);
        i.putExtra(EXTRA_EVENT, EVENT_STATE);
        i.putExtra(EXTRA_STATE, state.name());
        sendBroadcast(i);
    }
}
