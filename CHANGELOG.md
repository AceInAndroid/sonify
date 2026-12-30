# Changelog / 更新日志

所有显著的新功能、体验改进与缺陷修复均记录于此。  
官方仓库与完整发行页面：[GitHub Releases](https://github.com/AceInAndroid/sonify/releases)

---

## [v1.4.0] - 2026-12-30

### 新增与优化
- **全屏沉浸体验全面对齐**：修复播放页、歌词页、曲库页、搜索页及全部 13 个底部抽屉在 Android 10+ 上偶现的系统导航栏遮挡或弹出漏边问题，并在软键盘收起后自动恢复全屏沉浸态。
- **60fps 丝滑动画与微交互体系**：新增统一动效系统，覆盖底部抽屉弹簧进出场、曲库列表与 3 Tab 丝滑切换、MiniPlayer 随动吸附、收藏爱心爆发动效及全局搜索页面转场。
- **竖屏 ↔ 横屏双阶段旋转衔接**：支持 `ROTATION_ANIMATION_CROSSFADE` 无黑闪跨屏过渡，配合黑胶唱片与歌词面板的交错入场与优雅退场。
- **播放页左上角折叠回归曲库**：点击播放页左上角折叠按钮时，画面平滑缩放收敛至底部 MiniPlayer 并触发弹性脉冲反馈。
- **USB DAC 独占音量隔离与下载修复**：进一步隔离 USB 硬件音量会话并完善离线下载与歌单操作稳定性。

## [v1.3.0] - 2026-12-30

### 新增与优化
- **横屏「黑胶 × 歌词」沉浸桌面模式**：
  - 竖屏播放页与歌词页顶栏新增一键「横屏黑胶歌词」入口，切换横竖屏零 Activity 重建、零断音，离开播放页自动释放方向锁。
  - 左栏提供极简 `<` 退出按钮、`歌名 - 歌手`、左对齐逐句流光同步歌词（`DstIn` 柔化渐隐）、专辑主色超细可拖进度条、胶囊主播放键与收藏红心。
  - 右栏展示半露超大旋转黑胶唱片，支持从专辑封面实时提取高质感主色对盘面光泽着色（可在侧边抽屉一键切回经典纯黑胶），右上角集成「屏幕常亮开关」「氛围与样式抽屉」「切回竖屏」3 枚极简功能键。
- **「黑胶暗夜微尘」歌词氛围与极简退出交互**：
  - 新增默认 `VINYL_NOIR`（黑胶暗夜微尘）沉浸背景与确定性粒子场引擎：竖屏粒子沿边缘暗角流转并主动避让中央歌词正文区域，横屏粒子环绕黑胶左缘散逸，暂停即停帧零耗电。
  - 竖屏歌词页顶部左上角改为极简无边框 `<` 返回键；进入 5 秒全屏纯享态后收起其余控件，仅在左上角保留低透明度幽灵 `<` 图标，不抢戏且随时可一键退出。
- **全局物理音量键护耳接管**：
  - 将物理音量键拦截与 Sonify 应用内护耳音量悬浮 HUD 统一覆盖至曲库、USB DAC、设置页、各类 `ModalBottomSheet` / `AlertDialog` 与锁屏页（已在 `3917JR` 直连 `MOONRIVER 3` 实机验证横屏与竖屏全链路 0 崩溃）。

---

## [v1.2.0] - 2026-12-02

### 核心底层引擎大升级（Bit-Perfect USB Audio Class `libhifiaudio.so`）
- **全品牌小尾巴兼容性与防 DSD 白噪加固**：
  - 完整解析 UAC2 Audio Control 拓扑图（`InputTerminal` / `OutputTerminal` / `Mixer` / `Selector` / 多 `ClockSource` / `ClockSelector`），多跳 BFS 回溯精准定位播放链路 `FeatureUnit`（防止带麦小尾巴误控麦克风），双晶振 44.1k/48k DAC 支持自动切换 `ClockSelector` pin。
  - 严格过滤 `AS_GENERAL.bmFormats` / `wFormatTag`，精准识别并拦截 Native DSD `RAW_DATA (0x80000000)` 非 PCM Alt Setting（已在 TANCHJIM-SPACE II `alt=4` 实机验证），杜绝误选输出满幅白噪；新增 `wMaxPacketSize` 带宽校验。
  - 修正 UAC2 `wIndex` 默认探测序为规范标准 `(EntityID << 8) | acInterface`，接入首包零 STALL；修复 UAC1 `SET_CUR` 端点 `wIndex` 高字节编码与 `bSamFreqType == 0` 连续采样率区间解析。
- **异步 Feedback 重构、动态多 URB 抗息屏与零 UAF 停流**：
  - 升级为双异步 Feedback URB 交替监听，全面支持 UAC2 High-Speed `16.16 (×8000 Hz)`、UAC1 Full-Speed `10.14 (×1000 Hz)` 及 `2x/4x/8x` 非标固件移位自校准。
  - 动态多 URB 在飞管线（低延迟 `4U=16ms` / 均衡默认 `6U=24ms` / 高稳定 `8U=32ms`）+ `SonifyUsbIso` 实时音频线程 `nice=-19` 优先级 + 严格 `frameBytes_` 帧对齐截断 + 单微帧子包丢包统计 `isoPacketErrors`。
  - 统一由单一事件线程安全收割全部 data & feedback URB 取消回调，彻底根除停流竞态与潜在 UAF 崩溃。
- **无锁热路径、丝滑音量交互与 48k-Only 转接线兜底**：
  - JNI 锁分层解耦（`gDeviceLock` 与纳秒级 `gPcmSrcLock`），高频 PCM 写入与进度查询永不被慢速 USB 硬件音量控制传输阻塞；硬件音量新增单线程 `CONFLATED` 合并去抖、重复写入过滤与真实 `UAC_FU_MUTE_CONTROL` 硬件静音，并在切采样率后首个 URB 提交前零窗口重锁硬件音量防炸耳。
  - `PcmRingBufferSource` 升级 `alignas(64)` 防缓存行伪共享、同格式零中转 Bit-Perfect 快路径、消费者侧 8ms 平滑软件音量（响应延迟 ~180ms → ~24ms）、半余弦 S-Curve 防爆音淡变与 16/24-bit 轻量 TPDF 抖动。
  - 新增按需 **32-tap Kaiser-Sinc 多相重采样器**（仅在 48k-Only 转接线等硬件不支持源采样率或用户锁定固定采样率时介入，同采样率 100% 旁路保持 Bit-Perfect），并在 USB 仪表页与信号链路抽屉透明展示 `fbMode`、`numUrbs`、`isoPacketErrors` 与 `Sinc` 重采样状态。
  - 优化热拔出非阻塞后台释放（杜绝主线程 ANR）及带麦录音接口 claim 容错，并新增 C++17 宿主侧核心单元测试套件（`app/src/test/cpp/uac_native_test.cpp`）。

---

## [v1.1.0] - 2026-12-01

### 新增功能
- **WebDAV 配置云备份与跨设备同步**：内置标准 RFC 4918 WebDAV 客户端（兼容坚果云、Nextcloud、群晖 / 极空间 / 飞牛 NAS、Alist），支持全量可迁移应用设置、本地歌单与收藏、Subsonic 服务器配置一键备份与历史快照恢复；提供可选 **PBKDF2 (100,000 次) + AES-256-GCM** 端到端口令加密（仅加密模式包含 Subsonic 密码）与 **Wi-Fi 下每日静默自动备份**，WebDAV 凭据本地由 Android Keystore 硬件加密存储。
- **「音频输出与信号链路」音频源 2×2 音质详情卡片**：升级弹窗内的「音频源」展示为结构化 2×2 工程卡片，完整呈现 **编码与压缩方式**（PCM 无压缩 / 无损压缩 / 有损压缩）、**采样率**、**位深度**（有损格式明确标注 `不适用（有损）`）、**码率** 及右上角 **Hi-Res 无损 / 无损音质 / 有损音频** 等级徽章，并结合 ExoPlayer 实时流精准区分 M4A 内的 ALAC 与 AAC。

### 优化与修复
- **修复 Subsonic 远程封面不显示**：将 Coil `SubsonicCoverFetcher.Factory` 从 `Fetcher.Factory<String>` 修复为 `Fetcher.Factory<Uri>`，解决 Coil 2.7 `StringMapper` 提前转换导致音乐库、专辑网格、歌单、MiniPlayer 与黑胶转盘远程封面全部跳过加载的问题（已在极空间 `zmusicv2` 真机验证）。
- **增强 Subsonic 与 LRCLIB 歌词匹配**：优化多艺人斜杠拼接、英文 `"Unknown Artist"` 及带 `.flac`/`.mp3`/`(feat./Live)` 曲名的多级回退查询。
- **修复 NAS WebDAV `MKCOL` 返回 400 Bad Request**：上传前先 `PROPFIND Depth: 0` 探测目录存在性、改用 RFC 4918 纯无体 `MKCOL`、自动对路径段进行 URL 编码及中文全角符号归一化。

---

## [v1.0.0] - 2026-11-27

### 首个正式发行版（Official 1.0 Release）
- **多架构正式安装包**：同时提供 `arm64-v8a`（ARMv8）、`armeabi-v7a`（ARMv7）与 `universal`（全架构通用）三个正式签名 APK。
- **多语言国际化（中英双语）与零中断热切换**：完整支持跟随系统 / 简体中文 / English，1 帧即时切换不断流，兼容 Android 13+ 系统语言、独立 `:crash` 恢复页与 WiFi 局域网传歌 Web UI，并落地 `docs/i18n/I18N_STANDARD.md` 规范与 893 条字段字典。
- **核心音频与听音体验全闭环**：自研 C++17 + `libusb 1.0.27` Bit-Perfect UAC1/UAC2 独占驱动、四重耳朵安全保护、黑胶沉浸播放与流光同步歌词、Subsonic 无损直通与离线下载、本地/远程歌单、双端 WiFi 传歌、全屏跨源全局搜索、独立 `:crash` 崩溃自动重启，以及应用内 SHA-256 校验与强制更新保护。
- **开源许可协议**：采用 **Sonify Non-Commercial Source-Available License v1.0**（允许个人免费非商用与学习研究，严禁未经授权的商业用途；`third_party/libusb/` 保持原始 `LGPL-2.1`）。

---

## [v0.2.0] - 2026-11-27

### 新增功能
- **全屏跨源全局搜索与简繁互通**：聚合本地歌曲、专辑、艺人、自建歌单、Subsonic 远程曲库（`search3`）与 `.lrc` 歌词搜歌，支持简繁归一化检索、音质规格搜索（如 `FLAC 96k`）与最近 12 条搜索历史。
- **独立 `:crash` 进程崩溃拦截与自动重启**：崩溃瞬间安全关闭 USB DAC 流，自动脱敏路径与账号信息后拉起独立恢复页，提供 3 秒自动重启、连崩熔断保护与本地崩溃记录查看/上报。
- **应用内安全更新与全生命周期强制更新**：支持 12 小时节流检查、更新内容与日志查看、GitHub 项目/发布页直达跳转、HTTP/1.1 流式下载、安装前强制 SHA-256 校验、全阶段强制更新锁定及 Android 7–15 未知来源权限自动检测。
- **隐私优先匿名日活埋点与运营面板（`/admin`）**：仅使用随机 UUIDv4 标识（零 IMEI/路径/歌名/搜索词采集），设置页提供一键关闭开关，云端内置 UTC+8 日活趋势、USB DAC 硬件排行与在线版本策略控制面板。

### 优化与修复
- 正式版（Release）隐藏调试专用服务器地址配置与模拟崩溃入口。
- 修复歌单详情页返回后底部筛选切回「歌曲」的导航问题（DEF-12）。
- 修复 0 字节下载进度显示异常（DEF-13）及 Cloudflare 代理链路大文件流式下载中断（DEF-14）。
- 完善开源许可协议，明确个人非商用开源、禁止任何未经授权的商业用途。

---

## [v0.1.0] - 2026-11-26

### 首个公开版本
- **自研 Bit-Perfect USB 独占引擎（C++17 + libusb 1.0.27）**：支持 UAC1/UAC2 时钟协商、High-Speed `125 µs` 等时传输、16.16 异步 Feedback 闭环调速与 24-bit/32-bit 无损通路。
- **UAC 硬件音量与四重护耳保护**：Feature Unit 硬件衰减优先、全场景物理音量键接管、默认 60% 硬上限与 25% 安全起步音量。
- **Spotify Dark 黑胶播放与沉浸体验**：纯 Canvas 旋转黑胶、纯享黑胶态、沉浸状态栏/导航栏控制、5 键通知栏与黑胶锁屏界面。
- **多源音乐库与扩展能力**：高速无损头扫描、Subsonic/OpenSubsonic 多服务器无损直通与离线下载、本地与远程歌单管理、自适应双端 WiFi 局域网传歌、五级瀑布流同步歌词与流光多色氛围引擎。
