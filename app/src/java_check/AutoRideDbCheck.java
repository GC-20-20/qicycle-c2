import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 阶段 2：自动记录的数据库契约与服务接线门禁。 */
public class AutoRideDbCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static String src(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    public static void main(String[] args) throws Exception {
        String contract = src("app/src/main/java/com/example/c2monitor/data/DbContract.java");
        String helper = src("app/src/main/java/com/example/c2monitor/data/DbHelper.java");
        String repo = src("app/src/main/java/com/example/c2monitor/data/RideRepository.java");
        String svc = src("app/src/main/java/com/example/c2monitor/service/RideRecorderService.java");

        // 数据库 v5：保留 origin / pause_reason / end_reason，并增加 UUID / content_hash。
        check(contract.contains("DB_VERSION = 5"), "schema version bumped to 5");
        check(contract.contains("origin TEXT"), "rides has origin column");
        check(contract.contains("pause_reason TEXT"), "rides has pause_reason column");
        check(helper.contains("ALTER TABLE rides ADD COLUMN origin"), "migration adds origin");
        check(helper.contains("ALTER TABLE rides ADD COLUMN pause_reason"), "migration adds pause_reason");

        // Repository：startRide 带 origin；开关读写用 app_state。
        check(repo.contains("long startRide(long startMs, String origin)"), "startRide accepts origin");
        check(repo.contains("setAutoRecordEnabled"), "repository persists auto-record toggle");
        check(repo.contains("isAutoRecordEnabled"), "repository reads auto-record toggle");
        check(repo.contains("setPauseReason"), "repository persists pause reason");

        // Service：接入 AutoRideLogic + 计时状态 + 远离 + 通知确认。
        check(svc.contains("AutoRideLogic"), "service references auto-ride logic");
        check(svc.contains("AutoStartConfirmation autoStart") && svc.contains("autoStopHeldMs"),
                "service tracks auto start/stop hold timers");
        check(svc.contains("ACTION_AUTO_FINISH"), "service handles auto-finish notification action");
        check(svc.contains("awayHeldMs") && svc.contains("validAwayPoints"),
                "service tracks away-vehicle state");
        check(svc.contains("shouldFinishOnRecovery"), "service applies kill recovery rule");

        System.out.println("ALL PASS");
    }
}
