# C2 Monitor — 海外版 QiCYCLE C2 / EC2 离线骑行记录 App

[English](README.en.md) | 中文

一个**纯离线、只读 BLE**的 Android 骑行记录应用，用于替代已停服的骑记 App 在本机完成：扫描连接车辆 → 读取速度/电量 → 本地记录骑行（BLE 速度 + GPS 轨迹）→ 历史/统计/导出。

## 界面预览

<table>
  <tr>
    <td align="center"><b>实时 · 等待连接</b><br><img src="docs/screenshots/01-live-idle.png" width="180"></td>
    <td align="center"><b>实时 · 骑行数据</b><br><img src="docs/screenshots/06-live-data.png" width="180"></td>
    <td align="center"><b>历史记录</b><br><img src="docs/screenshots/04-history.png" width="180"></td>
    <td align="center"><b>数据统计</b><br><img src="docs/screenshots/05-stats.png" width="180"></td>
  </tr>
</table>

<p align="center"><b>骑行总结 · 速度电量曲线与轨迹</b><br><img src="docs/screenshots/07-ride-summary.png" width="260"></p>

## 适用范围与边界

- **车型**：仅海外版 QiCYCLE C2 / EC2（含 EC2-G、EC2-CAN、EC2-UART 分支）。不支持 EF1 / R1 / T2。
- **只读**：只订阅通知读取 `0x86` 状态帧，不发送任何车辆控制写入命令，不刷固件。
- **离线**：Manifest 中**没有 `INTERNET` 权限**，不登录、不云端同步、无第三方运行库依赖。
- **数据归属**：仅处理你自己合法拥有的车辆和本机数据。
- **当前版本**：`v1.0-beta`（测试版，功能稳定后再发布稳定版）。详见 [docs/CHANGELOG.md](docs/CHANGELOG.md)。

## 功能

- 自动扫描并连接名为 `C2` 的车辆，每约 2 秒读取一次状态：电量（`payload[2]`）、速度（`payload[3]/4` km/h）、脉冲原始值。
- 实时页：速度、电量、本次里程、记录时长（秒级）、GPS 定位状态与坐标/精度、通知栏连接状态。
- 记录状态机：手动开始/暂停/继续/结束；支持自动开始、自动暂停/恢复、自动结束、远离车辆结束、进程被杀恢复。
- 速度来源严格为 BLE：GPS 仅用于轨迹绘制、远离检测与停稳辅助，不参与速度/里程积分。
- 历史与统计：本地 SQLite 持久化、骑行详情、速度/电量双折线图（带时间轴）、离线轨迹示意与回放、统计页。
- 设置页：自动记录总开关、车辆绑定、中英文切换；规则阈值只读展示。
- 导出：骑行总结页导出 CSV（采样数据）与 GPX 1.1（轨迹）为本地文件，经系统分享发送。
- 全量备份：设置页导出 ZIP（骑行、采样、车辆、语言、自动记录开关），通过系统文件选择器保存；恢复先校验 SHA-256，再按永久 UUID 合并，不覆盖现有记录，重复/冲突由用户选择跳过或另存副本。

自动记录规则（详见设置页）：
- 自动开始：BLE 速度 ≥8 km/h 持续 10 秒（仅 BLE，不用 GPS）
- 自动暂停/恢复：≤0.5 km/h 持续 15 秒暂停；>2 km/h 持续 5 秒恢复
- 自动结束：停稳 ≤1 km/h 持续 2 分钟 → 先通知，10 秒无操作后结束
- 远离车辆：≥80 米持续 45 秒，需 ≥5 个精度 ≤25 米的 GPS 点
- 断连 20 秒自动结束记录；进程被杀后最后样本距今超过 60 秒则按最后样本结束

## 目录结构

