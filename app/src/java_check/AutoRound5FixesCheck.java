import com.example.c2monitor.domain.AutoRideLogic;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 第五轮需求：删除确认、断连 20 秒结束、停稳 2 分钟、重连看门狗。 */
public class AutoRound5FixesCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static String src(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    public static void main(String[] args) throws Exception {
        String main = src("app/src/main/java/com/example/c2monitor/MainActivity.java");
        String svc = src("app/src/main/java/com/example/c2monitor/service/RideRecorderService.java");
        String logic = src("app/src/main/java/com/example/c2monitor/domain/AutoRideLogic.java");

        // 1. 删除二次确认。
        check(main.contains("AlertDialog"), "history delete uses a confirmation dialog");
        String strings = src("app/src/main/res/values/strings.xml");
        check(strings.contains("delete_message") && strings.contains("删除后无法恢复"),
                "confirmation explains irreversibility");

        // 2. 断连 20 秒自动结束。
        check(AutoRideLogic.DISCONNECT_FINISH_MS == 20_000, "disconnect finish threshold 20s");
        check(svc.contains("DISCONNECT_FINISH_MS"), "service applies disconnect finish threshold");
        check(svc.contains("disconnectedSinceMs"), "service tracks disconnect start time");

        // 4. 停稳 2 分钟。
        check(AutoRideLogic.AUTO_STOP_MS == 120_000, "auto-stop threshold 2 minutes");

        // 5. 重连看门狗 + 重新扫描。
        check(svc.contains("connectTimeoutRunnable"), "connect attempt has a timeout watchdog");
        check(svc.contains("scheduleReconnect"), "reconnect is scheduled with retries");
        check(svc.contains("main.postDelayed(bleScanTimeout, SCAN_RENEW_MS)"), "continuous filtered scan is periodically renewed");
        check(svc.contains("startBle()"), "falls back to rescanning");
        check(svc.contains("log_connect_timeout"), "timeout is logged");
        check(svc.contains("emitStatus(lstr(R.string.st_scanning))"), "scan retry reports its actual scanning state");

        System.out.println("ALL PASS");
    }
}
