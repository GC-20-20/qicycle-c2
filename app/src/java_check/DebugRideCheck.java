import com.example.c2monitor.debug.DebugRide;

public class DebugRideCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    public static void main(String[] args) {
        DebugRide.Sample[] s = DebugRide.samples();
        check(s.length == 180, "demo ride has 180 samples");
        check(s[0].tMs == 0 && s[s.length - 1].tMs == 179000, "demo timeline 0..179000ms");
        check(s[0].lat != 0 && s[0].lng != 0, "demo has GPS coordinates");
        check(s[0].speedKmh >= 0 && s[60].speedKmh > 0, "demo has moving samples");
        System.out.println("ALL PASS");
    }
}
