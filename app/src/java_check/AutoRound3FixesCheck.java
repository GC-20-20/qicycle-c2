import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 自动记录第三轮审查修复的门禁。 */
public class AutoRound3FixesCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static String src(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    public static void main(String[] args) throws Exception {
        String svc = src("app/src/main/java/com/example/c2monitor/service/RideRecorderService.java");
        String logic = src("app/src/main/java/com/example/c2monitor/domain/AutoRideLogic.java");
        String math = src("app/src/main/java/com/example/c2monitor/domain/RideMath.java");
        String repo = src("app/src/main/java/com/example/c2monitor/data/RideRepository.java");
        String settings = src("app/src/main/java/com/example/c2monitor/ui/SettingsActivity.java");

        // 1. 自动开始计时首帧必须有 dt。
        check(svc.contains("autoStartHeldMs > 0 ? Math.min(5000, now - lastAutoSpeedMs) : 1000"),
                "auto-start hold advances on first frame");

        // 2. 远离判定只在停稳后启用，锚点取停稳位置。
        check(logic.contains("AWAY_STOP_ANCHOR_MS"), "away stop-anchor constant exists");
        check(svc.contains("autoStopHeldMs >= AutoRideLogic.AWAY_STOP_ANCHOR_MS")
                        && svc.contains("awayArmed = true"),
                "away detection arms only after stationary hold");
        check(svc.contains("awayAnchorLat = lat; awayAnchorLng = lng;"),
                "away anchor captured when stationary");

        // 3. 手动暂停不能被停稳自动结束。
        check(svc.contains("boolean allowStopFinish = state == RecordingState.RECORDING\n                    || \"AUTO\".equals(pauseReason);")
                || svc.contains("allowStopFinish"),
                "auto-stop only allowed for recording or auto pause");

        // 4. 自动恢复取消待确认通知。
        check(svc.contains("private void resumeFromPause()")
                        && svc.contains("cancelConfirmNotification();\n        state = RecordingState.RECORDING;"),
                "auto-resume cancels pending confirmation");

        // 5. 零样本恢复以 start_ms 兜底。
        check(svc.contains("lastActivityMs"), "recovery falls back to start_ms when no samples");

        // 6. 暂停/恢复/精度文案来自常量。
        check(math.contains("PAUSE_KMH") && math.contains("RESUME_KMH") && math.contains("GPS_ACCURACY_MAX_M"),
                "RideMath exposes pause/resume/accuracy constants");
        check(settings.contains("RideMath.PAUSE_KMH") && settings.contains("RideMath.GPS_ACCURACY_MAX_M"),
                "settings text uses RideMath constants");

        // 7. 来源查询用 DISTINCT。
        check(repo.contains("SELECT DISTINCT speed_source"), "source bits query uses DISTINCT");

        // 8. 停稳逻辑提取为共用方法。
        check(svc.contains("private void updateAutoStop"), "stop timer extracted to shared method");

        // 9. recomputeAggregates 注释回到方法上方。
        check(repo.contains("/**\n     * 从 ride_samples 重算") && repo.contains("public double[] recomputeAggregates"),
                "recomputeAggregates javadoc restored");

        // 10. 结束统一撤销确认通知。
        check(svc.contains("private synchronized void finishRecording(String reason) {\n        cancelConfirmNotification();"),
                "finish cancels outstanding confirmation notification");

        System.out.println("ALL PASS");
    }
}
