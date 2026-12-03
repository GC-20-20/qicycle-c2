package com.example.c2monitor.debug;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 调试功能总开关：默认关闭，需用户在设置页显式开启。
 * 用独立 SharedPreferences 而非 RideRepository：调试状态属于本机开发辅助，
 * 不随骑行数据/正式设置进入备份恢复流程。
 */
public final class DebugSettings {
    private static final String PREF = "c2_debug";
    private static final String KEY_ENABLED = "enabled";

    private DebugSettings() {}

    /** 默认关闭：正式使用时不露出任何调试入口。 */
    public static boolean isEnabled(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false);
    }

    public static void setEnabled(Context c, boolean enabled) {
        // 同步提交：调用方可能随即重启 Activity，apply() 的异步写会来不及落盘。
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_ENABLED, enabled).commit();
    }
}
