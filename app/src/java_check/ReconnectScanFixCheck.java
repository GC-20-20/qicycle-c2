import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 扫描/重连：已绑定时只连绑定地址、扫描超时状态复位、重扫清理直连计数。 */
public class ReconnectScanFixCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static String src(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    public static void main(String[] args) throws Exception {
        String svc = src("app/src/main/java/com/example/c2monitor/service/RideRecorderService.java");

        // 1. 已绑定：只连绑定地址，绝不按名字连到别的车。
        check(svc.contains("if (!targetAddress.equals(addr)) return;"),
                "bound mode connects only to the bound address");
        check(!svc.contains("if (!known && !named) return;"),
                "no name-based auto-connect to arbitrary C2 bikes");

        // 2. 扫描超时必须复位 UI 状态，不能一直显示“扫描中…”。
        check(svc.contains("emitStatus(lstr(R.string.st_no_vehicle_retry))"),
                "scan timeout reports real state instead of leaving 扫描中");
        check(svc.contains("if (!deviceConnected) scheduleReconnect(15000);"),
                "scan timeout still schedules next attempt");

        // 3. 每次重新扫描都清掉旧直连计数。
        check(svc.contains("reconnectAttempts = 0;"), "fresh scan resets direct-retry counter");

        // 4. 未绑定时重连不进入直连循环，回到扫描选择。
        check(svc.contains("DeviceBinding.getAddress(RideRecorderService.this) == null) {\n                if (!bindCancelled) startBindScan();"),
                "unbound reconnect returns to scan-and-select");

        System.out.println("ALL PASS");
    }
}
