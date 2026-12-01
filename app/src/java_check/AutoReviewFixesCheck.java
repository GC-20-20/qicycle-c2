import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 自动记录审阅修复的源码门禁。 */
public class AutoReviewFixesCheck {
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
        String repo = src("app/src/main/java/com/example/c2monitor/data/RideRepository.java");
        String settings = src("app/src/main/java/com/example/c2monitor/ui/SettingsActivity.java");

        // 1. 确认通知独立 ID，且待确认时不被普通状态通知覆盖。
        check(svc.contains("NOTIF_AUTO_CONFIRM"), "auto-finish uses a separate notification id");
        check(svc.contains("if (nm == null || autoStopPending) return;"),
                "normal notification suppressed while confirmation pending");

        // 2. 结束后回到 IDLE，允许同一会话内再次自动开始。
        check(svc.contains("state = RecordingState.IDLE;") && !svc.contains("state = RecordingState.FINISHED;"),
                "state resets to IDLE after finish");

        // 3. 远离判定用过滤后的轨迹点。
        check(svc.contains("evaluateAwayVehicle(lat, lng, accuracy, now);"),
                "away detection uses only accepted track fixes");

        // 4. 停稳计时以 BLE 为准：BLE 新鲜时忽略 GPS 速度。
        check(svc.contains("boolean bleFreshForStop") && svc.contains("stopSpeedKmh"),
                "auto-stop timer uses BLE speed when fresh");

        // 5. 恢复 origin / pause_reason。
        check(repo.contains("getRideOrigin") && repo.contains("getPauseReason"),
                "repository reads persisted origin and pause reason");
        check(svc.contains("repo.getRideOrigin(id)") && svc.contains("repo.getPauseReason(id)"),
                "service restores origin and pause reason after process death");
        check(svc.contains("state = RecordingState.PAUSED;"),
                "recovered manual pause stays paused");

        // 6. 开关内存缓存 + 设置写入后刷新。
        check(svc.contains("autoRecordEnabled") && svc.contains("ACTION_AUTO_SETTINGS_CHANGED"),
                "service caches toggle and listens for settings change");
        check(settings.contains("ACTION_AUTO_SETTINGS_CHANGED"), "settings broadcasts toggle change");

        // 7 & 10. 手动继续守卫真实生效，冗余恒真函数移除。
        check(!logic.contains("canManualResume") && !logic.contains("canAwayFinish"),
                "tautological helpers removed");
        check(svc.contains("手动按钮始终可继续"), "misleading manual-resume guard removed");

        // 8. 远离锚点不得沿用上一段骑行的旧轨迹点（第二轮审查修正）。
        check(!svc.contains("awayAnchorLat = lastTrackLat"),
                "away anchor not seeded from stale track point");

        // 9. 被杀恢复用 sourceBits 推导来源。
        check(svc.contains("saveFinishedRide(endMs, sourceBits, \"AUTO\")")
                        && svc.contains("AutoRideLogic.sourceLabel(bits)"),
                "kill recovery derives distance source from sourceBits");

        System.out.println("ALL PASS");
    }
}
