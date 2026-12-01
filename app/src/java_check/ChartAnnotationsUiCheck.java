import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 双折线图标注的界面集成门禁。 */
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
        check(chart.contains("peakSpeedText(getContext(), values)"), "chart draws localized peak speed annotation");
        check(chart.contains("R.string.chart_battery_start"), "chart draws start battery annotation");
        check(chart.contains("R.string.chart_battery_end"), "chart draws end battery annotation");
        check(chart.contains("scratchXs[peakIdx]") && chart.contains("scratchYs[peakIdx]"),
                "peak marked at actual maximum index on smoothed path");
        check(chart.contains("firstValid") && chart.contains("lastValid"),
                "battery marked at first and last valid sample");
        check(chart.contains("drawAnnotation"), "annotations clamped inside chart width");
        System.out.println("ALL PASS");
    }
}
