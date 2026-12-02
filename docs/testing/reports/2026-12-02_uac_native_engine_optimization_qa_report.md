# Sonify 底层 UAC1/UAC2 原生 `.so` 引擎优化真机 QA 验收报告

- **验收日期**：2026-12-02
- **测试机型**：Yulong `3917JR`（Android 10 / API 29，`arm64-v8a`，无线 ADB `192.168.31.233:5555`）
- **实测外置 USB DAC**：**TANCHJIM-SPACE II**（`VID 0x3302` / `PID 0x4381`，UAC2 High-Speed，8 档采样率 `44.1k–384kHz`，双声道硬件音量 `-100..0 dB`，含 `alt=4` Native DSD `bmFormats=0x80000000`）
- **关联用例**：`TC-UAC-OPT-01` ~ `TC-UAC-OPT-04`（见 `docs/testing/TEST_CASES.md`）

---

## 1. 自动化与门禁测试结果

| 检查项 | 命令 | 结果 |
| :--- | :--- | :--- |
| C++17 原生核心宿主单测（5 组） | `clang++ -std=c++17 -O2 -Wall -Wextra -DUAC_HOST_TEST ... && ./uac_native_test` | **PASS（0 警告，5/5 通过）** |
| i18n 严格同步 & 硬编码扫描 | `python3 scripts/check_i18n.py --strict --sync-doc --scan-hardcoded` | **PASS（959 keys 同步，0 硬编码）** |
| Android JVM 单元测试 | `./gradlew :app:testDebugUnitTest` | **PASS（100% 通过）** |
| 双架构 NDK `.so` + Debug APK 编译 | `./gradlew :app:assembleDebug` | **PASS（`arm64-v8a` + `armeabi-v7a` 0 警告）** |

---

## 2. 真机 + USB DAC 实机验收明细

| 编号 | 验收项 | 实机观测证据（`logcat -s HiFiAudio HiFiVolume HiFiAudioSink` / 截图） | 结论 |
| :--- | :--- | :--- | :--- |
| `TC-UAC-OPT-01` | 标准 UAC2 `wIndex` 首次零 STALL + AC 拓扑 + DSD 非 PCM Alt 过滤 | 首次探测即命中 `wIndex=0x0101`（0 STALL）；精准识别 `alt=4 (bmFormats=0x80000000 rawData=1)` 为非 PCM 并拦截；拓扑解析 `primaryClock=1 hwVolFu=10` | **PASS** |
| `TC-UAC-OPT-02` | Bit-Perfect 6-URB 24ms 管线 + 实时线程优先级 + 双 Feedback URB | 协商 `44100Hz / 32bit (4B) / 2ch [Bit-Perfect]`；`6 URB × 32 包 (24.0ms 总在飞)`；`SonifyUsbIso` 优先级 `nice=-19`；`2 个异步 feedback URB` 稳定锁定 `44099.6 Hz (16.16)` | **PASS** |
| `TC-UAC-OPT-03` | 锁分层 + 硬件音量连按合并去抖 + 仪表盘排版 | 播放期间连续触发 6–10 次硬件音量加减键，全部由独立 `SonifyHwVol` 线程无重复下发；USB 仪表页显示 `176ms · 0/0/0`（0 URB 错、0 环形欠载、0 子包丢包），无 `...` 截断 | **PASS** |
| `TC-UAC-OPT-04` | 跨采样率切流 + Kaiser-Sinc 重采样兜底 + 安全停流零崩溃 | 切至 `96 kHz` 自动激活 `44100 → 96000 Hz (Kaiser-Sinc 32-tap)`，起流前零窗口重锁 `-60.00 dB` 硬件音量，切后台持续播放 1.5 分钟后停流回报 `urbErr=0, isoPktErr=0, fbMode=16.16`；`AndroidRuntime:E / FATAL:E / DEBUG:F` 全程 **0 崩溃、0 ANR** | **PASS** |

---

## 3. 验收中发现并当场修复的细节
1. **起播首帧预填充误计 `ringUnderruns`**：首轮实机显示 `0/192/0`（恰好为 `6 URB × 32 包` 首帧前预填充静音），已增加 `hasReceivedData_` 标志并在复测中验证归零为 `0/0/0`。
2. **稳态重复 `SET_CUR` 去重**：在 `UsbVolumeController` 增加 `lastSentHwDb / lastSentHwMute` 过滤，将每次按键从 2 次 `SET_CUR` 降至精确 1 次（保持冷插拔与切采样率强制重锁）。
3. **USB 仪表页双列 `MetricTile` 防截断**：将 `(16.16)` 与 `(6U)` 移入指标副标签，消除单行 `...` 省略号。
