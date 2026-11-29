import com.example.c2monitor.domain.RideMath;

/** 审阅修复的口径回归检查。 */
public class RideMathFixCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static boolean near(double a, double b, double eps) { return Math.abs(a - b) < eps; }

    public static void main(String[] args) {
        // 经过均速 = 距离 / 经过时间（wall-clock，含暂停）
        check(near(RideMath.avgElapsedKmh(10.0, 7200000), 5.0, 1e-9), "avg elapsed 10km/2h=5kmh");
        check(near(RideMath.avgElapsedKmh(10.0, 0), 0.0, 1e-9), "avg elapsed zero time -> 0");
        // 自动暂停后需继续 tick 以检测恢复，但不能继续积分/落库
        check(RideMath.stateAllowsTick("PAUSED"), "paused state allows tick for resume detection");
        check(RideMath.stateAllowsTick("RECORDING"), "recording state allows tick");
        check(!RideMath.stateAllowsTick("IDLE"), "idle state rejects tick");
        System.out.println("ALL PASS");
    }
}
