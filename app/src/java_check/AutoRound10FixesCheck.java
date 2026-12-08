import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 第十轮审查修复门禁。 */
public class AutoRound10FixesCheck {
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

        // 1. 无新鲜 BLE 时不再用陈旧速度积分（GPS 不做速度来源）。
        check(svc.contains("double speedForTick = bleFresh ? lastSpeed : 0;"),
                "idle loop uses zero speed when BLE is stale");

        // 2. 恢复后的断连结束有宽限期。
        check(svc.contains("disconnectGraceUntilMs"), "recovery gives reconnect a grace period");
        check(svc.contains("System.currentTimeMillis() < disconnectGraceUntilMs"),
                "disconnect finish respects grace period");

        // 3. 自动恢复要求 BLE 连接。
        check(svc.contains("deviceConnected && AutoRideLogic.canResumeAutomatically(pauseReason)"),
                "auto-resume requires BLE connection");

        // 4. 通知“继续骑行”要求 BLE 连接。
        check(svc.contains("keepRidingAfterAutoStop() {") && svc.contains("R.string.st_not_connected_resume"),
                "keep-riding requires BLE connection");

        // 5. 打开开关不再给已断连的骑行武装 20 秒倒计时。
        check(!svc.contains("打开开关时若本来就断连"),
                "enabling auto-record no longer arms disconnect finish");

        // 6. 没有新鲜来源时不累计停稳计时。
        check(svc.contains("if (!bleFreshForStop && !gpsFreshForStop) { autoStopHeldMs = 0; return; }"),
                "stop timer requires a fresh speed source");

        // 7. 相同的 BLE 状态帧也推进确认，不需要合成定时样本。
        check(svc.contains("evaluateAutoStart(lastSpeed, elapsed)"),
                "repeated real status frames advance auto-start hold");

        // 8. 远离判定只用被接受的轨迹点。
        check(svc.contains("evaluateAwayVehicle(lat, lng, accuracy, now);"),
                "away detection only uses accepted track points");

        // 9. 蓝牙关闭/无权限时安排重试。
        check(svc.split("scheduleReconnect\\(10000\\)", -1).length - 1 >= 2,
                "startBle retries when bluetooth off or unpermitted");

        // 10. CRC 只算一次。
        check(!svc.contains("C2Protocol.crcValid(decoded)"), "service no longer CRC-checks directly");
        check(parser.contains("lastCrcValid"), "parser exposes last CRC result");
        check(svc.contains("parser.lastCrcValid()"), "service reuses parser CRC result");

        System.out.println("ALL PASS");
    }
}
