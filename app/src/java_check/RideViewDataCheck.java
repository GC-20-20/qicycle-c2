import com.example.c2monitor.ui.RideViewData;
import java.util.Arrays;
import java.util.List;

/** P2 展示层口径检查：时长格式化、轨迹归一化、统计聚合。 */
public class RideViewDataCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }

    public static void main(String[] args) {
        check("01:23:45".equals(RideViewData.formatDuration(5025000)), "duration 01:23:45");
        check("00:05:09".equals(RideViewData.formatDuration(309000)), "duration 00:05:09");
        check("12.35 km".equals(RideViewData.formatDistance(12345)), "distance 12.35 km");

        List<RideViewData.Point> pts = Arrays.asList(
            new RideViewData.Point(30.0, 120.0),
            new RideViewData.Point(30.001, 120.001),
            new RideViewData.Point(30.002, 120.002));
        RideViewData.TrackBox box = RideViewData.trackBox(pts);
        check(Math.abs(box.minLat - 30.0) < 1e-9 && Math.abs(box.maxLat - 30.002) < 1e-9, "track box lat bounds");
        check(Math.abs(box.minLng - 120.0) < 1e-9 && Math.abs(box.maxLng - 120.002) < 1e-9, "track box lng bounds");
        RideViewData.Point n = RideViewData.normalize(pts.get(2), box);
        check(Math.abs(n.x - 1.0) < 1e-9 && Math.abs(n.y - 0.0) < 1e-9, "normalize max -> (1,0) north-up");

        check(RideViewData.avgDistance(1000, 2000) == 1500, "avg distance");
        System.out.println("ALL PASS");
    }
}
