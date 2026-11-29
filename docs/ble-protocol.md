# 海外版 C2 / EC2 BLE 协议（静态分析结论）

适用：海外版 C2 / EC2、EC2-G、EC2_CAN、EC2_UART。本文只写静态可证事实与必须抓包确认的未知项。

## 1. 静态确认的事实

### GATT 服务与特征（C2/EC2 专用工具类 `cc.iriding.utils.CycleC2Utils`）

| 角色 | UUID | 来源 |
|---|---|---|
| Service | `aa210001-2a75-43c8-9d6f-d757468c80e9` | `CycleC2Utils.startNotify()` / `BlueServer.<clinit>` |
| Notify | `aa210004-2a75-43c8-9d6f-d757468c80e9` | `CycleC2Utils.startNotify()` |
| Write | `aa210003-2a75-43c8-9d6f-d757468c80e9` | `BlueClient.writeByte()` / `writeByteFile()` |
| OTA 服务（**不使用**） | `0000fe59-0000-1000-8000-00805f9b34fb` / `8ec90003-…` | `BlueServer.<init>`，仅 DFU，本方案不触碰 |

车辆识别（来自 `BikeBiz.isQiCYCLEECBike`）：C2/C2-G/EC2 通过广播中的 Manufacturer Specific Data，字节序列含 `C2:7E:1B`；T2 含 `FFFF0C02`（本方案不处理 T2）。

### 报文封装（C2/EC2 走 `cc.iriding.v3.ec1` 这套）

- 写特征的 payload = 原始命令字节 + CRC16；CRC 后做 SLIP 转义；最后加结束字节 `0xC0`。
- CRC16：poly `0x1021`，init `0xFFFF`，非反射，无 xorout，即 CRC-CCITT-FALSE。`CRCUtil.crc16([B I)` 的 nibble 折叠实现与之一致，已用标准向量 `123456789 -> 0x29B1` 验证。
- SLIP：数据里的 `0xC0` 转义为 `DB DC`，`0xDB` 转义为 `DB DD`；帧尾追加 `0xC0`。
- 通知方向：`Slip.decode()` 反转义后，`CRCUtil.isCRCValid()` 校验最后 2 字节 CRC。

### App 自己会发的只读命令

来自 `BlueClient` 方法的 `fill-array-data` 常量：

| 命令 | payload | on-wire（含 CRC/SLIP） | 语义 |
|---|---|---|---|
| AssemblyVersionQuery | `00 22` | `00 22 19 2f c0` | 版本/组件地址查询，连接成功后 App 自动发 |
| ReceiveErrorLog | `00 8A 00 01` | `00 8a 00 01 68 7a c0` | 错误日志 |
| SynRunHistory | `00 83` | `00 83 bc e4 c0` | 同步记录 |
| SynRunHistory1 | `00 84` | `00 84 cc 03 c0` | 同步记录 |
| SynchroTime request | `00 82` | `00 82 ac c5 c0` | 对时 |
| startTransport | `00 2E 00 01` | `00 2e 00 01 09 26 c0` | 传输启动 |

这些是读取/查询类命令，不含助力、锁车、限速、固件写入。

## 2. 尚未静态确认、必须抓包的内容

### 速度

APK 中能读到解析代码的位置（如 `SportmainFragment.handleData` 用 `Utils.unsignedShortToInt` 小端序 / 10 解析速度）属于 **R1/老 RxBle 分支**；C2/EC2 的 `SportmainFragment$18.onCharacteristicChanged` 主要处理 `0122` 版本表、`0124` 电量、`83/84` 同步数据，**没有看到速度字段的确定解析路径**。因此：

- 不能静态确定速度在哪一条通知、哪个字节偏移。
- 需要先抓原始通知，再根据"推车/转轮时变化的 u16 小端值"做差分确认。

### 电量

