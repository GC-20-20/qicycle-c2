import com.example.c2monitor.domain.RideMath;

/** P1 数学口径回归检查。 */
public class RideMathCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static boolean near(double a, double b, double eps) { return Math.abs(a - b) < eps; }

    public static void main(String[] args) {
        // 距离积分：12 km/h × 2 秒
        check(near(RideMath.distanceDeltaKm(12.0, 2000), 12.0 * 2 / 3600.0, 1e-9), "distance 12km/h x 2s");
        // 速度限幅 [0,90]
        check(near(RideMath.distanceDeltaKm(200.0, 1000), 90.0 / 3600.0, 1e-9), "speed clamped to 90");
        check(near(RideMath.distanceDeltaKm(-5.0, 1000), 0.0, 1e-9), "negative speed -> 0");
        // 唤醒间隙丢弃
        check(near(RideMath.distanceDeltaKm(20.0, 6000), 0.0, 1e-9), "gap >5s discarded");
        // GPS 接受条件
        check(RideMath.gpsAcceptable(20f, 5f, 15f), "GPS acceptable 20m/5m/15kmh");
        check(!RideMath.gpsAcceptable(40f, 5f, 15f), "GPS rejected accuracy>25m");
        check(!RideMath.gpsAcceptable(20f, 1f, 15f), "GPS rejected distance<3m");
        check(!RideMath.gpsAcceptable(20f, 5f, 120f), "GPS rejected implied speed>90");
        // EMA
        check(near(RideMath.ema(10.0, 20.0, 0.3), 13.0, 1e-9), "EMA alpha 0.3");
        // haversine：赤道 1 度约 111.195 km
        double d = RideMath.haversineMeters(0, 0, 0, 1);
        check(d > 111000 && d < 111500, "haversine 1 degree ~111.2km: " + d);
        // 平均速度口径
        check(near(RideMath.avgMovingKmh(10.0, 3600000), 10.0, 1e-9), "avg moving 10km/1h");
        check(near(RideMath.avgMovingKmh(10.0, 0), 0.0, 1e-9), "avg moving zero time -> 0");
        // 自动暂停判定
        check(RideMath.shouldPause(0.3, 16000), "pause after 16s at 0.3kmh");
        check(!RideMath.shouldPause(0.3, 14000), "no pause at 14s");
        check(RideMath.shouldResume(2.5, 6000), "resume after 6s at 2.5kmh");
        check(!RideMath.shouldResume(1.0, 6000), "no resume at 1kmh");
        System.out.println("ALL PASS");
    }
}
