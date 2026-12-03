import com.example.c2monitor.domain.ChartSampling;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 曲线平滑与降采样纯函数门禁。 */
public class ChartSamplingCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }

    public static void main(String[] args) {
        // 平滑：尖刺被压平，首尾不被拉向 0。
        List<Double> spiky = new ArrayList<>(Arrays.asList(10.0, 10.0, 10.0, 40.0, 10.0, 10.0, 10.0));
        List<Double> smooth = ChartSampling.smooth(spiky, 2);
        check(smooth.get(3) < 20, "spike is reduced by centred moving average");
        check(Math.abs(smooth.get(0) - 10) < 0.001 && Math.abs(smooth.get(6) - 10) < 0.001,
                "edges average only available neighbours");
        check(ChartSampling.smooth((java.util.List<Double>) null, 2).isEmpty(), "null input -> empty output");
        check(ChartSampling.smooth(new ArrayList<Double>(), 2).isEmpty(), "empty input -> empty output");
        List<Double> withNaN = new ArrayList<>(Arrays.asList(5.0, Double.NaN, 5.0));
        check(Math.abs(ChartSampling.smooth(withNaN, 1).get(1) - 5.0) < 0.001,
                "NaN samples are skipped, not propagated");

        // float 版本与 List 版本结果一致，且不产生装箱对象。
        float[] rawF = {10f, 10f, 10f, 40f, 10f, 10f, 10f};
        float[] smoothF = ChartSampling.smooth(rawF, 2);
        check(Math.abs(smoothF[3] - smooth.get(3).floatValue()) < 0.001f,
                "float smoothing matches the list version");
        check(Math.abs(smoothF[0] - 10f) < 0.001f && Math.abs(smoothF[6] - 10f) < 0.001f,
                "float smoothing keeps edges stable");
        int[] idxF = ChartSampling.envelopeIndices(smoothF, 160);
        check(idxF.length == 7, "small float series passes through unchanged");

        // 降采样：点数收敛、首尾保留、峰值索引一定保留。
        List<Double> many = new ArrayList<>();
        for (int i = 0; i < 3600; i++) many.add(Math.sin(i / 30.0) * 20 + 20);
        many.set(1234, 99.0);
        int[] idx = ChartSampling.envelopeIndices(many, 160);
        check(idx.length <= 164, "point count drops to the pixel budget");
        check(idx.length > 40, "enough points remain to keep the shape");
        check(idx[0] == 0 && idx[idx.length - 1] == 3599, "first and last samples are kept");
        boolean peakKept = false;
        for (int i : idx) if (i == 1234) peakKept = true;
        check(peakKept, "spike index survives envelope sampling");
        for (int i = 1; i < idx.length; i++) check(idx[i] > idx[i - 1], "indices stay strictly ascending");

        // 小数据量原样返回。
        int[] small = ChartSampling.envelopeIndices(Arrays.asList(1.0, 2.0, 3.0), 160);
        check(small.length == 3 && small[0] == 0 && small[2] == 2, "small series passes through unchanged");
        check(ChartSampling.envelopeIndices((java.util.List<Double>) null, 160).length == 0, "null series -> empty index list");

        // 峰值取原始值，不受平滑影响。
        check(Math.abs(ChartSampling.peak(Arrays.asList(3.0, 42.0, 7.0)) - 42.0) < 0.001,
                "peak reads raw data");
        check(ChartSampling.peak((java.util.List<Double>) null) == 0, "null peak is zero");

        System.out.println("ALL PASS");
    }
}
