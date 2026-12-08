import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 车辆绑定流程门禁：扫描选择、数据确认绑定、持久化、启动直连、解绑。 */
public class BindingFlowCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static String src(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    public static void main(String[] args) throws Exception {
        String svc = src("app/src/main/java/com/example/c2monitor/service/RideRecorderService.java");
        String binding = src("app/src/main/java/com/example/c2monitor/data/DeviceBinding.java");
        String main = src("app/src/main/java/com/example/c2monitor/MainActivity.java");
        String settings = src("app/src/main/java/com/example/c2monitor/ui/SettingsActivity.java");
        String zh = src("app/src/main/res/values/strings.xml");
        String en = src("app/src/main/res/values-en/strings.xml");

        // 1. 持久化存储：绑定/解绑/读取，同步写入。
        check(binding.contains("public static void bind(") && binding.contains("public static void unbind("),
                "binding can be saved and cleared");
        check(binding.contains(".commit()"), "binding persisted synchronously");
        check(binding.contains("public static String getAddress(") && binding.contains("isBound("),
                "binding address can be read and checked");

        // 2. 启动：已绑定直连，未绑定扫描选择。
        check(svc.contains("targetAddress = com.example.c2monitor.data.DeviceBinding.getAddress(this);")
                        && svc.contains("if (targetAddress != null) startBle();\n        else if (!bindCancelled) startBindScan();"),
                "startup connects bound address or starts bind scan");

        // 3. 未绑定扫描只收集像 C2 的车并广播，不自动连接。
        check(svc.contains("if (bindScanning) {") && svc.contains("emitScanResults();"),
                "bind scan collects candidates and broadcasts");
        check(svc.contains("if (!looksC2) return;"), "bind scan filters non-C2 devices");

        // 4. 选择后连接，收到首帧才确认绑定并持久化。
        check(svc.contains("private void bindTo(") && svc.contains("pendingBindAddress = address;"),
                "selecting a candidate starts connecting it");
        check(svc.contains("com.example.c2monitor.data.DeviceBinding.bind(this, addr, pendingBindName);"),
                "binding confirmed only after first valid frame");
        check(svc.contains("if (!addr.equals(targetAddress)) return;"),
                "confirmation tied to the selected address");

        // 5. 绑定确认超时回到扫描，避免卡死。
        check(svc.contains("绑定确认超时") || svc.contains("}, 15000);"),
                "bind confirm has a timeout fallback");

        // 6. 解绑入口：清除绑定、断开、回到扫描。
        check(svc.contains("private void unbindVehicle()")
                        && svc.contains("DeviceBinding.unbind(this);") && svc.contains("startBindScan();"),
                "unbind clears binding, disconnects and rescans");
        check(settings.contains("btnUnbind") && settings.contains("ACTION_UNBIND"),
                "settings exposes unbind entry wired to service");

        // 7. UI 弹窗选择。
        check(main.contains("EVENT_SCAN_RESULTS") && main.contains("showBindDialog("),
                "main activity shows candidate list dialog");
        check(main.contains("ACTION_BIND") && main.contains("EXTRA_BIND_ADDRESS"),
                "selecting a device sends bind request");

        // 8. P0：ACTION_BIND 处理完立即返回，不会被兜底扫描清掉待确认状态。
        check(svc.contains("bindTo(addr, name);\n                return START_STICKY;"),
                "bind action returns before fallback scan");
        check(svc.contains("pendingBindAddress == null && !bindCancelled"),
                "fallback scan never runs while a bind is pending");

        // 9. 绑定确认在主线程完成、可取消超时、用有效帧而非去重新帧。
        check(svc.contains("if (crcValid && pendingBindAddress != null) confirmBindingIfPending();"),
                "binding confirmed on main thread from a valid frame");
        check(svc.contains("if (crcValid && pendingBindAddress != null)"),
                "confirmation uses valid frame, not deduped new frame");
        check(svc.contains("main.removeCallbacks(bindConfirmTimeout);"),
                "confirm timeout cancelled after success");

        // 10. 扫描/确认定时器可取消，不会互相掐断。
        check(svc.contains("private final Runnable bindScanTimeout") && svc.contains("private final Runnable bindConfirmTimeout"),
                "scan and confirm timeouts are cancellable runnables");

        // 11. 取消后停止扫描并抑制自动重弹；解绑回到扫描。
        check(svc.contains("ACTION_STOP_BIND_SCAN") && svc.contains("bindCancelled = true;"),
                "cancel stops scanning and suppresses auto re-popup");

        // 12. 常驻对话框：列表原地刷新，扫描期间保持前台不重建；dismiss 清理引用。
        check(main.contains("private void ensureBindDialog()") && main.contains("private void setBindRows(")
                        && main.contains("setCanceledOnTouchOutside(false)"),
                "bind dialog is persistent and updates rows in place while scanning");
        check(main.contains("setOnDismissListener") && main.contains("bindAdapter = null;"),
                "dialog dismiss clears references");
        check(main.contains("dismissBindDialog(); // 离开页面时关闭候选对话框"),
                "dialog dismissed on pause to avoid window leak");

        // 13. 扫描用 ScanRecord 名称回退。
        check(svc.contains("result.getScanRecord().getDeviceName()"),
                "scan filter falls back to ScanRecord device name");

        // 14. P1：重新扫描前先停旧扫描，避免 ALREADY_STARTED 死锁。
        check(svc.contains("scanner.stopScan(scanCb)") && svc.contains("main.removeCallbacks(reconnectRunnable); // 避免旧重连把本次扫描撞成 ALREADY_STARTED"),
                "startBindScan stops prior scan before starting a new one");

        // 15. P1：取消/重扫会中止在途连接；取消后仍有持久重扫入口。
        // 中止必须同时广播断开：gatt 已置空，断开回调会被丢弃，界面否则停在“已连接”。
        check(svc.contains("private void abortPendingBind()")
                        && svc.substring(svc.indexOf("private void abortPendingBind()"),
                        svc.indexOf("private void abortPendingBind()") + 900).contains("emitConnection();"),
                "pending bind can be aborted cleanly and tells the UI it is disconnected");
        check(settings.contains("ACTION_RESCAN_BIND") && settings.contains("R.string.btn_scan_bind"),
                "settings offers a persistent scan-and-bind entry when unbound");

        // 16. 常驻对话框不再频繁重建，dismiss 统一清引用。
        check(main.contains("bindDialog = null; bindAdapter = null;"),
                "dialog dismiss clears dialog and adapter references");

        // 17. P2：已绑定扫描失败会重连；未绑定才提示重扫。
        check(svc.contains("DeviceBinding.isBound(RideRecorderService.this)) {\n                scheduleReconnect(10000);"),
                "scan failure reconnects when bound");

        // 18. P2：待确认期间不弹旧候选；bindTo 清空候选。
        check(svc.contains("!bindCancelled && pendingBindAddress == null) {"),
                "query-state skips scan broadcast while a bind is pending");
        check(svc.contains("scanHits.clear(); // 选定后不再保留候选"),
                "bindTo clears candidates after selection");

        // 19. P2：解绑时任意非 IDLE 状态都收尾。
        check(svc.contains("if (state != RecordingState.IDLE) {\n            finishRecording(\"MANUAL\");"),
                "unbind finishes any active ride, including manual pause");

        // 20. P3：GATT 回调校验当前连接；解绑复位运行态。
        check(svc.contains("if (g != gatt) return; // 旧连接的迟到帧"),
                "stale GATT frames are ignored");
        check(svc.contains("lastFrameTime = 0; lastSpeed = 0; lastSource = \"NONE\";"),
                "unbind resets stale runtime state");

        // 21. P1：startBle 超时字段化并在扫描切换点取消；超时不再误杀绑定扫描。
        check(svc.contains("private final Runnable bleScanTimeout") && svc.contains("if (scanning && !bindScanning) {"),
                "ble scan timeout is cancellable and ignores bind scan");

        // 22. P1：已绑定时 RESCAN/STOP/BIND 受保护，startBindScan 自愈回绑定连接。
        check(svc.contains("if (com.example.c2monitor.data.DeviceBinding.isBound(this)) {\n                    targetAddress = com.example.c2monitor.data.DeviceBinding.getAddress(this);"),
                "rescan when bound reconnects instead of wiping the address");
        check(svc.contains("String bound = com.example.c2monitor.data.DeviceBinding.getAddress(this);\n        if (bound != null) { targetAddress = bound; startBle(); return; }"),
                "startBindScan self-heals to bound connection");

        // 23. P2：取消标志持久化；重连遵守取消。
        check(binding.contains("isScanCancelled(") && binding.contains("setScanCancelled("),
                "scan-cancel flag persisted across restart");
        check(svc.contains("if (!bindCancelled) startBindScan();"),
                "reconnect respects the cancel flag");

        // 24. P2/P3：解绑清电量并刷新实时页；GATT 字段 volatile；onDestroy 先置空再关闭。
        check(svc.contains("lastBattery = -1; lastPulse = -1; gpsEma = -1;") && svc.contains("emitTelemetry(); // 让实时页速度/电量归零"),
                "unbind clears battery and refreshes live screen");
        check(svc.contains("private volatile BluetoothGatt gatt;"), "gatt is volatile for cross-thread visibility");
        check(svc.contains("BluetoothGatt g = gatt;\n        gatt = null;"),
                "onDestroy nulls gatt before closing to drop late callbacks");

        // 25. 点“扫描绑定”后立即有反馈：总是发重扫，未绑定时显示“正在扫描”对话框。
        check(!settings.contains("RideRecorderService.isRunning) {\n                    startService(new Intent(this, com.example.c2monitor.service.RideRecorderService.class)\n                            .setAction(com.example.c2monitor.service.RideRecorderService.ACTION_RESCAN_BIND));"),
                "scan-bind button always starts the service (no isRunning guard)");
        check(main.contains("showScanningDialogIfUnbound()") && main.contains("R.string.bind_scanning_msg"),
                "live page shows an immediate scanning dialog when unbound");

        // 8. 中英文资源齐全。
        for (String k : new String[]{"bind_title", "bind_rescan", "settings_binding", "settings_bound_to", "btn_unbind"}) {
            check(zh.contains("name=\"" + k + "\"") && en.contains("name=\"" + k + "\""),
                    "binding string " + k + " localized in both languages");
        }

        System.out.println("ALL PASS");
    }
}