```
.
├── app/
│   ├── build.gradle.kts            # Android 应用构建配置（零第三方依赖）
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml # 权限、服务、Activity；无 INTERNET
│       │   ├── java/com/example/c2monitor/
│       │   │   ├── C2Protocol.java / C2FrameParser.java  # SLIP + CRC16 + 0x86 解析
│       │   │   ├── data/           # SQLite 契约、Helper、Repository
│       │   │   ├── domain/         # 记录/自动识别/图表/轨迹纯函数
│       │   │   ├── service/        # 前台服务：BLE + GPS + 1Hz 记录
│       │   │   ├── ui/             # Activity、图表、导出、设置
│       │   │   └── debug/          # 虚拟示例骑行
│       │   └── res/                # 布局、drawable、values
│       └── java_check/             # 纯 Java 回归检查（手动运行，见下）
├── docs/
│   ├── CHANGELOG.md                # 版本记录
│   ├── ble-protocol.md             # 静态分析得到的协议事实
│   ├── ui-design-system.md         # UI 设计规范（中文，真源）
│   ├── ui-design-system.en.md      # UI design system (English)
│   └── screenshots/                # 界面预览图，README 首页直接渲染
├── scripts/build.sh                # 首次构建自动下载 JDK17 + Android SDK
├── build.gradle.kts / settings.gradle.kts
└── README.md
```

## 构建

需要 JDK 17、Android SDK 34、Gradle 8.9。仓库内的 `scripts/build.sh` 可在首次构建时自动下载所需工具链（约数百 MB，需联网下载工具链；App 本身离线）。

```bash
./scripts/build.sh
# 产物：out/c2-monitor-debug.apk
```

已有本地工具链时：

```bash
cmd //c "tools\build_env.bat assembleDebug --no-daemon"   # Windows
cp app/build/outputs/apk/debug/app-debug.apk out/c2-monitor-debug.apk
```

## 安装与权限

1. 安装 `out/c2-monitor-debug.apk`（允许未知来源安装）。
2. 首次打开按提示授予：附近的设备（BLE 扫描/连接）、精确位置、通知。
3. 部分国产 ROM 需额外开启自启动、后台运行与不受电池限制，以保证后台记录稳定。
4. 打开车辆电源，App 会自动扫描连接名为 `C2` 的设备；连接成功后实时页显示速度与电量。

## 备份与恢复

在设置页选择“备份全部数据”，勾选内容后由系统文件选择器选择保存位置。备份为 ZIP，内含 SQLite 一致性快照、metadata/settings JSON 与每个内容文件的 SHA-256 清单。骑行与采样必选，车辆、语言、自动记录开关默认勾选。

选择“从备份恢复”后，App 先完整校验，再显示新增、重复与冲突数量。恢复只追加数据：同一 UUID 且内容相同视为重复，UUID 相同但内容不同视为冲突；两者都可选跳过或另存副本，副本会获得新 UUID。现有记录不会被覆盖。未完成骑行只作为历史导入，不会自动继续录制。备份含车辆 MAC 和 GPS 轨迹，请妥善保管。

## 回归检查

`app/src/java_check/` 下是纯 Java 断言式检查（无 JUnit 依赖），当前 55 组，编译后逐个运行，全部应输出 `ALL PASS`：

```bash
javac -encoding UTF-8 -cp app/build/intermediates/javac/debug/compileDebugJavaWithJavac/classes \
  -d /tmp/c2check app/src/java_check/*.java
for f in app/src/java_check/*Check.java; do
  java -cp "/tmp/c2check:app/build/intermediates/javac/debug/compileDebugJavaWithJavac/classes" \
    "$(basename "$f" .java)"
done
```

## 已知限制

- 仅支持广播名称为 `C2` 且使用文档所述 UUID 的车辆；固件不同的车辆需另行分析协议。
- 速度只来自 BLE 状态帧；BLE 断连后实时速度显示 0，断连 20 秒结束记录。
- GPS 轨迹为离线示意（无地图瓦片、无导航），精度受手机 GPS 与环境限制。
- 当前为 Beta，长时间记录、后台保活行为请在自己的设备上充分验证。

## 协议与安全

协议事实（服务/特征 UUID、SLIP、CRC16、状态帧格式）见 [docs/ble-protocol.md](docs/ble-protocol.md)。本仓库不包含任何车辆写入命令、OTA、固件或云端登录代码。请仅对你合法拥有的车辆使用本软件。
