package com.example.c2monitor.domain;

/**
 * 通知栏状态文案：中文大类 + 明确的连接状态。
 * 未连接时一定带“未连接”，不让用户误以为还在实时采数。
 */
public final class NotificationStatus {
    private NotificationStatus() {}

    /** 兼容旧调用：纯中文，不区分重连中（供回归检查使用）。 */
    public static String label(String stateName, boolean connected, boolean scanning) {
        return label(stateName, connected, scanning, false);
    }

    public static String label(String stateName, boolean connected, boolean scanning, boolean reconnecting) {
        String phase;
        if ("RECORDING".equals(stateName)) phase = "记录中";
        else if ("PAUSED".equals(stateName)) phase = "已暂停";
        else phase = "待机";

        String conn;
        if (connected) conn = "已连接 C2";
        else if (scanning) conn = "未连接 · 扫描中";
        else if (reconnecting) conn = "未连接 · 重连中";
        else conn = "未连接 C2";

        return phase + " · " + conn;
    }

    /** 本地化版本：从 strings.xml 取文案。 */
    public static String label(android.content.Context c, String stateName, boolean connected,
                               boolean scanning, boolean reconnecting) {
        int phaseId;
        if ("RECORDING".equals(stateName)) phaseId = com.example.c2monitor.R.string.notif_phase_recording;
        else if ("PAUSED".equals(stateName)) phaseId = com.example.c2monitor.R.string.notif_phase_paused;
        else phaseId = com.example.c2monitor.R.string.notif_phase_idle;

        int connId;
        if (connected) connId = com.example.c2monitor.R.string.notif_conn_connected;
        else if (scanning) connId = com.example.c2monitor.R.string.notif_conn_scanning;
        else if (reconnecting) connId = com.example.c2monitor.R.string.notif_conn_reconnecting;
        else connId = com.example.c2monitor.R.string.notif_conn_disconnected;

        return c.getString(com.example.c2monitor.R.string.trigger_format,
                c.getString(phaseId), c.getString(connId));
    }
}
