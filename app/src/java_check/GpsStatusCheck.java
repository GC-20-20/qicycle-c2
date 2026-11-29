import com.example.c2monitor.domain.GpsStatus;

/** GPS 显示状态纯逻辑回归：显示宽松、轨迹严格。 */
public class GpsStatusCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }

    public static void main(String[] args) {
        // 显示：任何定位都算出结果，精度原样显示，不再用 25m 门槛。
        check("31.23000, 121.47000 (±55m)".equals(
                GpsStatus.display(31.23, 121.47, 55f)), "coarse fix still displays");
        check("31.23000, 121.47000 (±8m)".equals(
                GpsStatus.display(31.23, 121.47, 8f)), "precise fix displays accuracy");
        check(GpsStatus.display(null, null, -1f).equals("GPS：等待定位…"),
                "no fix -> waiting hint");

        // 轨迹：严格过滤保持不变，低精度点不进入轨迹。
        check(GpsStatus.trackAcceptable(55f, 5f, 15f) == false, "coarse fix rejected for track");
        check(GpsStatus.trackAcceptable(20f, 5f, 15f) == true, "good fix accepted for track");
        check(GpsStatus.trackAcceptable(20f, 1f, 15f) == false, "stationary jitter rejected");
        check(GpsStatus.trackAcceptable(20f, 5f, 120f) == false, "impossible speed rejected");

        // 陈旧度只影响轨迹写入，不影响显示。
        check(GpsStatus.trackFresh(10_000) == true, "10s old still fresh for track");
        check(GpsStatus.trackFresh(20_000) == false, "20s old stale for track");

        System.out.println("ALL PASS");
    }
}
