import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 自动记录第二轮审查修复的门禁。 */
public class AutoRound2FixesCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static String src(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    public static void main(String[] args) throws Exception {
        String svc = src("app/src/main/java/com/example/c2monitor/service/RideRecorderService.java");
        String db = src("app/src/main/java/com/example/c2monitor/data/DbContract.java");
        String helper = src("app/src/main/java/com/example/c2monitor/data/DbHelper.java");
        String settings = src("app/src/main/java/com/example/c2monitor/ui/SettingsActivity.java");

        // 1. 手动继续 / 2. 通知继续：都要清确认状态并重置低速计时。
        check(svc.contains("private void resumeFromPause()")
                        && svc.contains("cancelConfirmNotification();\n        state = RecordingState.RECORDING;"),
                "auto-stop notification resume resets confirmation state");
        check(svc.contains("lowSpeedMs = 0;\n        highSpeedMs = 0;\n        autoStopHeldMs = 0;\n        autoStartHeldMs = 0;\n        tickLastMs = System.currentTimeMillis();"),
                "notification resume resets low-speed timers");

        // 3. 远离锚点不取上一段旧 GPS。
        check(!svc.contains("awayAnchorLat = lastTrackLat;"), "away anchor no longer seeded from stale track point");

        // 4 & 5. 自动结束/远离也受开关约束；关开关取消待确认。
        check(svc.contains("autoStartHeldMs = 0;\n                    autoStopHeldMs = 0;"),
                "turning switch off clears start and stop timers");
        check(svc.contains("cancelConfirmNotification(); // 关掉总开关即撤销所有待执行的自动结束"),
                "turning switch off cancels pending confirmation");
        check(svc.contains("allowFinish && autoRecordEnabled && !autoStopPending"),
                "auto-stop gated by master switch and pause reason");
        check(svc.contains("if (!autoRecordEnabled) { resetAway(); return; }"),
                "away detection gated by master switch");

        // 6. 手动暂停撤销确认通知。
        check(svc.contains("cancelConfirmNotification(); // 撤掉已弹出的自动结束通知"),
                "manual pause cancels confirmation notification");

        // 7. 迁移默认 NONE。
        check(helper.contains("DEFAULT 'NONE'"), "v1->v2 migration defaults pause_reason to NONE");
        check(db.contains("pause_reason TEXT NOT NULL DEFAULT 'NONE'"), "contract default pause_reason NONE");

        // 8. 设置页阈值文字来自常量。
        check(settings.contains("AutoRideLogic.AUTO_START_KMH") && settings.contains("AutoRideLogic.AWAY_METERS"),
                "settings text formatted from AutoRideLogic constants");

        System.out.println("ALL PASS");
    }
}
