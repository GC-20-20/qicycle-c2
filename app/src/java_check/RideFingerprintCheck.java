import com.example.c2monitor.backup.RideFingerprint;

import java.util.Arrays;

/** 内容指纹必须稳定、覆盖摘要与全部采样，并区分 null 和数值零。 */
public class RideFingerprintCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }

    private static RideFingerprint.Record record() {
        return new RideFingerprint.Record(1000, 61000, 60000, 5000, 1234.5, "BLE",
                12.5, 10.0, 20.0, "AUTO", "MANUAL", "NONE", null);
    }

    private static RideFingerprint.Sample sample(long t, Double lat, double speed) {
        return new RideFingerprint.Sample(0, t, speed, "BLE", lat, 116.0, 5.0f, 1.0f,
                null, null, true);
    }

    public static void main(String[] args) {
        RideFingerprint.Record r = record();
        String a = RideFingerprint.hash(r, Arrays.asList(sample(2000, 39.0, 10.0),
                sample(3000, null, 12.0)));
        check(a.equals(RideFingerprint.hash(r, Arrays.asList(sample(2000, 39.0, 10.0),
                sample(3000, null, 12.0)))), "same content is deterministic");
        check(a.equals(RideFingerprint.hash(r, Arrays.asList(sample(3000, null, 12.0),
                sample(2000, 39.0, 10.0)))), "input sample order does not change identity");
        check(RideFingerprint.hash(r, Arrays.asList(sample(2000, 39.0, 10.0)))
                        .equals(RideFingerprint.hash(r, Arrays.asList(
                                new RideFingerprint.Sample(99, 2000, 10.0, "BLE", 39.0, 116.0,
                                        5.0f, 1.0f, null, null, true)))),
                "database sample IDs do not change identity");
        check(!a.equals(RideFingerprint.hash(r, Arrays.asList(sample(2000, 39.0, 10.0)))),
                "removing a sample changes identity");
        RideFingerprint.Record changed = new RideFingerprint.Record(1000, 61000, 60000,
                5000, 1234.6, "BLE", 12.5, 10.0, 20.0, "AUTO", "MANUAL", "NONE", null);
        check(!a.equals(RideFingerprint.hash(changed, Arrays.asList(sample(2000, 39.0, 10.0),
                sample(3000, null, 12.0)))), "ride summary change changes identity");
        check(!RideFingerprint.hash(r, Arrays.asList(sample(2000, null, 10.0)))
                        .equals(RideFingerprint.hash(r, Arrays.asList(sample(2000, 0.0, 10.0)))),
                "null and zero coordinates are distinct");
        String empty = RideFingerprint.hash(r, Arrays.asList());
        check(empty.matches("[0-9a-f]{64}"), "hash is lowercase SHA-256 hex");
        check("7a55f58f2fdc19763b11f33e7f01604a8ac7883c68ec26155e21db68127370bb".equals(empty),
                "known fixed-input SHA-256 vector");
        System.out.println("ALL PASS");
    }
}
