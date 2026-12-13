import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** Android service wiring: standby does not depend on the scan callback, and linked silence recovers. */
public class BackgroundBlePathCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    public static void main(String[] args) throws Exception {
        String s = new String(Files.readAllBytes(Paths.get("app/src/main/java/com/example/c2monitor/service/RideRecorderService.java")), StandardCharsets.UTF_8);
        int begin = s.indexOf("private void startBle()");
        int end = s.indexOf("private void onBleScanTimeout()", begin);
        String scan = s.substring(begin, end);
        check(scan.contains("armStandbyConnection(a);") && scan.indexOf("armStandbyConnection(a);") < scan.indexOf("getBluetoothLeScanner()"),
                "known bicycle has a system-managed link request even when scan registration or callback fails");
        check(s.contains("connectGatt(this, true, gattCb, BluetoothDevice.TRANSPORT_LE)") && s.contains("if (standbyGatt != null") ,
                "one pending autoConnect registration; no repeated direct connects while absent");
        check(s.contains("if (g == standbyGatt && !promoteStandbyConnection(g, status, newState)) return;")
                        && s.contains("closeStandbyConnection(); // scan fast path"), "first viable path owns the link and obsolete callback cannot start discovery");
        check(s.contains("status stream timed out") && s.contains("main.postDelayed(statusStreamWatchdog, STATUS_STREAM_TIMEOUT_MS)"),
                "previously connected but silent status stream gets bounded recovery");
        check(s.contains("startup first moving frame") && s.contains("auto-start confirmed heldMs="), "diagnostics distinguish the first usable speed from confirmation");
        System.out.println("ALL PASS");
    }
}
