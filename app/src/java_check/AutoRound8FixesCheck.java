import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 第八轮审查修复门禁。 */
public class AutoRound8FixesCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static String src(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    public static void main(String[] args) throws Exception {
        String svc = src("app/src/main/java/com/example/c2monitor/service/RideRecorderService.java");

        // 1. 重复帧也刷新 BLE 新鲜时间。
        check(svc.contains("boolean crcValid = parser.lastCrcValid();") && svc.contains("if (crcValid) lastFrameTime = now;"),
                "duplicate valid frames refresh BLE freshness");

        // 2. 自动恢复要求 >2km/h 持续 5 秒。
        check(svc.contains("if (speed > RideMath.RESUME_KMH) highSpeedMs += dt; else highSpeedMs = 0;"),
                "auto-resume hold uses RESUME_KMH");

        // 3. 关开关清空远离武装与停稳计时。
        check(svc.contains("awayArmed = false;") && svc.contains("resetAway();"),
                "switch off clears away latch");
        check(svc.contains("autoRecordEnabled && stopSpeedKmh <= AutoRideLogic.AUTO_STOP_KMH"),
                "stop timer only accumulates when feature enabled");

        // 4. 确认通知使用高优先级通道。
        check(svc.contains("CHANNEL_ALERT") && svc.contains("IMPORTANCE_HIGH"),
                "confirmation uses high-importance channel");

        // 5. BLE 已连接时不判远离。
        check(svc.contains("if (deviceConnected) { awayArmed = false;"),
                "away detection disabled while BLE connected");

        // 6. 首帧 dt 也有上限。
        check(svc.contains("long dt = lastFrameTime > 0 ? Math.min(5000, now - lastFrameTime) : 1000;"),
                "first tick dt capped");

        // 7. gatt 置空后旧回调一律忽略。
        check(svc.contains("if (g != gatt) {"),
                "stale callbacks rejected even when gatt is null");

        // 8. 断连结束也广播遥测，实时页清空。
        check(svc.contains("emitState();\n        emitTelemetry();"),
                "finish broadcasts telemetry");

        // 9. 恢复逻辑集中一处。
        check(svc.contains("private void resumeFromPause()"), "resume logic extracted");
        check(svc.split("resumeFromPause\\(", -1).length - 1 >= 4, "all resume paths use helper");

        // 10. 结束动作不再重复取消通知。
        check(svc.contains("ACTION_FINISH.equals(a)) finishRecording();"),
                "finish action has no duplicated cancel");

        System.out.println("ALL PASS");
    }
}
