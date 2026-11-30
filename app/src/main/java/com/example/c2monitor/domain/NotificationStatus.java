package com.example.c2monitor.domain;

/**
 * 通知栏状态文案：中文大类 + 明确的连接状态。
 * 未连接时一定带“未连接”，不让用户误以为还在实时采数。
 */
public final class NotificationStatus {
    private NotificationStatus() {}

    /** 兼容旧调用：不区分重连中。 */
    public static String label(String stateName, boolean connected, boolean scanning) {
        return label(stateName, connected, scanning, false);
    }

    /**
     * @param stateName    RecordingState.name()
     * @param connected    蓝牙是否连接
     * @param scanning     是否正在扫描
     * @param reconnecting 是否正在直连重试/等待重连
     * @return 通知栏状态短句
     */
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
}
