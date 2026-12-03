import com.example.c2monitor.domain.ChartLayout;

/** 图表布局纯逻辑回归：右轴留白、横向条形图时间刻度。 */
public class ChartLayoutCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }

    public static void main(String[] args) {
        // 右轴：留白必须容纳最宽标签（100%）再加边距，否则文字被截断。
        check(ChartLayout.rightAxisPad(50f) >= 66f, "right axis pad includes label + margin");
        check(ChartLayout.rightAxisPad(50f) > ChartLayout.rightAxisPad(20f), "wider label -> wider pad");

        // 横向条形图：按记录数量自动选时间刻度间隔，首尾都要有标签。
        check(ChartLayout.timeTickStep(1) == 1, "one ride -> step 1");
        check(ChartLayout.timeTickStep(5) == 1, "five rides -> step 1");
        check(ChartLayout.timeTickStep(30) >= 5, "30 rides -> step >=5");
        check(ChartLayout.timeTickStep(100) >= 10, "100 rides -> step >=10");

        // 统计页按数据量分级：少量每次一根，多了按月份汇总，日期标签按密度抽稀。
        check(!ChartLayout.aggregateByMonth(12) && !ChartLayout.aggregateByMonth(40)
                        && ChartLayout.aggregateByMonth(41) && ChartLayout.aggregateByMonth(100),
                "more than 40 rides aggregate by month");
        check(ChartLayout.dateLabelStep(5) == 1 && ChartLayout.dateLabelStep(20) == 2
                        && ChartLayout.dateLabelStep(40) == 3 && ChartLayout.dateLabelStep(100) >= 5,
                "date labels thin out as ride count grows");

        // 数值条宽：按最大值归一化，0 -> 0，最大 -> 满宽。
        check(ChartLayout.barWidth(0, 100, 200f) == 0f, "zero value -> zero width");
        check(ChartLayout.barWidth(50, 100, 200f) == 100f, "half value -> half width");
        check(ChartLayout.barWidth(120, 100, 200f) == 200f, "above max clamps to full width");

        System.out.println("ALL PASS");
    }
}
