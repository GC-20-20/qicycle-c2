package com.example.c2monitor.data;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 车辆绑定信息：持久保存已绑定的车辆 MAC 与名称。
 * 未绑定时返回 null，App 进入扫描选择流程；绑定后直接连接该地址。
 */
public final class DeviceBinding {
    private static final String PREF = "c2_binding";
    private static final String KEY_ADDRESS = "bound_address";
    private static final String KEY_NAME = "bound_name";
    private static final String KEY_SCAN_CANCELLED = "scan_cancelled";

    private DeviceBinding() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    public static String getAddress(Context c) {
        String v = prefs(c).getString(KEY_ADDRESS, null);
        return v == null || v.isEmpty() ? null : v;
    }

    public static String getName(Context c) {
        return prefs(c).getString(KEY_NAME, null);
    }

    public static boolean isBound(Context c) {
        return getAddress(c) != null;
    }

    public static void bind(Context c, String address, String name) {
        prefs(c).edit()
                .putString(KEY_ADDRESS, address)
                .putString(KEY_NAME, name == null ? "" : name)
                .commit(); // 同步写入：绑定后可能随即重连，不能丢
    }

    public static void unbind(Context c) {
        prefs(c).edit().remove(KEY_ADDRESS).remove(KEY_NAME).remove(KEY_SCAN_CANCELLED).commit();
    }

    /** 用户主动取消扫描选择：持久化，避免服务/进程重启后又自动弹候选框。 */
    public static boolean isScanCancelled(Context c) {
        return prefs(c).getBoolean(KEY_SCAN_CANCELLED, false);
    }

    public static void setScanCancelled(Context c, boolean cancelled) {
        prefs(c).edit().putBoolean(KEY_SCAN_CANCELLED, cancelled).commit();
    }
}
