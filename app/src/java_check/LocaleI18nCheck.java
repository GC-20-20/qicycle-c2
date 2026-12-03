import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** 中英文切换门禁：资源齐全、切换机制、布局与代码均使用资源。 */
public class LocaleI18nCheck {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static String src(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    public static void main(String[] args) throws Exception {
        String zh = src("app/src/main/res/values/strings.xml");
        String en = src("app/src/main/res/values-en/strings.xml");
        String manager = src("app/src/main/java/com/example/c2monitor/ui/LocaleManager.java");
        String settings = src("app/src/main/java/com/example/c2monitor/ui/SettingsActivity.java");
        String main = src("app/src/main/java/com/example/c2monitor/MainActivity.java");

        // 1. 中英文资源数量一致，key 集合相同。
        java.util.Set<String> zhKeys = keys(zh), enKeys = keys(en);
        check(zhKeys.equals(enKeys), "Chinese and English string key sets match");
        check(zhKeys.size() > 100, "string resources cover all UI text (" + zhKeys.size() + " keys)");

        // 2. 语言切换机制：跟随系统 / 中文 / 英文 + 立即重建。
        check(manager.contains("FOLLOW_SYSTEM") && manager.contains("CHINESE") && manager.contains("ENGLISH"),
                "three language choices supported");
        check(manager.contains("getResources().getConfiguration().locale") && manager.contains("startsWith(\"zh\")"),
                "default follows system locale (zh -> Chinese, else English)");
        check(manager.contains("createConfigurationContext"), "attachBaseContext applies locale");
        check(settings.contains("btnLangSystem") && settings.contains("btnLangChinese") && settings.contains("btnLangEnglish"),
                "settings exposes language buttons");
        check(settings.contains("setActivated(active)") && settings.contains("setSelected(active)"),
                "language buttons use the same activated state as home tabs");
        String settingsXml = src("app/src/main/res/layout/activity_settings.xml");
        String styles = src("app/src/main/res/values/ui_components.xml");
        check(settingsXml.contains("Widget.C2Monitor.Button.Segmented")
                        && styles.contains("stateListAnimator\">@null") && styles.contains("elevation\">0dp"),
                "language buttons use shared flat component style");
        check(settings.contains("FLAG_ACTIVITY_CLEAR_TASK") && settings.contains("startActivity(i)"),
                "language change relaunches the app with a cleared task");
        check(settings.contains(".commit()") || src("app/src/main/java/com/example/c2monitor/ui/LocaleManager.java").contains(".commit()"),
                "language choice is persisted synchronously before restart");
        check(!main.contains("onActivityResult"),
                "obsolete activity-result refresh removed in favor of app restart");

        // 3. 布局无硬编码中文。
        for (String p : new String[]{"activity_main.xml", "fragment_live.xml", "fragment_history.xml",
                "fragment_stats.xml", "activity_settings.xml", "activity_ride_summary.xml"}) {
            String xml = src("app/src/main/res/layout/" + p);
            check(!xml.matches("(?s).*android:text=\"[^\"@][^\"]*[\\u4e00-\\u9fff][^\"]*\".*"),
                    p + " has no hardcoded Chinese text");
        }

        // 4. 生产代码的主要文案都走资源。
        String svc = src("app/src/main/java/com/example/c2monitor/service/RideRecorderService.java");
        check(svc.contains("R.string.st_scanning") && svc.contains("R.string.notif_alert_title"),
                "service status and notification text localized");

        System.out.println("ALL PASS");
    }

    private static java.util.Set<String> keys(String xml) {
        java.util.Set<String> out = new java.util.HashSet<>();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("<string name=\"([^\"]+)\"").matcher(xml);
        while (m.find()) out.add(m.group(1));
        return out;
    }
}
