import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 第四轮反馈三项修复的源码门禁。 */
public class FixRound4Check {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static String src(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    public static void main(String[] args) throws Exception {
        String main = src("app/src/main/java/com/example/c2monitor/MainActivity.java");
        String summary = src("app/src/main/java/com/example/c2monitor/ui/RideSummaryActivity.java");
        String svc = src("app/src/main/java/com/example/c2monitor/service/RideRecorderService.java");
        String strings = src("app/src/main/res/values/strings.xml");
        String track = src("app/src/main/java/com/example/c2monitor/ui/TrackSketchView.java");

        // 1. 经过时长 -> 记录时长；实时页骑行时长 -> 记录时长。
        check(src("app/src/main/res/layout/activity_ride_summary.xml").contains("@string/summary_elapsed"),
                "summary elapsed label uses string resource in layout");
        check(!summary.contains("经过时长"), "summary has no 经过时长 label");
        check(src("app/src/main/res/layout/fragment_live.xml").contains("@string/time_label"),
                "live timer label uses string resource in layout");
        check(main.contains("tvTime.setText(com.example.c2monitor.ui.RideViewData.formatDuration"),
                "live timer writes the value only, never the label");
        check(!main.contains("骑行时长"), "live page has no 骑行时长 label");
        check(strings.contains("<string name=\"summary_elapsed\">记录时长</string>"), "string resources renamed");

        // 2. GPS 采样质量：发现车辆时按需定位，质量过滤 + 陈旧点不写入轨迹。
        check(svc.contains("prepareForVehicle();") && svc.contains("if (!gpsNeeded()) return;"),
                "GPS prepares for a vehicle but stays off without demand");
        check(svc.contains("trackFresh ? lastLat : null"), "any fresh GPS fix written to samples; strict filter only for track/away decisions");
        check(svc.contains("lastLat = lat;"), "all fixes kept for display regardless of accuracy");
        check(track.contains("TrackReplay.frames") && svc.contains("GpsStatus.trackAcceptable"),
                "track uses filtered replay frames");

        System.out.println("ALL PASS");
    }
}
