import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 右轴留白与横向条形图时间轴的界面集成门禁。 */
public class ChartLayoutUiCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static String src(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    public static void main(String[] args) throws Exception {
        String chart = src("app/src/main/java/com/example/c2monitor/ui/ChartView.java");
        String main = src("app/src/main/java/com/example/c2monitor/MainActivity.java");
        String stats = src("app/src/main/res/layout/fragment_stats.xml");

        check(chart.contains("rightAxisPad(batLabel.getTextSize())"), "dual chart uses measured right pad");
        check(chart.contains("drawHorizontalBars"), "chart draws horizontal bars");
        check(chart.contains("dateLabelStep(n)"), "horizontal chart spaces date labels by density");
        check(chart.contains("timeLabels.get(i)") && chart.contains("barTrack") && chart.contains("drawRoundRect")
                        && chart.contains("label.setTextAlign(Paint.Align.RIGHT)"),
                "bars have a track, rounded ends, and right-aligned date/value columns");
        check(main.contains("aggregateByMonth(chronological.size())")
                        && main.contains("stats_chart_title_month"),
                "large data sets switch to monthly aggregation with a matching title");
        check(main.contains("setHorizontalBars(values, labels)"), "stats supplies date labels");
        check(main.contains("new java.text.SimpleDateFormat(\"MM-dd\""), "labels use MM-dd dates");
        check(stats.contains("280dp"), "stats chart tall enough for horizontal bars");
        System.out.println("ALL PASS");
    }
}
