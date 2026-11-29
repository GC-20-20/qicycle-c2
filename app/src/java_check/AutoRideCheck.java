import com.example.c2monitor.domain.AutoRideLogic;

/** 自动记录判定的纯逻辑回归。 */
public class AutoRideCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }

    public static void main(String[] args) {
        // 自动开始：BLE >=8km/h 持续 10s。
        check(AutoRideLogic.AUTO_START_KMH == 8.0, "auto start threshold 8 km/h");
        check(AutoRideLogic.AUTO_START_MS == 10_000, "auto start hold 10s");
        check(!AutoRideLogic.shouldAutoStart(7.9, 20_000, true, true),
                "walking speed never auto-starts");
        check(!AutoRideLogic.shouldAutoStart(12.0, 9_999, true, true),
                "speed not held long enough");
        check(!AutoRideLogic.shouldAutoStart(12.0, 20_000, false, true),
                "no BLE connection -> no auto start");
        check(!AutoRideLogic.shouldAutoStart(12.0, 20_000, true, false),
                "auto record disabled -> no auto start");
        check(AutoRideLogic.shouldAutoStart(8.0, 10_000, true, true),
                "threshold exactly met -> auto start");

        // 停稳自动结束：<=1km/h 持续 3min，确认窗口 10s。
        check(AutoRideLogic.AUTO_STOP_KMH == 1.0, "auto stop threshold 1 km/h");
        check(AutoRideLogic.AUTO_STOP_MS == 120_000, "auto stop hold 2min");
        check(AutoRideLogic.CONFIRM_WINDOW_MS == 10_000, "confirm window 10s");
        check(!AutoRideLogic.shouldAutoStop(1.1, 200_000), "speed above stop threshold");
        check(!AutoRideLogic.shouldAutoStop(0.5, 119_999), "stop not held long enough");
        check(AutoRideLogic.shouldAutoStop(0.5, 120_000), "stop threshold reached");

        // 远离车辆：>=80m 持续 45s，5 个有效点，精度 <=25m。
        check(AutoRideLogic.AWAY_METERS == 80.0, "away distance 80m");
        check(AutoRideLogic.AWAY_MS == 45_000, "away hold 45s");
        check(AutoRideLogic.AWAY_MIN_POINTS == 5, "away needs 5 points");
        check(!AutoRideLogic.isAway(79.9, 50_000, 6, true), "distance below 80m");
        check(!AutoRideLogic.isAway(100, 44_999, 6, true), "away not held long enough");
        check(!AutoRideLogic.isAway(100, 50_000, 4, true), "not enough valid points");
        check(!AutoRideLogic.isAway(100, 50_000, 6, false), "poor GPS -> no away decision");
        check(AutoRideLogic.isAway(80, 45_000, 5, true), "away threshold reached");

        // 被杀恢复：最后样本距今 >60s 则按最后样本结束。
        check(AutoRideLogic.AUTO_FINISH_AFTER_KILL_MS == 60_000, "kill recovery threshold 60s");
        check(!AutoRideLogic.shouldFinishOnRecovery(59_999), "recent sample -> keep recording");
        check(AutoRideLogic.shouldFinishOnRecovery(60_000), "stale sample -> auto finish");

        // 手动优先：手动暂停后只认手动继续；远离可结束手动暂停。
        check(!AutoRideLogic.canResumeAutomatically("MANUAL"), "manual pause cannot auto-resume");
        check(AutoRideLogic.canResumeAutomatically("AUTO"), "auto pause can auto-resume");
        // 手动按钮对两种暂停都可用；远离判定对两种暂停都生效，见服务接线。

        System.out.println("ALL PASS");
    }
}
