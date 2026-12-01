import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 自动记录第四轮审查修复的门禁。 */
public class AutoRound4FixesCheck {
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
        String logic = src("app/src/main/java/com/example/c2monitor/domain/AutoRideLogic.java");
        String settings = src("app/src/main/java/com/example/c2monitor/ui/SettingsActivity.java");

        // 1. 远离：停稳后“武装”，步行离开不因 GPS 速度解除，骑行速度才解除。
        check(svc.contains("awayArmed"), "away detection uses an armed latch");
        check(svc.contains("if (speed >= AutoRideLogic.AUTO_START_KMH)"),
                "riding speed disarms away detection");
        check(svc.contains("if (!awayArmed)"), "away distance check requires armed state");

        // 2. 前台恢复时向服务查询状态，避免结束按钮失效。
        check(main.contains("ACTION_QUERY_STATE"), "activity queries service state on resume");
        check(svc.contains("ACTION_QUERY_STATE"), "service answers state query");
        check(main.contains("activeRideStartMs = System.currentTimeMillis() - elapsedMs"),
                "activity re-syncs timer from service elapsed");

        // 3. 自动开始切回主线程，避免在 BLE 回调线程调用 LocationManager。
        check(svc.contains("Looper.myLooper() != Looper.getMainLooper()"),
                "auto start marshals to main thread");

        // 4. 结束后清空累计，通知/遥测不再显示上一段。
        check(svc.contains("private void resetRideMetrics"), "ride metrics reset helper exists");

        // 5. 恢复时还原 sourceBits。
        check(svc.contains("sourceBits = repo.getSourceBits(id)"), "recovery restores source bits");

        // 6. 回到 80m 内应清零连续点数。
        check(svc.contains("awayHeldMs = 0;\n            validAwayPoints = 0;"),
                "valid away points reset when back inside range");

        // 7. 真实开关/连接传入判定函数。
        check(svc.contains("AutoRideLogic.shouldAutoStart(speedKmh, autoStartHeldMs, deviceConnected, autoRecordEnabled)"),
                "auto-start receives real connection/switch values");

        // 8. 来源推导集中一处。
        check(logic.contains("sourceLabel"), "source label helper centralized in AutoRideLogic");
        check(svc.contains("AutoRideLogic.sourceLabel(bits)"),
                "service uses centralized source label in shared path");

        // 9. 销毁时清理延时任务与确认通知。
        check(svc.contains("main.removeCallbacksAndMessages(null)"), "onDestroy clears pending callbacks");
        check(svc.contains("cancelConfirmNotification();\n        stopGps();"),
                "onDestroy cancels confirmation notification");

        // 10. 服务未运行时不因改设置被拉起。
        check(svc.contains("public static boolean isRunning"), "service exposes running flag");
        check(settings.contains("RideRecorderService.isRunning"), "settings only notifies a running service");

        System.out.println("ALL PASS");
    }
}
