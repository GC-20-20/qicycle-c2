import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 自启/锁屏过夜的 Android 接线门禁；时序策略另见 BackgroundRecordingPolicyCheck。 */
public class OvernightRecordingCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static String src(String path) throws Exception {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }
    public static void main(String[] args) throws Exception {
        String svc = src("app/src/main/java/com/example/c2monitor/service/RideRecorderService.java");
        String manifest = src("app/src/main/AndroidManifest.xml");
        String main = src("app/src/main/java/com/example/c2monitor/MainActivity.java");
        check(svc.contains("new ScanFilter.Builder().setDeviceAddress(targetAddress).build()"),
                "bound scan has a controller filter so screen-off does not suspend unfiltered scanning");
        check(manifest.contains("android.permission.WAKE_LOCK") && svc.contains("PARTIAL_WAKE_LOCK"),
                "ride and start confirmation can keep the CPU awake");
        check(manifest.contains("android.permission.ACCESS_BACKGROUND_LOCATION"),
                "background-started location can be authorized");
        check(svc.contains("FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE")
                        && svc.contains("FOREGROUND_SERVICE_TYPE_LOCATION"),
                "background startup separates Bluetooth and location foreground capabilities");
        check(!svc.contains("if (gpsStarted) return;"), "stale GPS subscription is not considered permanently healthy");
        check(svc.contains("BackgroundRecordingPolicy.shouldRestartGps("), "GPS watchdog is wired into the service");
        check(svc.contains("onProviderEnabled(String s) { startGps(); }"), "provider re-enable retries GPS");
        check(svc.contains("ACTION_REFRESH_LOCATION") && main.contains("ACCESS_COARSE_LOCATION"),
                "visible app refreshes GPS and requests coarse/fine as a pair");
        System.out.println("ALL PASS");
    }
}
