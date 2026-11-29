import com.example.c2monitor.domain.ChartAnnotations;

import java.util.Arrays;
import java.util.Collections;

/** 图表标注纯逻辑回归：峰值速度、起始与结束电量文本。 */
public class ChartAnnotationsCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }

    public static void main(String[] args) {
        check("峰值 32.5 km/h".equals(ChartAnnotations.peakSpeedText(
                Arrays.asList(10.0, 32.5, 20.0))), "peak speed label");
        check("峰值 0.0 km/h".equals(ChartAnnotations.peakSpeedText(
                Collections.emptyList())), "empty speed -> zero peak");

        check("起始电量 95%".equals(ChartAnnotations.batteryText("起始电量", 95)),
                "start battery label");
        check("结束电量 78%".equals(ChartAnnotations.batteryText("结束电量", 78)),
                "end battery label");
        check("起始电量 --".equals(ChartAnnotations.batteryText("起始电量", -1)),
                "missing battery -> placeholder");

        System.out.println("ALL PASS");
    }
}
