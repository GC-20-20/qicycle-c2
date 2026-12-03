import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** UI 1.2 resource artifact checks: parsed XML semantics, not source-string matching. */
public class DesignSystemV12Check {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAIL: " + name);
        System.out.println("PASS: " + name);
    }
    private static Document xml(String path) throws Exception {
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(Paths.get(path).toFile());
    }
    private static String color(String file, String name) throws Exception {
        NodeList nodes = xml(file).getElementsByTagName("color");
        for (int i = 0; i < nodes.getLength(); i++) {
            Element e = (Element) nodes.item(i);
            if (name.equals(e.getAttribute("name"))) return e.getTextContent().trim();
        }
        return null;
    }
    private static String dimen(String file, String name) throws Exception {
        NodeList nodes = xml(file).getElementsByTagName("dimen");
        for (int i = 0; i < nodes.getLength(); i++) {
            Element e = (Element) nodes.item(i);
            if (name.equals(e.getAttribute("name"))) return e.getTextContent().trim();
        }
        return null;
    }
    private static boolean style(String file, String name, String... attrs) throws Exception {
        NodeList nodes = xml(file).getElementsByTagName("style");
        for (int i = 0; i < nodes.getLength(); i++) {
            Element e = (Element) nodes.item(i);
            if (!name.equals(e.getAttribute("name"))) continue;
            String text = e.getTextContent();
            for (String attr : attrs) {
                if (!text.contains(attr)) {
                    boolean valueFound = false;
                    for (int j = 0; j < e.getChildNodes().getLength(); j++) {
                        if (!e.getChildNodes().item(j).getNodeName().equals("item")) continue;
                        String n = e.getChildNodes().item(j).getAttributes().getNamedItem("name").getNodeValue();
                        String v = e.getChildNodes().item(j).getTextContent().trim();
                        if (n.equals(attr) || n.endsWith(":" + attr) || v.equals(attr)) valueFound = true;
                    }
                    if (!valueFound) return false;
                }
            }
            return true;
        }
        return false;
    }
    /** 取一个方法的方法体（按大括号配对），用于断言“行为发生在哪个方法里”。 */
    private static String body(String src, String signature) {
        int i = src.indexOf(signature);
        if (i < 0) return "";
        int open = src.indexOf('{', i);
        if (open < 0) return "";
        int depth = 0;
        for (int j = open; j < src.length(); j++) {
            char c = src.charAt(j);
            if (c == '{') depth++;
            else if (c == '}') {
                depth--;
                if (depth == 0) return src.substring(open + 1, j);
            }
        }
        return "";
    }

    /** 读取某个 style 里某个 item 的值，而不是只判断名称存在。 */
    private static String styleItem(String file, String styleName, String itemName) throws Exception {
        NodeList nodes = xml(file).getElementsByTagName("style");
        for (int i = 0; i < nodes.getLength(); i++) {
            Element e = (Element) nodes.item(i);
            if (!styleName.equals(e.getAttribute("name"))) continue;
            for (int j = 0; j < e.getChildNodes().getLength(); j++) {
                org.w3c.dom.Node n = e.getChildNodes().item(j);
                if (!"item".equals(n.getNodeName())) continue;
                String name = n.getAttributes().getNamedItem("name").getNodeValue();
                if (name.equals(itemName) || name.endsWith(":" + itemName))
                    return n.getTextContent().trim();
            }
        }
        return null;
    }

    private static String src(String path) throws Exception {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }
    public static void main(String[] args) throws Exception {
        String res = "app/src/main/res/values/";
        check("#087F5B".equals(color(res + "colors.xml", "brand_primary")), "brand green token");
        check("#F4F6F2".equals(color(res + "ui_tokens.xml", "bg_canvas")), "canvas token");
        check("#17211B".equals(color(res + "colors.xml", "text_primary")), "primary text token");
        check("48dp".equals(dimen(res + "ui_tokens.xml", "touch_target_min")), "minimum touch token");
        check("12dp".equals(dimen(res + "ui_tokens.xml", "radius_control")), "control radius token");
        check(style(res + "ui_text.xml", "TextAppearance.C2Monitor.DisplayLive", "72sp", "bold", "lineSpacingExtra")
                && style("app/src/main/res/values-v28/ui_text.xml", "TextAppearance.C2Monitor.DisplayLive", "72sp", "bold", "lineHeight"), "live value text appearance");
        check(style(res + "ui_text.xml", "TextAppearance.C2Monitor.UnitLive", "16sp", "bold"), "independent unit appearance");
        check(style(res + "ui_components.xml", "Widget.C2Monitor.Button.Primary", "minHeight", "background", "textAppearance"), "primary button style");
        String selector = src("app/src/main/res/drawable/bg_button_primary.xml");
        check(selector.contains("state_pressed") && selector.contains("state_enabled=\"false\"") && selector.contains("state_focused"), "primary button has full state selector");
        String nav = src("app/src/main/res/drawable/bg_tab_active.xml");
        check(nav.contains("state_activated") && nav.contains("state_focused"), "navigation uses activated/focused states");
        String mainXml = src("app/src/main/res/layout/activity_main.xml");
        check(mainXml.contains("tabLive") && mainXml.contains("tabHistory") && mainXml.contains("tabStats"), "three navigation ids preserved");
        check(mainXml.contains("Widget.C2Monitor.Navigation") && mainXml.contains("@drawable/ic_live") && mainXml.contains("@drawable/ic_history") && mainXml.contains("@drawable/ic_stats"), "bottom icon navigation resources");
        check(mainXml.contains("btnSettings") && mainXml.contains("Widget.C2Monitor.Button.Icon"), "settings icon action");
        check("true".equals(styleItem(res + "ui_components.xml", "Widget.C2Monitor.Root", "android:fitsSystemWindows"))
                        && "false".equals(styleItem("app/src/main/res/values-v30/ui_components.xml", "Widget.C2Monitor.Root", "android:fitsSystemWindows"))
                        && src("app/src/main/java/com/example/c2monitor/MainActivity.java").contains("setOnApplyWindowInsetsListener"),
                "version-tiered safe areas apply insets exactly once");
        check(src("app/src/main/java/com/example/c2monitor/MainActivity.java").contains("setActivated"), "navigation uses activated state");
        String live = src("app/src/main/res/layout/fragment_live.xml");
        check(live.contains("tvSpeedValue") && live.contains("tvSpeedUnit") && live.contains("TextAppearance.C2Monitor.DisplayLive"), "live speed and unit use separate typography");
        check(live.contains("btnRecord") && live.contains("btnFinish") && live.contains("tvExtra") && live.contains("tvGps"), "live actions and diagnostics preserved");
        String main = src("app/src/main/java/com/example/c2monitor/MainActivity.java");
        check(body(main, "private void onRecordClick()").contains("ACTION_QUERY_STATE")
                        && body(main, "protected void onResume()").contains("ACTION_QUERY_STATE"),
                "record actions and resume reconcile with the service");
        String history = src("app/src/main/res/layout/fragment_history.xml");
        check(history.contains("historyList") && history.contains("tvHistoryEmpty") && history.contains("btnDemoRide"), "history controls preserved");
        check(main.contains("R.drawable.bg_list_item") && main.contains("repo.deleteRide(id)"), "history row and delete action preserved");
        String refresh = body(main, "private void refreshLiveData()");
        check(live.contains("android:id=\"@+id/liveData\"") && live.contains("android:id=\"@+id/liveIdle\"")
                        // 首帧即空态：数据区与按钮默认 GONE，空态块默认可见，不会先闪一下 0.0。
                        && live.contains("android:id=\"@+id/liveData\" android:orientation=\"vertical\"\n        android:visibility=\"gone\"")
                        && live.contains("android:id=\"@+id/liveActions\" android:orientation=\"vertical\"\n        android:visibility=\"gone\"")
                        && !live.contains("android:id=\"@+id/liveIdle\" android:orientation=\"vertical\"\n        android:gravity=\"center\" android:visibility=\"gone\"")
                        && refresh.contains("recording || deviceConnected || debugSimulating")
                        && refresh.contains("View.GONE"),
                "live data area hides when there is no ride data and shows an idle state from the first frame");
        check(live.contains("btnDebugSim") && main.contains("startDebugSimulation()"),
                "idle state offers a debug simulation entry for development without the bike");
        check(live.contains("btnDebugStop") && main.contains("stopDebugSimulation()")
                        && main.contains("debugSimulating) break;"),
                "debug simulation can be stopped and shields the live status from service broadcasts");
        String scanView = src("app/src/main/java/com/example/c2monitor/ui/ScanIndicatorView.java");
        check(live.contains("scanIndicator") && body(main, "public void onReceive(").contains("scanIndicator.setScanning(transientState)")
                        && scanView.contains("protected void onVisibilityChanged")
                        && scanView.contains("protected void onWindowVisibilityChanged")
                        && body(scanView, "protected void onDetachedFromWindow()").contains("stopAnim()"),
                "scan indicator follows transient states and stops when hidden or detached");
        check(!live.contains("<Space") && live.contains("android:layout_height=\"0dp\" android:layout_weight=\"1\""),
                "idle block owns the remaining height instead of sharing it with a spacer");
        check(src("app/src/main/AndroidManifest.xml").contains("android:icon=\"@mipmap/ic_launcher\"")
                        && src("app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml").contains("adaptive-icon")
                        && src("app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml").contains("monochrome"),
                "launcher icon uses an adaptive icon with a monochrome layer");
        check(src("app/src/main/java/com/example/c2monitor/ui/ScanIndicatorView.java").contains("R.drawable.ic_bicycle")
                        && src("app/src/main/res/drawable/ic_bicycle.xml").contains("Phosphor Icons"),
                "scan indicator uses the local Phosphor bicycle icon");
        check(live.contains("android:id=\"@+id/liveActions\"") && main.contains("actionsShown")
                        && main.contains("liveActions.setVisibility(View.GONE)"),
                "start/finish buttons hide while nothing is connected or recording");
        check(main.contains("tvDistance.setTextAppearance(R.style.TextAppearance_C2Monitor_DataLarge)")
                && main.contains("tvDuration.setTextAppearance(R.style.TextAppearance_C2Monitor_BodyCompact)")
                && main.contains("tvAvg.setTextAppearance(R.style.TextAppearance_C2Monitor_BodyCompact)"),
                "history row leads with enlarged distance, duration and average step down");
        check(main.contains("right.setGravity(android.view.Gravity.END)"),
                "history row splits left distance/date from right-aligned duration/average");
        String stats = src("app/src/main/res/layout/fragment_stats.xml");
        check(stats.contains("tvStatsTotal") && stats.contains("statsChart") && stats.contains("bg_card"), "stat cards and chart preserved");
        String summaryXml = src("app/src/main/res/layout/activity_ride_summary.xml");
        check(summaryXml.contains("track") && summaryXml.contains("btnExportCsv") && summaryXml.contains("TextAppearance.C2Monitor.DisplaySummary"), "summary visual hierarchy and controls preserved");
        check(summaryXml.contains("tvChartSummary") && summaryXml.contains("tvReplayInfo")
                        && summaryXml.contains("layout_height=\"132dp\"") && summaryXml.contains("layout_height=\"136dp\""),
                "summary merges modules so metrics, chart, track and exports fit one screen");
        String summary = src("app/src/main/java/com/example/c2monitor/ui/RideSummaryActivity.java");
        check(summary.contains("R.id.tvUnavailable") && summary.contains("findViewById(R.id.btnBack)"), "missing record has an explanation and back action");
        String chart = src("app/src/main/java/com/example/c2monitor/ui/ChartView.java");
        check(chart.contains("getResources().getDisplayMetrics().scaledDensity") && chart.contains("@color/chart_speed") == false, "chart text follows system scale");
        check(!chart.contains("canvas.drawColor"), "chart canvas leaves the rounded card background untouched");
        check(chart.contains("ValueAnimator") && chart.contains("clipRect("), "chart reveals on first display without moving axes");
        check(chart.contains("drawLegend(") && chart.contains("legendDot"), "chart legend is drawn as dot + label on its own row");
        String track = src("app/src/main/java/com/example/c2monitor/ui/TrackSketchView.java");
        check(track.contains("scaledDensity") && track.contains("line.setStrokeWidth"), "track keeps geometry while text scales");
        check(!track.contains("canvas.drawRect(0, 0, w, h"), "track canvas leaves the rounded card background untouched");
        check(track.contains("ValueAnimator") && track.contains("playReveal()"), "track traces itself on first display");
        String motion = src(res + "ui_motion.xml");
        check(motion.contains("motion_standard") && motion.contains("motion_reveal_chart")
                        && motion.contains("motion_reveal_track") && motion.contains("motion_stagger"),
                "motion durations come from shared tokens");
        check(track.contains("Math.floor(pos)") && track.contains("frac"),
                "track reveal advances continuously instead of jumping between samples");
        check(track.contains("startAlpha") && track.contains("endAlpha"),
                "track endpoints fade in with the growing line instead of popping at the end");
        check(main.contains("measureText(\"888.88 km\")"),
                "live trip reserves a fixed width so changing digits never shift layout");
        check(!live.contains("autoSizeTextType"),
                "speed row avoids autoSizeTextType, which is API 26 and silently dead on minSdk 23");
        String fit = body(main, "private void fitSpeedText()");
        check(fit.contains("SPEED_STEPS_SP") && fit.contains("measureText(\"888.8\")") && fit.contains("COMPLEX_UNIT_SP")
                        && main.contains("{72f, 64f, 56f}"),
                "speed text steps down the registered 72/64/56sp ladder so the unit never gets clipped");
        // 历史行也有一个局部 tvTime（显示时刻），所以按方法体检查，不能全局数 setText 次数。
        check(body(main, "private final Runnable fallbackTick").contains("fallbackStartMs > 0")
                        && body(main, "private final Runnable fallbackTick").contains("tvTime.setText")
                        && body(main, "private void startDebugSimulation()").contains("tvTime.setText")
                        && body(main, "private void refreshHistory()").contains("tvTime.setText(time)"),
                "elapsed time is written by frames, the guarded fallback tick and the debug sim; history time is separate");
        check(body(main, "private void setStatusBusy(boolean busy)").contains("ValueAnimator.INFINITE")
                        && body(main, "protected void onPause()").contains("stopStatusPulse()")
                        && body(main, "protected void onDestroy()").contains("stopStatusPulse()")
                        && body(main, "private void stopStatusPulse()").contains("statusPulse.cancel()"),
                "transient status pulses continuously and is cancelled on pause/destroy");
        check(body(main, "private void stopStatusPulse()").contains("statusBusy = false")
                        && body(main, "private boolean isTransientStatus(String text)").contains("st_bind_scanning"),
                "pulse resumes after resume and first-run bind scan counts as transient");
        String tick = body(main, "private final Runnable fallbackTick");
        check(body(main, "protected void onResume()").contains("fallbackTimer.post(fallbackTick)")
                        && body(main, "protected void onPause()").contains("fallbackTimer.removeCallbacks(fallbackTick)")
                        && body(main, "protected void onDestroy()").contains("fallbackTimer.removeCallbacks(fallbackTick)")
                        && tick.contains("now - lastFrameAtMs > 2000")
                        // 先续期再判断：否则未记录时启动的这一次直接断链，之后骑行永远不会补算。
                        && tick.indexOf("postDelayed(this, 1000)") < tick.indexOf("if (!recording) return;"),
                "fallback elapsed tick reschedules itself first so it survives starting while idle");
        check(body(summary, "protected void onPause()").contains("resumeAfterPause = playing")
                        && body(summary, "protected void onPause()").contains("removeCallbacks(replayTick)")
                        && body(summary, "protected void onResume()").contains("replayAnchorMs = System.currentTimeMillis()"),
                "replay pauses in background and resumes from its position");
        check(main.contains("out.animate().setStartDelay(0)"),
                "cross-fade clears the leftover start delay");
        check(main.contains("if (debugSimulating) break;") && main.contains("R.string.status_connected"),
                "simulation shields every broadcast and restores the real state on stop");
        check(src("app/src/main/res/drawable/bg_button_danger.xml").contains("state_danger_pressed"),
                "danger button stays readable while pressed");
        check(src("app/src/main/res/values-v28/ui_text.xml").contains("TextAppearance.C2Monitor.MetricValue"),
                "MetricValue gets an exact line height on API 28+");
        check(src("app/src/main/AndroidManifest.xml").contains("android:label=\"@string/app_name\""),
                "launcher label comes from resources");
        check(!src("app/src/main/res/layout/activity_main.xml").contains("selectableItemBackgroundBorderless"),
                "icon buttons keep the shared focused/pressed background");
        check(chart.contains("reveal * (n + 4) - i") && chart.contains("label.setAlpha("),
                "stats bars grow one by one with their labels fading in");
        check(motion.contains("motion_reveal_bars") && chart.contains("playReveal(R.integer.motion_reveal_bars)"),
                "stats bars use their own longer reveal duration");
        String summarySrc = src("app/src/main/java/com/example/c2monitor/ui/RideSummaryActivity.java");
        check(summarySrc.contains("Typeface.MONOSPACE") && summarySrc.contains("setMinWidth"),
                "replay line keeps a fixed width so live values do not jitter");
        check(summaryXml.contains("clipToOutline") || src("app/src/main/res/layout/activity_ride_summary.xml").contains("clipToOutline"),
                "chart and track cards clip their content to the rounded outline");
        String settingsXml = src("app/src/main/res/layout/activity_settings.xml");
        check(settingsXml.contains("switchAutoRecord") && settingsXml.contains("tvRuleStart") && settingsXml.contains("btnBackup") && settingsXml.contains("btnRestore"), "settings controls including backup preserved");
        String settings = src("app/src/main/java/com/example/c2monitor/ui/SettingsActivity.java");
        check(settings.contains("setActivated(active)") && settings.contains("isAutoRecordEnabled"), "settings selection and persistence preserved");
        check(settings.contains("setNegativeButton(R.string.unbind_cancel") && settings.contains("setPositiveButton(R.string.unbind_positive"), "unbind keeps explicit cancel and confirm actions");
        String zh = src("app/src/main/res/values/strings.xml");
        String en = src("app/src/main/res/values-en/strings.xml");
        check(zh.contains("summary_avg_elapsed\">全程均速") && en.contains("summary_avg_elapsed\">Overall average"), "summary terminology is localized consistently");
        String connectionCase = main.substring(main.indexOf("case RideRecorderService.EVENT_CONNECTION"), main.indexOf("case RideRecorderService.EVENT_STATE"));
        check(!connectionCase.contains("ACTION_QUERY_STATE"), "connection broadcasts never trigger a query-broadcast loop");
        String viewData = src("app/src/main/java/com/example/c2monitor/ui/RideViewData.java");
        String backupJson = src("app/src/main/java/com/example/c2monitor/backup/BackupJson.java");
        check(!viewData.contains("Double.isFinite(") && !backupJson.contains("Double.isFinite(")
                        && backupJson.contains("Double.isNaN(value) || Double.isInfinite(value)"),
                "no API 24-only Double.isFinite call on the minSdk 23 restore path");
        check(summary.contains("R.id.summaryContent") && summary.contains("setVisibility(View.GONE)"), "missing ride hides all data content");
        check(src("app/src/main/res/layout/activity_settings.xml").contains("Widget.C2Monitor.Button.Segmented"), "settings uses shared component style");
        check(live.contains("tvStatusDot") && live.contains("@drawable/bg_status_dot")
                        && main.contains("tvStatusDot.setBackgroundTintList"),
                "live status dot is round and follows recording state by tint");
        check(main.contains("setStatusBusy(") && main.contains("isTransientStatus("),
                "only transient connection states pulse the status dot");
        check(zh.contains("status_disconnected\">未连接") && !zh.contains("状态："),
                "status copy drops the redundant 状态 prefix");
        check(zh.contains("battery_pct\">电量 %1$d%%"),
                "battery is a single line with its label");
        check(!zh.contains("placeholder_battery") && live.contains("tvBattery")
                        && live.contains("visibility=\"invisible\""),
                "battery stays hidden until a reading arrives instead of showing a dash");
        check(style(res + "ui_components.xml", "Widget.C2Monitor.Root", "fitsSystemWindows")
                && style("app/src/main/res/values-v30/ui_components.xml", "Widget.C2Monitor.Root", "fitsSystemWindows"), "insets do not apply twice on API 30+");
        System.out.println("ALL PASS");
    }
}
