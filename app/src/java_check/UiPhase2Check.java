import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 本阶段 UI 改造门禁：图表标注 / 轨迹提示 / 统计卡片 / 滑动切换 / 按钮动画。 */
public class UiPhase2Check {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static String src(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    public static void main(String[] args) throws Exception {
        String chart = src("app/src/main/java/com/example/c2monitor/ui/ChartView.java");
        String track = src("app/src/main/java/com/example/c2monitor/ui/TrackSketchView.java");
        String stats = src("app/src/main/res/layout/fragment_stats.xml");
        String main = src("app/src/main/java/com/example/c2monitor/MainActivity.java");
        String summary = src("app/src/main/java/com/example/c2monitor/ui/RideSummaryActivity.java");

        // 1. 图表数值标注 + 峰值；统计页使用 km 单位。
        check(chart.contains("canvas.drawText"), "chart draws value labels");
        check(chart.contains("cachePeak") && chart.contains("drawCircle(cacheXs[cachePeak]"),
                "chart marks the peak point; its value is shown below the chart");
        check(chart.contains("label.measureText"), "chart measures label widths");
        check(summary.contains("chart.setDual"),
                "summary feeds speed curve (dual-series chart)");
        check(main.contains("chart.setUnit(\"km\")"), "stats chart unit is km");

        // 2. 轨迹无 GPS 时给出文字提示，而非空白。
        check(track.contains("R.string.track_no_gps"), "track shows no-GPS hint");
        check(track.contains("R.string.track_not_enough"), "track shows insufficient-points hint");
        check(summary.contains("track.setTrack"), "summary still feeds track sketch");

        // 3. 统计页：三项指标合并到一张卡，标签与数值分行，避免三张卡割裂页面。
        int cards = stats.split("@drawable/bg_card", -1).length - 1;
        check(cards >= 2 && stats.contains("tvStatsTotal") && stats.contains("tvStatsRides")
                        && stats.contains("tvStatsBest"),
                "stats metrics share one card with the chart card");
        check(main.contains("R.string.stats_rides_fmt, rides.size()"), "stats ride count is shown");

        // 4. 三页左右滑动 + 淡入动画。
        check(main.contains("GestureDetector"), "main uses gesture detector");
        check(main.contains("onFling"), "main handles fling gesture");
        check(main.contains("selectTab(currentTab + 1)"), "swipe left advances tab");
        check(main.contains("selectTab(currentTab - 1)"), "swipe right goes back");
        check(main.contains("AlphaAnimation(0f, 1f)"), "tab switch has fade-in animation");

        // 5. 记录按钮状态切换动画。
        check(main.contains("AlphaAnimation(0.55f, 1f)"), "record button pulses on state change");

        System.out.println("ALL PASS");
    }
}
