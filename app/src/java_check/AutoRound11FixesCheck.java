import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 第十一轮审查修复门禁。 */
public class AutoRound11FixesCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static String src(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    public static void main(String[] args) throws Exception {
        String svc = src("app/src/main/java/com/example/c2monitor/service/RideRecorderService.java");
        String parser = src("app/src/main/java/com/example/c2monitor/C2FrameParser.java");

        // 1. 自动开始只认 BLE：无新鲜 BLE 时按 0 计。
        check(svc.contains("evaluateAutoStart(bleFresh ? lastSpeed : 0, now)"),
                "auto-start uses only fresh BLE speed");

        // 2. 断连结束允许自动暂停，但手动暂停仍受保护。
        check(svc.contains("boolean canFinish = state == RecordingState.RECORDING")
                        && svc.contains("state == RecordingState.PAUSED && \"AUTO\".equals(pauseReason)"),
                "disconnect finish allows auto pause but not manual pause");

        // 3. 跨线程字段可见性。
        check(svc.contains("private volatile RecordingState state"),
                "state is volatile");
        check(svc.contains("private volatile double lastSpeed"), "lastSpeed is volatile");
        check(svc.contains("private volatile long lastFrameTime"), "lastFrameTime is volatile");
        check(svc.contains("private volatile boolean deviceConnected"), "deviceConnected is volatile");

        // 4. 只有 0x86 状态帧才算 BLE 新鲜。
        check(parser.contains("(d[1] & 0xFF) == C2Protocol.STATUS_CMD"),
                "CRC-valid flag requires 0x86 status frame");

        // 5. 权限缺失时重试链不断。
        check(svc.split("scheduleReconnect\\(10000\\); return;", -1).length - 1 >= 3,
                "permission/scan retry chain keeps scheduling");

        // 6. 不再每帧广播无人消费的 HEX 日志。
        check(!svc.contains("emitLog(\"← \" + parser.lastHex())"),
                "per-frame hex log broadcast removed");

        // 7. 恢复路径无死赋值。
        check(!svc.contains("elapsedMs = rideStartTime > 0 ? Math.max(0, System.currentTimeMillis() - rideStartTime) : 0;"),
                "dead elapsed assignment removed");

        System.out.println("ALL PASS");
    }
}
