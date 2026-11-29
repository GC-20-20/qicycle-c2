# C2 Monitor — 构建与使用

## 这是什么

一个**一体化 Android App**，替代手工复制 HEX：自己扫描、连接、订阅通知、发只读查询、自动解析电量和速度候选值。

- 不登录骑记云端、不读旧数据、不刷固件。
- 只写入 APK 里静态确认的只读查询命令 `00 22 …`（版本表）和 `00 24 <电池地址>`（电量查询）。
- 电池组件默认取版本表索引 2（来自 APK `SportmainFragment$18` 的 `List.get(2)`），可在 App 里手动改选。
- 速度字段在 C2/EC2 分支**静态未确认**，App 会把通知里变化的小端 u16 候选值列出来让你选，选定后实时显示。不会猜命令写入车辆。

## 构建状态（已完成）

本机已下载 JDK 17、Android SDK 34、Gradle 8.9 到 `tools/` 和 `sdk/`，并成功编译。

产物：`out/c2-monitor-debug.apk`
SHA256：`243d7a4868d4a1de14ede6734fb23b1a88ce9b3f35e13d0b8b796a542c50b864`

需要重新构建时：
```bash
cd qicycle-offline-research
cmd //c "tools\build_env.bat assembleDebug --no-daemon"
cp app/build/outputs/apk/debug/app-debug.apk out/c2-monitor-debug.apk
```

## 安装到测试手机

1. 手机开启“未知来源安装”（或开发者选项 + USB 调试后用 `adb install`）。
2. 把 `out/c2-monitor-debug.apk` 拷到手机安装。
3. 打开 App，授予 BLE / 位置权限。
4. 打开车辆电源 → 点「扫描并连接车辆」→ 12 秒后选你的车。
5. 连接成功后 App 会自动发 `00 22` 只读版本查询并开启通知。
6. 点「查询电量」自动用版本表里的电池组件地址发 `00 24 <addr>`。
7. 转后轮时 App 会提示选择速度字段，选变化最明显的那项即可实时显示速度。
8. 「导出日志」把全部原始通知复制到剪贴板，方便回传分析。

## 完成标准

- 扫描 → 连接 → 通知 → 电量百分比显示 → 速度字段锁定后实时显示。

## 注意

- 若扫描不到车辆：确认仪表蓝牙图标亮、车辆有 BLE 模块（海外版存在无 BLE 批次）。
- 若服务 UUID 不匹配：App 会提示，说明这台车固件 UUID 不同，需另做抓包，不要继续写命令。
- 若速度始终找不到：C2/EC2 可能只在骑行状态上报，保持转轮并观察日志中的候选值。
