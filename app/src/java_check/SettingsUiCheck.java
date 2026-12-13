import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 阶段 3：二级设置页入口与内容门禁。 */
public class SettingsUiCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static String src(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    public static void main(String[] args) throws Exception {
        String mainXml = src("app/src/main/res/layout/activity_main.xml");
        String main = src("app/src/main/java/com/example/c2monitor/MainActivity.java");
        String manifest = src("app/src/main/AndroidManifest.xml");
        String settings = src("app/src/main/java/com/example/c2monitor/ui/SettingsActivity.java");
        String xml = src("app/src/main/res/layout/activity_settings.xml");
        String repo = src("app/src/main/java/com/example/c2monitor/data/RideRepository.java");

        // 入口：标题栏右侧按钮，不是第四个 Tab。
        check(mainXml.contains("btnSettings"), "title bar has a settings button");
        check(main.contains("SettingsActivity.class"), "settings button launches SettingsActivity");
        check(!mainXml.contains("tabSettings"), "settings is not a fourth tab");

        // Manifest 注册，未导出。
        check(manifest.contains(".ui.SettingsActivity") && manifest.contains("android:exported=\"false\""),
                "SettingsActivity registered and not exported");

        // 内容：开关 + 阈值只读。
        check(xml.contains("switchAutoRecord"), "settings has auto-record switch");
        check(xml.contains("tvRuleStart") && xml.contains("tvRuleStop") && xml.contains("tvRuleAway"),
                "threshold rows have ids for runtime binding");
        check(settings.contains("AutoRideLogic.AUTO_START_KMH") && settings.contains("AutoRideLogic.AUTO_STOP_MS"),
                "threshold text generated from AutoRideLogic constants");
        String strings = src("app/src/main/res/values/strings.xml");
        String english = src("app/src/main/res/values-en/strings.xml");
        check(xml.contains("tvAboutVersion")
                        && strings.contains("name=\"settings_about_text\">版本 %1$s")
                        && english.contains("name=\"settings_about_text\">Version %1$s")
                        && settings.contains("getString(R.string.settings_about_text, BuildConfig.VERSION_NAME)"),
                "about shows the APK version in both languages");
        check(settings.contains("exportData(pendingExportOptions, data.getData(), BuildConfig.VERSION_NAME)"),
                "backup metadata uses the same APK version");
        check(settings.contains("isAutoRecordEnabled") && settings.contains("setAutoRecordEnabled"),
                "settings reads and writes auto-record toggle");
        check(repo.contains("isAutoRecordEnabled"), "toggle persisted via repository");

        System.out.println("ALL PASS");
    }
}
