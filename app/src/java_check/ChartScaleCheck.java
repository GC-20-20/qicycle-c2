import com.example.c2monitor.domain.ChartScale;

/** 双折线图刻度纯逻辑回归：速度右轴、电量左轴、数值钳制。 */
public class ChartScaleCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }

    public static void main(String[] args) {
        check(ChartScale.niceMax(0) == 5, "zero speed axis max 5");
        check(ChartScale.niceMax(18.5) == 20, "18.5 -> 20");
        check(ChartScale.niceMax(37) == 50, "37 -> 50");
        check(ChartScale.niceMax(120) == 150, "120 -> 150");

        float y = ChartScale.yFor(10, 20, 100f, 20f);
        check(Math.abs(y - 110f) < 1e-6, "half value -> middle of plot");
        check(ChartScale.yFor(25, 20, 100f, 20f) == 100f, "value above axis clamps to top");
        check(ChartScale.yFor(-5, 20, 100f, 20f) == 120f, "negative clamps to bottom");

        // 电量固定 0..100。
        float b = ChartScale.yFor(89, 100, 100f, 20f);
        check(Math.abs(b - 102.2f) < 1e-4, "battery 89 on 0..100 axis");
        check(ChartScale.yFor(-1, 100, 100f, 20f) == 120f, "battery below 0 clamps");
        check(ChartScale.yFor(101, 100, 100f, 20f) == 100f, "battery above 100 clamps to top");

        System.out.println("ALL PASS");
    }
}
