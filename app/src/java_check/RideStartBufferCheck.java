import com.example.c2monitor.domain.RideStartBuffer;
import com.example.c2monitor.domain.RideStartBuffer.Sample;
import com.example.c2monitor.domain.RideStartBuffer.Batch;

/** 起步回填的真实时间、里程、GPS、窗口和会话隔离。 */
public class RideStartBufferCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static Sample row(long t, double speed) {
        return new Sample(50_000 + t, 1000 + t, speed, null, null, null, null, 80, 24);
    }
    public static void main(String[] args) {
        RideStartBuffer buffer = new RideStartBuffer();
        for (int i = 0; i <= 20; i++) buffer.add(row(i * 1000, 0));
        check(buffer.drain(21_000).samples.isEmpty(), "parked bike never fills departure cache");
        buffer.add(row(0, 3));
        buffer.add(row(1000, 6));
        Sample fixed = new Sample(52_000, 3000, 9, 31.2, 121.4, 8f, 2.5f, 79, 25);
        buffer.add(fixed);
        Batch start = buffer.drain(3000);
        check(start.samples.size() == 3, "slow departure is retained before confirmation");
        check(start.samples.get(0).timeMs == 50_000, "ride begins at actual first movement sample");
        check(start.samples.get(0).lat == null, "missing GPS is not backfilled with a later location");
        check(start.samples.get(2) == fixed, "coordinates battery pulse and timestamps stay together");
        check(start.movingMs == 2000, "first row does not invent an extra second of motion");
        check(Math.abs(start.distanceKm - 15.0 / 3600) < 1e-10, "distance follows captured speed and real intervals");
        check(start.maxSpeed == 9 && start.speedSamples == 3 && start.speedSum == 18, "startup speed statistics include buffered samples");
        check(buffer.drain(3000).samples.isEmpty(), "buffer can be consumed only once");
        for (int i = 0; i <= 600; i++) buffer.add(row(i * 1000, 10));
        Batch bounded = buffer.drain(601_000);
        check(bounded.samples.size() == 31, "ten minutes of movement stores at most 31 one-second rows");
        check(bounded.samples.get(0).timeMs == 620_000, "only the latest thirty seconds are retained");
        check(bounded.movingMs == 30_000 && Math.abs(bounded.distanceKm - 10.0 / 120) < 1e-10,
                "trimming preserves duration and distance consistency");
        buffer.add(row(0, 12));
        buffer.add(row(100, 12));
        buffer.add(row(500, 12));
        check(buffer.drain(1500).samples.size() == 1, "BLE and timer callbacks cannot duplicate a one-second row");
        buffer.add(row(0, 5));
        buffer.add(row(6000, 12));
        buffer.add(row(8000, 12));
        Batch interrupted = buffer.drain(9000);
        check(interrupted.samples.size() == 3, "short notification stall on the same link keeps earlier real samples");
        check(interrupted.movingMs == 2000 && Math.abs(interrupted.distanceKm - 24.0 / 3600) < 1e-10,
                "six seconds without data do not add moving time or distance");
        buffer.add(row(0, 5));
        buffer.add(row(15_000, 12));
        check(buffer.drain(16_000).samples.size() == 1, "long silent gap starts a new departure");
        buffer.add(row(0, 5));
        for (int i = 1; i <= 15; i++) buffer.add(row(i * 1000, 0));
        check(buffer.drain(16_000).samples.isEmpty(), "fifteen seconds stopped clears an unconfirmed departure");
        buffer.add(row(0, 10));
        check(buffer.drain(6001).samples.isEmpty(), "stale last frame cannot seed a new ride");
        buffer.add(row(0, 10));
        buffer.clear();
        buffer.add(row(1000, 0));
        check(buffer.drain(2000).samples.isEmpty(), "manual start finish disconnect and settings can discard cache");
        buffer.add(row(1000, 12));
        buffer.add(row(0, 6));
        check(buffer.drain(1000).samples.size() == 1, "backward clock starts a new cache segment");
        buffer.add(row(0, 12));
        buffer.add(new Sample(3_650_000, 2000, 12, null, null, null, null, 80, 24));
        check(buffer.drain(2000).samples.size() == 1, "forward wall-clock correction cannot inflate startup duration");
        System.out.println("ALL PASS");
    }
}
