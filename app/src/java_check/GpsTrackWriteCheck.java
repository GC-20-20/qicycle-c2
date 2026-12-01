import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 门禁：样本坐标用任意新鲜 GPS fix，不依赖严格轨迹过滤；速度来源仍严格 BLE-only。 */
public class GpsTrackWriteCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static String src(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    public static void main(String[] args) throws Exception {
        String svc = src("app/src/main/java/com/example/c2monitor/service/RideRecorderService.java");
        String repo = src("app/src/main/java/com/example/c2monitor/data/RideRepository.java");

        // 1. 样本坐标新鲜度用 lastGpsFixMs（任意 fix），不用严格轨迹过滤的 lastTrackFixMs。
        check(svc.contains("boolean trackFresh = lastGpsFixMs > 0 && now - lastGpsFixMs <= 10000;"),
                "sample coordinates use any-fix freshness, not strict-track freshness");
        check(svc.contains("trackFresh ? lastLat : null, trackFresh ? lastLng : null"),
                "sample stores any-fix coordinates (lastLat/lastLng)");
        check(!svc.contains("trackFresh ? lastTrackLat : null"),
                "sample no longer depends on strict-filtered lastTrackLat");

        // 2. 不按每次 fix 覆盖最新样本（避免时间戳与坐标时刻错配、低精度污染）。
        check(!repo.contains("attachGpsToLatestSample"),
                "no post-hoc coordinate overwrite of the latest sample");
        check(!svc.contains("attachGpsToLatestSample"),
                "service does not overwrite latest sample coordinates on every fix");

        // 3. 严格过滤仍只用于轨迹判定/远离判定。
        check(svc.contains("GpsStatus.trackAcceptable(accuracy, movedM, implied)"),
                "strict filter still used for track/away decisions");
        check(svc.contains("evaluateAwayVehicle(lat, lng, accuracy, now)"),
                "away detection still uses filtered fixes");

        // 4. 速度来源仍 BLE-only：GPS 回调不 tick、不覆盖 lastSpeed。
        int start = svc.indexOf("private void onGps(Location loc)");
        int end = svc.indexOf("远离车辆：");
        check(start >= 0 && end > start, "onGps method located");
        String onGps = svc.substring(start, end);
        check(!onGps.contains("tick(") && !onGps.contains("lastSpeed ="),
                "GPS callback still never integrates or overrides speed");

        System.out.println("ALL PASS");
    }
}
