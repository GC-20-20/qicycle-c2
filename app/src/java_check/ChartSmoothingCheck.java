import com.example.c2monitor.domain.ChartSmoothing;
import com.example.c2monitor.domain.ChartTimeAxis;

import java.util.Arrays;

/** 审查修复门禁：Catmull-Rom 经过数据点、时间比例映射、电量断点。 */
public class ChartSmoothingCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }

    public static void main(String[] args) throws Exception {
        // 1. Catmull-Rom 控制点：恒定序列的控制点仍在原值，曲线经过数据点。
        double[] flat = ChartSmoothing.controlY(10, 10, 10, 10);
        check(Math.abs(flat[0] - 10) < 1e-9 && Math.abs(flat[1] - 10) < 1e-9,
                "constant series control points stay on the data");
        // 尖峰：进入控制点被前一点拉起，离开控制点保持峰值，曲线端点就是数据点本身。
        double[] spike = ChartSmoothing.controlY(0, 0, 100, 0);
        check(spike[0] > 0 && spike[1] == 100,
                "spike approach control lifted, curve endpoint is the actual peak");

        // 2. 端点钳制。
        double[] ys = {1, 2, 3};
        check(ChartSmoothing.yAt(ys, -1) == 1 && ChartSmoothing.yAt(ys, 3) == 3,
                "endpoints clamped for missing neighbors");

        // 3. 时间比例映射：暂停造成的时间空洞被正确反映。
        java.util.List<Long> times = Arrays.asList(0L, 300_000L, 600_000L); // 5min, 10min
        check(ChartTimeAxis.timeFraction(times, 0, 3) == 0.0, "first point at fraction 0");
        check(Math.abs(ChartTimeAxis.timeFraction(times, 1, 3) - 0.5) < 1e-9,
                "mid point at fraction 0.5 by time");
        check(ChartTimeAxis.timeFraction(times, 2, 3) == 1.0, "last point at fraction 1");
        // 索引等分回退：times 为 null 时仍按索引。
        check(Math.abs(ChartTimeAxis.timeFraction(null, 1, 3) - 0.5) < 1e-9,
                "null times falls back to index spacing");
        // 时间空洞：前两个点挤在开头，第三个在很后面。
        java.util.List<Long> paused = Arrays.asList(0L, 60_000L, 600_000L);
        check(ChartTimeAxis.timeFraction(paused, 1, 3) < 0.2,
                "early points not stretched across a pause gap");

        // 4. 控制点 x 按段长 1/3、2/3。
        float[] cx = ChartTimeAxis.controlX(100f, 400f);
        check(Math.abs(cx[0] - 200f) < 0.01f && Math.abs(cx[1] - 300f) < 0.01f,
                "bezier control x at 1/3 and 2/3 of segment");

        // 5. 控制点钳制：尖峰不过冲出绘图区。
        check(ChartSmoothing.clampY(-50, 0, 100) == 0 && ChartSmoothing.clampY(150, 0, 100) == 100,
                "control points clamped to plot area, no overshoot over legend");
        check(ChartSmoothing.clampY(42, 0, 100) == 42, "in-range control point untouched");

        System.out.println("ALL PASS");
    }
}
