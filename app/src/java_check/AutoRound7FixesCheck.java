import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 第七轮审查修复门禁（手动结束后不自动重开、暂停恢复、状态同步、重连/扫描、dt 上限等）。 */
public class AutoRound7FixesCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static String src(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    public static void main(String[] args) throws Exception {
        String svc = src("app/src/main/java/com/example/c2monitor/service/RideRecorderService.java");
        String main = src("app/src/main/java/com/example/c2monitor/MainActivity.java");

        // 1. 手动结束后清空自动开始计时。
        check(svc.contains("autoStartHeldMs = 0; lastAutoSpeedMs = 0;"),
                "finish clears auto-start hold");

        // 2. 被杀恢复一律按最后样本收尾，暂停骑行也不虚增时长。
        check(!svc.contains("\"NONE\".equals(pauseReason) && lastActivityMs"),
                "recovery no longer skips paused rides");

        // 3. 恢复后主动广播状态。
        check(svc.contains("emitState();\n            emitConnection();\n            emitTelemetry();"),
                "service broadcasts restored state after recovery");

        // 4. 前台查询按权限而不是运行标志（避免启动竞态）。
        check(main.contains("if (hasPerms()) startServiceAction(RideRecorderService.ACTION_QUERY_STATE)"),
                "activity queries state whenever permissions allow");

        // 5. 扫描超时不再干扰已找到设备的重连；连接前关闭旧 GATT。
        check(svc.contains("if (scanning && !bindScanning) {"), "scan timeout only acts when still scanning, never during bind scan");
        check(svc.contains("connectAttemptGatt"), "connect watchdog tracks its own attempt");
        check(svc.contains("if (gatt != null) { try { gatt.close(); }"),
                "new connect closes the previous GATT");

        // 6. 销毁时停止扫描。
        check(svc.contains("scanner.stopScan(scanCb)"),
                "onDestroy stops an active BLE scan");

        // 7. 暂停恢复前检查连接。
        int method = svc.indexOf("private void startRecordingWithOrigin");
        int guard = svc.indexOf("if (!deviceConnected) {", method);
        int paused = svc.indexOf("if (state == RecordingState.PAUSED) {", method);
        check(method >= 0 && guard > method && paused > guard,
                "disconnect guard precedes paused resume");

        // 8. tick 的 dt 有上限。
        check(svc.contains("dt = Math.min(5000, now - tickLastMs)"), "tick dt capped at 5s");

        // 9. is_moving 与暂停阈值共用常量。
        check(svc.contains("boolean moving = speed > RideMath.PAUSE_KMH;"),
                "moving flag uses RideMath.PAUSE_KMH");

        // 10. 确认窗口文案来自常量。
        check(svc.contains("AutoRideLogic.CONFIRM_WINDOW_MS / 1000"),
                "confirmation text derives from constant");

        System.out.println("ALL PASS");
    }
}
