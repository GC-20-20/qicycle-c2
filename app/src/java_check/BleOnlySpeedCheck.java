import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 门禁：速度来源永远只有 BLE；GPS 只做轨迹/远离/停稳辅助，不参与里程积分。 */
public class BleOnlySpeedCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static String src(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    public static void main(String[] args) throws Exception {
        String svc = src("app/src/main/java/com/example/c2monitor/service/RideRecorderService.java");

        // 1. 1Hz tick：BLE 新鲜用 BLE，失联按 0/NONE，绝不 GPS。
        check(svc.contains("double speedForTick = bleFresh ? lastSpeed : 0;"),
                "1Hz loop uses BLE speed or zero");
        check(svc.contains("String sourceForTick = bleFresh ? \"BLE\" : \"NONE\";"),
                "1Hz loop never emits GPS as a speed source");

        // 2. GPS 回调不覆盖速度、不触发积分。
        check(!svc.contains("else { lastSource = \"GPS\"; lastSpeed = gpsSpeedKmh; }"),
                "GPS callback no longer overrides lastSpeed");
        check(!svc.contains("tick(lastSpeed, lastSource, now);\n        emitTelemetry();"),
                "GPS callback no longer drives tick integration");

        // 3. GPS 保留用途：停稳判定 + 样本记录（gps_speed_mps）+ 轨迹/远离。
        check(svc.contains("double stopSpeedKmh = bleFreshForStop ? speed : gpsSpeedKmh;"),
                "GPS speed still assists stop detection");
        check(svc.contains("(float) (gpsSpeedKmh / 3.6)"),
                "GPS speed still written to sample records as auxiliary data");
        check(svc.contains("evaluateAwayVehicle(lat, lng, accuracy, now)"),
                "GPS position still used for away detection");

        // 4. BLE 失联时实时页速度归零，不残留旧值。
        check(svc.contains("if (!bleFresh && System.currentTimeMillis() - lastFrameTime > 5000) {\n                        lastSpeed = 0; lastSource = \"NONE\";"),
                "stale BLE zeroes the displayed speed with a frame-time re-check");

        // 5. 自动开始只认 BLE。
        check(svc.contains("evaluateAutoStart(bleFresh ? lastSpeed : 0, now)"),
                "auto-start still BLE-only");

        System.out.println("ALL PASS");
    }
}