- `0124` 分支确认是电量通知（调用 `parseBatteryInfo`），`parseBatteryInfo` 在 hex 字符串的偏移 24（字节 12）处读取"电池剩余容量百分比"，计算使用 hex 子串长度 2。
- 但 `0124` 通知由什么命令触发不完全确定：`SportmainFragment$18` 在收到 `0122` 版本表后，会取 `components[2]`（电池组件）的 address，构造 `00 24 <addr>` 查询电量（对应 `BlueClient.getBatteryInfo([B)` 拼 `00 24` + 地址）。地址来自车辆返回的 `0122` 表，不能写死。
- 因此电量需要两步：先写入 `00 22 … c0` 得到 `0122` 版本表 → 从表里找电池组件 address → 写入 `00 24 <addr>` → 收到 `0124` 电量通知。

### 候选探测命令

`00 24 00 01` → `00 24 00 01 ce e7 c0` 是按同类命令结构推断的候选，可能触发电量上报，也可能被忽略。它**不是静态确认**的电池地址，仅建议作为抓包阶段的唯一试探命令之一，并且不应连续重复写入。

## 3. 需要你在实车上确认的最小清单

1. nRF Connect 扫描结果与仪表蓝牙图标一致；记录车辆广播名、MAC、Manufacturer Specific Data 中是否含 `C2:7E:1B`。
2. 连接后列出完整 GATT 表，确认 `aa210001` 服务下存在 `aa210004`（notify）和 `aa210003`（write）。
3. 对 `aa210004` 开启 notification，写入 `00 22 19 2f c0`，保存所有通知原始 HEX。
4. 从 `0122` 表解析组件地址（格式：payload[4:] 起，每 42 个 hex 字符一条记录，前 4 字符为 address）；电池组件的 address 以设备实际返回为准（APK 取第 3 条记录）。
5. 写入 `00 24 <battery_address>`（CRC/SLIP 编码后），保存 `0124` 电量通知。
6. 转动轮子/推车（注意安全，最好撑起后轮），保存所有通知，用差分找出速度字段。
7. 若实车通知与 APK 的解析分支完全不同，把抓到的原始 HEX 交给 `c2-ble-tool.html` 的解码器，按"未识别命令"记录后再分析。

## 4. 禁止事项

- 不写 APK 中未确认的控制/设置命令（助力、速度限制、锁车、灯光等）。
- 不触碰 DFU 服务和 OTA 特征（固件刷写）。
- 不对他人车辆或未授权设备做扫描写入。

---

## 5. 实车验证结果（2026-11-29，海外版 C2，MAC 7C:BC:84:10:22:77）

成功在安卓测试机上跑通：**扫描 → 连接 → 状态读取**，速度、电量与仪表一致。

- 设备广播名就是 `C2`；服务 `aa210001-…` 匹配；通知特征 `aa210004-…` 持续推送状态帧。
- 车辆**每 2 秒主动推送** `0x86` 状态帧，不需要先写 `00 22` 触发；之前写的 `00 22`/`008a`/`0083` 等只读查询均无响应，说明这台固件不处理这些命令。
- 状态帧格式（SLIP 解码 + CRC16 校验后）：`00 86 59 [b3] [b4] 00`，共 6 字节 payload。
  - `payload[2] = 0x59` (89)：电量百分比，已与仪表核对一致。
  - `payload[3] = b3`：速度原始值，**速度 km/h = b3 / 4**（实车 45~64 对应 11~16 km/h，与仪表 10~17 一致）。
  - `payload[4] = b4`：随轮速跳变，未用于最终显示。
- APK `SportmainFragment.handleData` 中 `payload[1] == 0x86 (-127)` 的分支确认了 `0x86` 是实时状态帧；完整 17 字节帧里 `byte16` 是电量、`u16LE[6]/10` 是速度，但本机 C2 只发 6 字节精简帧，故以实车校准为准。

最终工具：`app/src/main/java/com/example/c2monitor/MainActivity.java`，产物 `out/c2-monitor-debug.apk`。
