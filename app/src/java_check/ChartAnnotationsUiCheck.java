import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 双折线图标注的界面集成门禁：图上只留点，数值统一放在图下一行。 */
public class ChartAnnotationsUiCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static String src(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    public static void main(String[] args) throws Exception {
        String chart = src("app/src/main/java/com/example/c2monitor/ui/ChartView.java");
        String summary = src("app/src/main/java/com/example/c2monitor/ui/RideSummaryActivity.java");
        String xml = src("app/src/main/res/layout/activity_ride_summary.xml");
        check(chart.contains("ChartSampling.smooth("), "curve is smoothed before drawing");
        check(chart.contains("ChartSampling.envelopeIndices("), "curve is downsampled to the pixel budget");
        check(!chart.contains("drawAnnotation"), "no in-plot text annotations that can overlap");
        check(chart.contains("peakSpeedText(getContext(), values)") == false,
                "peak text moved out of the canvas");
        check(summary.contains("ChartAnnotations.summaryText(this, speed, batteryPct)"),
                "summary line carries battery start/end values");
        check(xml.contains("tvChartSummary"), "summary line exists below the chart");
        check(xml.contains("summary_max_label") && xml.contains("@+id/tvMax"),
                "top speed has its own labelled metric card");
        check(chart.contains("cacheXs[cacheFirstValid]") && chart.contains("cacheXs[cacheLastValid]"),
                "battery start/end marked as points only");
        System.out.println("ALL PASS");
    }
}
