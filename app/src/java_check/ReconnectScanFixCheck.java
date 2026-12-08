import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 扫描/重连：只连绑定地址，持续过滤扫描，无车时不进行盲目直连。 */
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

        // 2. 持续扫描与 UI 状态一致，续订时不留等待盲区。
        check(svc.contains("emitStatus(lstr(R.string.st_scanning))"),
                "bound standby reports an active scan");
        check(svc.contains("if (!deviceConnected) startBle();"),
                "scan renewal immediately starts the next scan");

        // 3. 重试只恢复扫描，不再对不在场的车辆重复直连。
        String retry = svc.substring(svc.indexOf("private final Runnable reconnectRunnable"),
                svc.indexOf("private final Runnable connectTimeoutRunnable"));
        check(retry.contains("startBle();") && !retry.contains("getRemoteDevice"),
                "reconnect waits for advertising instead of blind GATT attempts");

        // 4. 未绑定时重连不进入直连循环，回到扫描选择。
        check(svc.contains("DeviceBinding.getAddress(RideRecorderService.this) == null) {\n                if (!bindCancelled) startBindScan();"),
                "unbound reconnect returns to scan-and-select");

        System.out.println("ALL PASS");
    }
}
