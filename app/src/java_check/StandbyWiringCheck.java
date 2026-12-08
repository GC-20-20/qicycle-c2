import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 待机省电与快速发现车辆的接线检查。 */
public class StandbyWiringCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static String src(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }
    public static void main(String[] args) throws Exception {
        String svc = src("app/src/main/java/com/example/c2monitor/service/RideRecorderService.java");
        String create = svc.substring(svc.indexOf("public void onCreate()"), svc.indexOf("public int onStartCommand"));
        check(!create.contains("startGps();"), "service startup does not unconditionally subscribe GPS");
        check(svc.contains("prepareForVehicle();"), "vehicle discovery starts positioning before recording confirmation");
        check(svc.contains("SCAN_MODE_LOW_LATENCY"), "quick filtered discovery remains enabled");
        String reconnect = svc.substring(svc.indexOf("private final Runnable reconnectRunnable"), svc.indexOf("private final Runnable connectTimeoutRunnable"));
        check(!reconnect.contains("getRemoteDevice"), "absent bike does not trigger repeated blind GATT connections");
        check(svc.contains("BackgroundRecordingPolicy.monitorDelayMs("), "standby monitor uses a slower schedule");
        check(svc.contains("repo.startRideWithSamples("), "startup rows and ride are persisted together");
        check(svc.contains("startupBuffer.clear();"), "startup buffer is cleared at session boundaries");
        check(svc.contains("BluetoothAdapter.ACTION_STATE_CHANGED")
                        && svc.contains("bluetoothState == BluetoothAdapter.STATE_ON"),
                "Bluetooth re-enable restores scanning without waiting for periodic renewal");
        String repo = src("app/src/main/java/com/example/c2monitor/data/RideRepository.java");
        String batch = repo.substring(repo.indexOf("public long startRideWithSamples"), repo.indexOf("public void finishRide"));
        check(batch.indexOf("db.beginTransaction()") < batch.indexOf("startRide(startMs, origin)")
                        && batch.indexOf("addSample(") < batch.indexOf("db.setTransactionSuccessful()"),
                "departure backfill commits the ride and samples atomically");
        System.out.println("ALL PASS");
    }
}
