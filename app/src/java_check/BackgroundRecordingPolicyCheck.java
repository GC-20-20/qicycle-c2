import com.example.c2monitor.domain.BackgroundRecordingPolicy;

/** 用单调时钟模拟自启、八小时待机、次日起步、丢定位与权限恢复。 */
public class BackgroundRecordingPolicyCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    public static void main(String[] args) {
        long boot = 1000, morning = boot + 8 * 3600_000L;
        check(BackgroundRecordingPolicy.shouldRestartGps(boot, -1, -1, false, true), "first request starts immediately");
        check(!BackgroundRecordingPolicy.shouldRestartGps(boot + 30_000, boot, -1, true, true), "normal cold acquisition is not interrupted after 30 seconds");
        check(!BackgroundRecordingPolicy.shouldRestartGps(boot + 119_999, boot, -1, true, true), "allow a full two-minute acquisition window");
        check(BackgroundRecordingPolicy.shouldRestartGps(boot + 120_000, boot, -1, true, true), "no first fix retries after acquisition grace");
        check(!BackgroundRecordingPolicy.shouldRestartGps(boot + 29_999, boot, -1, false, true), "failed registration retries are rate limited");
        check(BackgroundRecordingPolicy.shouldRestartGps(boot + 30_000, boot, -1, false, true), "failed registration need not wait for acquisition grace");
        check(BackgroundRecordingPolicy.shouldRestartGps(morning, boot, boot + 1000, true, true), "overnight stale subscription is restarted at departure");
        check(!BackgroundRecordingPolicy.shouldRestartGps(morning + 30_000, morning, boot + 1000, true, true), "overnight fix does not shorten reacquisition grace");
        check(!BackgroundRecordingPolicy.shouldRestartGps(morning, boot, morning - 1000, true, true), "healthy GPS does not restart");
        check(BackgroundRecordingPolicy.shouldRestartGps(morning, boot, morning - 30_000, true, true), "previously healthy subscription retries after callback stall");
        check(!BackgroundRecordingPolicy.shouldRestartGps(morning, boot, boot, true, false), "idle overnight does not repeatedly restart GPS");
        check(BackgroundRecordingPolicy.shouldRestartGps(morning, boot, -1, false, true), "failed permission request can recover later");
        check(!BackgroundRecordingPolicy.needsCpu("IDLE", "NONE", true, false, false, 20, 0), "disconnected overnight needs no wake lock");
        check(!BackgroundRecordingPolicy.needsCpu("IDLE", "NONE", true, false, true, 0, 0), "stationary connected bike needs no wake lock");
        check(BackgroundRecordingPolicy.needsCpu("IDLE", "NONE", true, false, true, 8, 0), "start confirmation keeps CPU awake");
        check(!BackgroundRecordingPolicy.needsCpu("IDLE", "NONE", true, false, true, 8, 5001), "stale frame cannot hold wake lock");
        check(!BackgroundRecordingPolicy.needsCpu("IDLE", "NONE", false, false, true, 8, 0), "disabled auto recording does not hold wake lock");
        check(BackgroundRecordingPolicy.needsCpu("RECORDING", "NONE", false, false, false, 0, -1), "active ride retains timers through disconnect grace");
        check(!BackgroundRecordingPolicy.needsCpu("PAUSED", "MANUAL", false, false, false, 0, -1), "manual pause with auto disabled releases wake lock overnight");
        check(!BackgroundRecordingPolicy.needsCpu("PAUSED", "MANUAL", true, false, true, 20, 0), "manual pause never acts as auto-start confirmation");
        check(BackgroundRecordingPolicy.needsCpu("PAUSED", "AUTO", true, false, true, 0, 0), "automatic pause keeps stop confirmation timers alive");
        check(!BackgroundRecordingPolicy.needsCpu("PAUSED", "AUTO", false, false, true, 0, 0), "automatic pause without finish timers can sleep at rest");
        check(BackgroundRecordingPolicy.needsCpu("PAUSED", "AUTO", false, false, true, 3, 0), "slow riding keeps five-second resume confirmation awake");
        check(!BackgroundRecordingPolicy.canStartLocation(34, true, false, false), "Android 14 background startup without always permission stays Bluetooth-only");
        check(BackgroundRecordingPolicy.canStartLocation(34, true, true, false), "Android 14 always permission enables background GPS");
        check(BackgroundRecordingPolicy.canStartLocation(34, true, false, true), "visible app can promote to location foreground service");
        check(!BackgroundRecordingPolicy.canStartLocation(34, false, true, true), "background grant never replaces fine permission");
        check(BackgroundRecordingPolicy.canStartLocation(29, true, false, false), "Android 10 permits location foreground service startup");
        check(!BackgroundRecordingPolicy.needsGps("IDLE", morning, 0), "no GPS request after an idle overnight startup");
        check(BackgroundRecordingPolicy.needsGps("IDLE", morning, morning + 120_000), "vehicle discovery warms GPS before speed confirmation");
        check(!BackgroundRecordingPolicy.needsGps("IDLE", morning + 120_000, morning + 120_000), "parked connected bike stops GPS after preparation window");
        check(BackgroundRecordingPolicy.needsGps("RECORDING", morning + 180_000, 0), "recording keeps GPS beyond preparation window");
        check(BackgroundRecordingPolicy.needsGps("PAUSED", morning + 180_000, 0), "active ride disconnect grace retains GPS");
        check(BackgroundRecordingPolicy.monitorDelayMs("IDLE", false, 0, -1, false) == 60_000,
                "overnight standby checks once per minute instead of once per second");
        check(BackgroundRecordingPolicy.monitorDelayMs("IDLE", true, 0, 0, true) == 10_000,
                "stationary GPS preparation has a moderate watchdog interval");
        check(BackgroundRecordingPolicy.monitorDelayMs("IDLE", true, 3, 0, true) == 1000,
                "slow departure immediately enables one-second buffering");
        check(BackgroundRecordingPolicy.monitorDelayMs("RECORDING", false, 0, 6000, true) == 1000,
                "disconnect finish timers remain responsive while recording");
        System.out.println("ALL PASS");
    }
}
