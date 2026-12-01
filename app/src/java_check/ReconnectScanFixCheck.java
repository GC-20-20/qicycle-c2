import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 断联后重连修复：按已知 MAC 认车、扫描超时状态复位、扫描重启清理直连计数。 */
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

        // 1. 扫描回调不能只认广播里的设备名：广告包常省略名称。
        check(svc.contains("boolean known = targetAddress != null && targetAddress.equals(d.getAddress());"),
                "scan callback accepts known MAC even without advertised name");
        check(svc.contains("boolean named = C2Protocol.TARGET_NAME.equals(name);")
                        && svc.contains("if (!known && !named) return;"),
                "scan callback still accepts advertised target name");
        check(!svc.contains("if (d == null || d.getName() == null) return;"),
                "no early-return on missing advertised name");

        // 2. 扫描超时必须复位 UI 状态，不能一直显示“扫描中…”。
        check(svc.contains("emitStatus(lstr(R.string.st_no_vehicle_retry))"),
                "scan timeout reports real state instead of leaving 扫描中");
        check(svc.contains("if (!deviceConnected) scheduleReconnect(15000);"),
                "scan timeout still schedules next attempt");

        // 3. 每次重新扫描都清掉旧直连计数，避免计数耗尽导致跳过直连。
        check(svc.contains("reconnectAttempts = 0;"), "fresh scan resets direct-retry counter");

        // 4. 扫描兜底不再清掉已知 MAC（名称缺失时还能按地址认车）。
        check(!svc.contains("reconnectAttempts = 0;\n                targetAddress = null;\n                startBle();"),
                "rescan fallback keeps known address for name-less advertisements");

        System.out.println("ALL PASS");
    }
}
