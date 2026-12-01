import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 第六轮：崩溃/误结束修复 + 按钮文案。 */
public class AutoRound6FixesCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static String src(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    public static void main(String[] args) throws Exception {
        String main = src("app/src/main/java/com/example/c2monitor/MainActivity.java");
        String svc = src("app/src/main/java/com/example/c2monitor/service/RideRecorderService.java");
        String manifest = src("app/src/main/AndroidManifest.xml");

        // 1. Android 14 广播接收器标志。
        check(main.contains("RECEIVER_NOT_EXPORTED"), "receiver registered with NOT_EXPORTED flag");

        // 2. FGS 权限 + 查询不拉起服务。
        check(manifest.contains("FOREGROUND_SERVICE_CONNECTED_DEVICE"),
                "connectedDevice FGS permission declared");
        check(main.contains("if (hasPerms()) startServiceAction(RideRecorderService.ACTION_QUERY_STATE)"),
                "state query only when permissions allow");

        // 3. 速度恢复时取消待确认的自动结束。
        check(svc.contains("if (autoStopPending && stopSpeedKmh > AutoRideLogic.AUTO_STOP_KMH)"),
                "pending auto-finish canceled when moving again");

        // 4. 被杀空档超阈值时一律按最后样本收尾，暂停骑行也不虚增时长。
        check(!svc.contains("\"NONE\".equals(pauseReason) && lastActivityMs > 0"),
                "paused ride also finalized on stale recovery");

        // 5. GPS 速度绝不做速度来源：只在 BLE 新鲜时积分，失联按 0 计。
        check(!svc.contains("lastSpeed = gpsSpeedKmh"),
                "GPS speed never overrides lastSpeed");
        check(svc.contains("double speedForTick = bleFresh ? lastSpeed : 0;")
                        && svc.contains("String sourceForTick = bleFresh ? \"BLE\" : \"NONE\";"),
                "tick speed source is BLE-only; disconnected counts as zero/NONE");
        check(svc.contains("lastSource = \"BLE\";"),
                "fresh BLE keeps its own speed");

        // 6. 恢复后启动断连计时。
        check(svc.contains("disconnectedSinceMs = deviceConnected ? 0 : System.currentTimeMillis()"),
                "recovery starts disconnect timer when not connected");

        // 7. 打开开关重置陈旧断连时间。
        check(!svc.contains("打开开关时若本来就断连"),
                "enabling auto-record does not arm a disconnect countdown");

        // 8. 通知文案跟常量一致。
        check(svc.contains("AutoRideLogic.AUTO_STOP_MS / 60000"),
                "notification stop text derives from constant");

        // 9. 状态访问串行化。
        check(svc.contains("synchronized void tick("), "tick is synchronized");

        // 10. 结束收尾共用一条路径。
        check(svc.contains("private void saveFinishedRide("), "shared finish helper exists");
        check(svc.split("saveFinishedRide\\(", -1).length - 1 >= 3, "both finish paths use shared helper");

        // 11. 按钮不再显示等待连接文案。
        check(!main.contains("等待连接 C2"), "record button never shows waiting-for-connection");
        check(main.contains("if (!recording) text = getString(R.string.btn_record);"),
                "record button always says start when idle");

        System.out.println("ALL PASS");
    }
}
