import com.example.c2monitor.domain.AutoRideLogic;
import com.example.c2monitor.domain.AutoStartConfirmation;
import com.example.c2monitor.domain.RideStartBuffer;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 回归：断连保存后回到扫描；GATT 已连接但未出车速不算重连完成。 */
public class SecondRideCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static String between(String src, String start, String end) {
        int from = src.indexOf(start);
        return src.substring(from, src.indexOf(end, from + start.length()));
    }
    public static void main(String[] args) throws Exception {
        String svc = new String(Files.readAllBytes(Paths.get(
                "app/src/main/java/com/example/c2monitor/service/RideRecorderService.java")), StandardCharsets.UTF_8);
        String connected = between(svc, "if (newState == BluetoothProfile.STATE_CONNECTED)",
                "} else if (newState == BluetoothProfile.STATE_DISCONNECTED)");
        check(!connected.contains("connectAttemptGatt = null") && !connected.contains("disconnectedSinceMs = 0"),
                "link alone must not cancel first-frame timeout or disconnect grace");
        check(connected.contains("FIRST_FRAME_TIMEOUT_MS"), "no data after GATT connection has a bounded recovery time");
        String finish = between(svc, "private synchronized void finishRecording", "private void saveFinishedRide");
        check(finish.contains("ensureBoundScan();"), "auto-finish actively restores bound vehicle discovery");
        check(svc.contains("SCAN_RENEW_MS = 120_000"), "filtered scan renews before five-minute standby");
        String monitor = between(svc, "private final Runnable monitorRunnable", "private boolean gpsNeeded()");
        check(!monitor.contains("cacheStartupSample") && !monitor.contains("evaluateAutoStart"),
                "synthetic timer ticks never enter the departure cache or confirm a ride");
        check(svc.contains("startupBuffer.drain(") && svc.contains("repo.startRideWithSamples("),
                "confirmed departure keeps real buffered samples");
        check(svc.contains("if (scanCb != this || !scanning) return;"),
                "late callback cannot disable the next scan");
        check(svc.contains("if (f != null && connectAttemptGatt != null) onFirstStatusFrame(elapsed);"),
                "valid frame, not a subscription call, completes reconnection");
        AutoStartConfirmation confirmation = new AutoStartConfirmation();
        RideStartBuffer buffer = new RideStartBuffer();
        for (long departure : new long[]{1000, 321_000}) {
            for (int s = 0; s <= 12; s += 2) {
                long t = departure + s * 1000;
                double speed = s == 0 ? 4 : 12;
                buffer.add(new RideStartBuffer.Sample(1_000_000 + t, t, speed, null, null, null, null, 90, 7));
                boolean start = AutoRideLogic.shouldAutoStart(speed, confirmation.observe(speed, t), true, true);
                check(start == (s == 12), "each departure confirms after ten seconds of fresh qualifying frames, t=" + t);
            }
            RideStartBuffer.Batch batch = buffer.drain(departure + 12_000);
            check(batch.samples.size() == 7 && batch.samples.get(0).elapsedMs == departure,
                    "each ride keeps its own slow departure and all actual confirmation frames");
            check(batch.movingMs == 12_000, "pre-confirmation movement is included in ride totals");
            confirmation.reset();
            buffer.clear();
        }
        check(confirmation.observe(12, 700_000) == 0 && confirmation.observe(12, 702_000) == 2000
                        && confirmation.observe(12, 708_000) == 0,
                "a telemetry gap cannot count toward sustained speed");
        check(confirmation.observe(5, 710_000) == 0 && confirmation.observe(12, 712_000) == 0,
                "subthreshold speed resets the hold without discarding valid departure samples");
        System.out.println("ALL PASS");
    }
}
