import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 调试功能总开关门禁：单一总开关统一控制全部调试入口，默认关闭。 */
public class DebugMasterSwitchCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static String src(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    public static void main(String[] args) throws Exception {
        String cfg = src("app/src/main/java/com/example/c2monitor/debug/DebugSettings.java");
        String main = src("app/src/main/java/com/example/c2monitor/MainActivity.java");
        String settings = src("app/src/main/java/com/example/c2monitor/ui/SettingsActivity.java");
        String settingsXml = src("app/src/main/res/layout/activity_settings.xml");
        String zh = src("app/src/main/res/values/strings.xml");
        String en = src("app/src/main/res/values-en/strings.xml");

        // 单一开关：独立 SharedPreferences，默认关闭。
        check(cfg.contains("c2_debug") && cfg.contains("getBoolean(KEY_ENABLED, false)"),
                "debug master switch defaults to off in dedicated preferences");
        check(cfg.contains("putBoolean(KEY_ENABLED, enabled)") && cfg.contains("commit()"),
                "debug master switch persists synchronously");
        String cfgCode = cfg.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)//.*$", "");
        check(!cfgCode.contains("RideRepository") && !cfgCode.contains("BackupManager"),
                "debug state is not part of backup/restore");

        // 设置页入口位于“关于”之前，中英文案齐全。
        check(settingsXml.contains("switchDebug")
                && settingsXml.indexOf("switchDebug") < settingsXml.indexOf("settings_about"),
                "settings has debug switch before About section");
        check(settings.contains("bindDebugSwitch") && settings.contains("DebugSettings.isEnabled")
                && settings.contains("DebugSettings.setEnabled"),
                "settings binds debug switch to master preference");
        check(zh.contains("settings_debug") && zh.contains("settings_debug_desc")
                && en.contains("settings_debug") && en.contains("settings_debug_desc"),
                "debug switch strings are localized");

        // 三个调试入口全部由总开关控制显隐。
        check(main.contains("applyDebugVisibility()"), "main applies debug visibility");
        check(main.contains("btnDebugSim.setVisibility(enabled ? View.VISIBLE : View.GONE)")
                && main.contains("btnDemoRide.setVisibility(enabled ? View.VISIBLE : View.GONE)"),
                "simulation and demo-ride entries follow master switch");
        check(main.contains("if (!enabled)") && main.contains("if (debugSimulating) stopDebugSimulation();"),
                "turning off stops an active simulation");
        check(main.contains("DebugSettings.isEnabled(this)") && main.contains("private void startDebugSimulation()")
                && main.contains("private void generateDemoRide()"),
                "entry points are guarded by master switch");
        check(main.contains("applyDebugVisibility();\n        super.onResume();")
                || main.contains("super.onResume();\n        applyDebugVisibility();"),
                "debug visibility refreshed when returning from settings");

        System.out.println("ALL PASS");
    }
}
