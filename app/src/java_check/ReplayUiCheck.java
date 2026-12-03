import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 轨迹方向与回放、双折线图的界面集成门禁。 */
public class ReplayUiCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static String src(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    public static void main(String[] args) throws Exception {
        String track = src("app/src/main/java/com/example/c2monitor/ui/TrackSketchView.java");
        String chart = src("app/src/main/java/com/example/c2monitor/ui/ChartView.java");
        String summary = src("app/src/main/java/com/example/c2monitor/ui/RideSummaryActivity.java");
        String xml = src("app/src/main/res/layout/activity_ride_summary.xml");
        String repo = src("app/src/main/java/com/example/c2monitor/data/RideRepository.java");

        check(track.contains("track_start_label") && track.contains("track_end_label"),
                "track marks start and end explicitly");
        check(!track.contains("drawArrows"), "track no longer draws direction arrows");
        check(track.contains("replayIndex") && track.contains("setReplayIndex"), "track supports replay index");
        check(track.contains("trailPath.lineTo(xs[i], ys[i])") && track.contains("canvas.drawPath(trailPath, trail)"),
                "replay draws growing trail as a cached path");
        check(xml.contains("btnReplay") && xml.contains("btnReplaySpeed"), "replay + speed controls exist");
        check(xml.contains("tvReplayInfo"), "replay info label exists");
        check(summary.contains("replayTick") && summary.contains("replayHandler"), "activity drives replay with handler");
        check(summary.contains("f.speedKmh") && summary.contains("f.batteryPct"),
                "replay shows speed and battery from frame");
        check(summary.contains("speeds = {1f, 4f, 16f}"), "three replay speeds available");
        check(xml.contains("@string/summary_chart_title"), "chart title mentions both series");
        check(chart.contains("setDual") && chart.contains("batLine"), "chart draws dual series");
        check(repo.contains("getChartPoints"), "repository supplies speed+battery series");
        System.out.println("ALL PASS");
    }
}
