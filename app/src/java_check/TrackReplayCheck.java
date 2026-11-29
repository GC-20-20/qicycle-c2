import com.example.c2monitor.domain.TrackReplay;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 轨迹回放纯逻辑回归：帧过滤、回放索引、方向角。 */
public class TrackReplayCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static TrackReplay.Sample s(double lat, double lng, double speed, int bat) {
        return new TrackReplay.Sample(lat, lng, speed, bat);
    }

    public static void main(String[] args) {
        // 1. 帧过滤：无经纬度丢弃，3m 内抖动点合并，速度/电量保留。
        List<TrackReplay.Sample> raw = Arrays.asList(
                s(30.0, 120.0, 10, 90),
                s(30.000001, 120.0, 11, 90), // 约 0.1m，应合并
                new TrackReplay.Sample(null, null, 12, 89), // 无 GPS，丢弃
                s(30.0005, 120.0, 12, 89)); // 约 55m，应保留
        List<TrackReplay.Frame> frames = TrackReplay.frames(raw);
        check(frames.size() == 2, "null GPS and sub-3m jitter removed");
        check(frames.get(0).speedKmh == 10 && frames.get(0).batteryPct == 90, "first frame keeps speed/battery");
        check(frames.get(1).speedKmh == 12 && frames.get(1).batteryPct == 89, "second frame keeps speed/battery");
        check(TrackReplay.frames(new ArrayList<>()).isEmpty(), "empty input produces no frames");

        // 2. 回放索引：按采样点均匀、压缩时长、倍速，末端钳制。
        check(TrackReplay.indexAt(0, 100, 25000, 1f) == 0, "index starts at 0");
        check(TrackReplay.indexAt(12500, 100, 25000, 1f) == 49, "half duration -> middle index");
        check(TrackReplay.indexAt(25000, 100, 25000, 1f) == 99, "end -> last index");
        check(TrackReplay.indexAt(99999, 100, 25000, 1f) == 99, "index clamped at end");
        check(TrackReplay.indexAt(12500, 100, 25000, 4f) == 99, "4x speed reaches end early");
        check(TrackReplay.indexAt(0, 0, 25000, 1f) == 0, "zero frames -> index 0");
        check(TrackReplay.indexAt(0, 5, 0, 1f) == 0, "zero duration -> index 0");

        // 3. 方向角：北 0°，东 90°，南 180°，西 -90°。
        check(Math.abs(TrackReplay.headingDeg(30.0, 120.0, 30.01, 120.0)) < 1f,
                "northbound heading ~0");
        check(Math.abs(TrackReplay.headingDeg(30.0, 120.0, 30.0, 120.01) - 90) < 1f,
                "eastbound heading ~90");
        check(Math.abs(Math.abs(TrackReplay.headingDeg(30.0, 120.0, 30.0, 119.99)) - 90) < 1f,
                "westbound heading ~-90");

        System.out.println("ALL PASS");
    }
}
