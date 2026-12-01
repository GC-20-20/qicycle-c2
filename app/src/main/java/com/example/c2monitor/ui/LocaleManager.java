package com.example.c2monitor.ui;

import android.content.Context;
import android.content.res.Configuration;

import java.util.Locale;

/**
 * 语言切换：跟随系统 / 中文 / 英文。零依赖，用 Configuration.setLocale 实现。
 * 选择持久化在 SharedPreferences；Activity 创建前用 attachBaseContext 应用。
 */
public final class LocaleManager {
    public static final String PREF = "c2_locale";
    public static final String KEY = "language";
    public static final String FOLLOW_SYSTEM = "system";
    public static final String CHINESE = "zh";
    public static final String ENGLISH = "en";

    private LocaleManager() {}

    /** 读取用户选择：system / zh / en。 */
    public static String getChoice(Context c) {
        String v = c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, FOLLOW_SYSTEM);
        return v == null ? FOLLOW_SYSTEM : v;
    }

    public static void setChoice(Context c, String choice) {
        // 同步提交：调用方可能随即重启进程，apply() 的异步写会来不及落盘导致切换失效。
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY, choice).commit();
    }

    /**
     * 返回应使用的 Locale：system 时跟随系统（中文 zh / 其他 en），
     * 明确选择时固定中文或英文。
     */
    public static Locale locale(Context c) {
        String choice = getChoice(c);
        if (CHINESE.equals(choice)) return Locale.SIMPLIFIED_CHINESE;
        if (ENGLISH.equals(choice)) return Locale.ENGLISH;
        // 跟随系统：系统语言以 zh 开头用中文，其他一律英文。
        Locale sys = c.getResources().getConfiguration().locale;
        return sys != null && sys.getLanguage().startsWith("zh")
                ? Locale.SIMPLIFIED_CHINESE : Locale.ENGLISH;
    }

    /** 在 attachBaseContext 中调用，返回已套用目标语言的 Context。 */
    public static Context attach(Context c) {
        Locale target = locale(c);
        Locale.setDefault(target);
        Configuration cfg = new Configuration(c.getResources().getConfiguration());
        cfg.setLocale(target);
        return c.createConfigurationContext(cfg);
    }
}
