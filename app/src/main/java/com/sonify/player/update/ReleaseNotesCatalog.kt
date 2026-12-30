package com.sonify.player.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.util.Locale

/**
 * Sonify 官方仓库与版本日志链接常量。
 */
object ProjectLinks {
    const val GITHUB_REPO_URL = "https://github.com/AceInAndroid/sonify"
    const val GITHUB_RELEASES_URL = "https://github.com/AceInAndroid/sonify/releases"
    const val GITHUB_CHANGELOG_URL = "https://github.com/AceInAndroid/sonify/blob/main/CHANGELOG.md"
    const val GITHUB_LICENSE_URL = "https://github.com/AceInAndroid/sonify/blob/main/LICENSE"

    fun openExternalUrl(context: Context, rawUrl: String): Boolean {
        val url = rawUrl.trim()
        if (!url.startsWith("https://") && !url.startsWith("http://")) return false
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}

/**
 * 内置版本更新日志条目，保证离线或已是最新版时也可在应用内查看中英双语变更历史。
 */
data class ChangelogEntry(
    val versionName: String,
    val versionCode: Int,
    val releaseDate: String,
    val summary: String,
    val highlights: List<String>,
)

object ReleaseNotesCatalog {
    val entriesZh: List<ChangelogEntry> = listOf(
        ChangelogEntry(
            versionName = "1.4.0",
            versionCode = 140,
            releaseDate = "2026-12-30",
            summary = "全屏沉浸系统级对齐、60fps 全链路物理动效、横竖屏丝滑衔接与折叠回归曲库",
            highlights = listOf(
                "全局边到边全屏沉浸对齐：统一 SystemBarsController 与全部 13 个底部抽屉沉浸策略，修复播放页、歌词页、曲库页、搜索页及软键盘收起后的系统导航栏漏边",
                "60fps 全链路物理动效体系：新增 SonifyMotion 弹簧与曲线系统，升级底部抽屉进出场、曲库列表与 3 Tab 切换、歌单详情、在线曲库、收藏爱心微交互与全局搜索转场",
                "竖屏 ↔ 横屏双阶段旋转衔接：启用 ROTATION_ANIMATION_CROSSFADE 无黑闪跨屏过渡，配合黑胶唱片与歌词面板的交错入场与优雅退场",
                "播放页左上角平滑折叠回归曲库：点击左上角折叠按钮时画面收敛至底部 MiniPlayer 并触发弹性脉冲反馈；同步强化 USB 硬件音量会话隔离与下载/歌单稳定性",
            ),
        ),
        ChangelogEntry(
            versionName = "1.3.0",
            versionCode = 130,
            releaseDate = "2026-12-30",
            summary = "横屏「黑胶 × 歌词」沉浸桌面模式、暗夜微尘歌词氛围与全局护耳音量接管",
            highlights = listOf(
                "新增横屏「黑胶 × 歌词」双栏沉浸布局：左栏极简返回、左对齐流光歌词、强调色细进度条与胶囊播控；右栏半露超大封面着色旋转黑胶与缘边星尘光晕，右上三键支持屏幕常亮、氛围抽屉与一键切回竖屏（横竖屏零重建、零断音）",
                "新增默认「黑胶暗夜微尘（Vinyl Noir）」歌词背景与确定性边缘粒子引擎，主动避让中央歌词正文区域且暂停零耗电",
                "竖屏歌词页重构为极简左上角 < 退出返回键；进入 5 秒全屏纯享态后仅保留低透明幽灵 < 图标，不干扰阅读且随时可退",
                "全页面（曲库、USB、设置、弹窗抽屉与锁屏）物理音量键统一接入应用内四层护耳音量控制与悬浮 HUD，杜绝系统音量面板抢占与炸耳",
            ),
        ),
        ChangelogEntry(
            versionName = "1.2.0",
            versionCode = 120,
            releaseDate = "2026-12-02",
            summary = "底层 Bit-Perfect USB Audio (UAC1/UAC2) 原生 .so 引擎全面升级",
            highlights = listOf(
                "完整解析 UAC2 AC 拓扑、双晶振 Clock Selector 与严格 PCM Alt 过滤，自动拦截 Native DSD RAW_DATA 通道防白噪，接入首包标准 wIndex 零 STALL",
                "重构异步 Feedback 引擎（双 URB、16.16/10.14 与 2x/8x 移位自校准）、动态 6-URB (24ms) 抗息屏管线、nice=-19 实时线程与单事件线程零 UAF 安全停流",
                "JNI 锁分层解耦 + 硬件音量 CONFLATED 合并去抖与真实硬件静音 + 切采样率零窗口重锁硬件音量，快速拖动音量零卡顿零欠载",
                "新增消费者侧 8ms 平滑音量、半余弦防爆音淡变、TPDF 抖动及 48k-Only 转接线按需 Kaiser-Sinc 重采样兜底（同采样率 100% 旁路保持 Bit-Perfect）",
            ),
        ),
        ChangelogEntry(
            versionName = "1.1.0",
            versionCode = 110,
            releaseDate = "2026-12-01",
            summary = "WebDAV 云备份同步、音频源音质详情卡与 Subsonic 封面/歌词修复",
            highlights = listOf(
                "新增 WebDAV 云备份与跨设备同步（兼容坚果云 / Nextcloud / 群晖与极空间 NAS / Alist），支持可选 PBKDF2 + AES-256-GCM 端到端加密与 Wi-Fi 每日自动备份",
                "升级「音频输出与信号链路」音频源为 2×2 工程音质卡片，完整展示编码与压缩方式、采样率、位深度、码率及 Hi-Res/无损/有损等级徽章",
                "修复 Coil 2.7 下 Subsonic 远程封面无法加载的问题（已在极空间真机验证），并增强多艺人/带后缀曲名的 Subsonic 与 LRCLIB 歌词匹配",
                "修复部分 NAS WebDAV 服务端 MKCOL 返回 400 Bad Request 的兼容问题",
            ),
        ),
        ChangelogEntry(
            versionName = "1.0.0",
            versionCode = 100,
            releaseDate = "2026-11-27",
            summary = "首个正式发行版 · 多架构正式包、中英双语与全功能闭环",
            highlights = listOf(
                "正式发布 arm64-v8a、armeabi-v7a 与全架构通用（universal）签名安装包",
                "中英双语 1 帧零中断热切换（跟随系统 / 简体中文 / English），覆盖全部页面、弹窗、锁屏、:crash 恢复页与 WiFi 传歌 Web",
                "完整集成 Bit-Perfect USB 独占引擎、四重护耳保护、流光同步歌词、Subsonic 无损直通、WiFi 传歌、全屏全局搜索、崩溃自愈与应用内 SHA-256 安全更新",
                "采用 Sonify 非商用开源许可协议 v1.0（禁止商用），并配套多语言标准规范与字段字典",
            ),
        ),
        ChangelogEntry(
            versionName = "0.2.0",
            versionCode = 2,
            releaseDate = "2026-11-27",
            summary = "全局跨源搜索、独立进程崩溃恢复、强制更新、日活面板与双语支持",
            highlights = listOf(
                "全屏跨源全局搜索：覆盖本地歌曲/专辑/艺人/歌单、Subsonic 远程曲库与 .lrc 歌词搜歌，支持简繁互通归一化与音质规格检索",
                "独立 :crash 进程崩溃拦截与 3 秒自动重启，自动安全释放 USB DAC 流并脱敏路径与账号信息",
                "应用内安全更新与全生命周期强制更新保护：支持更新内容/历史日志、GitHub 发布页跳转与安装前强制 SHA-256 校验",
                "隐私优先匿名日活统计（仅随机 UUID，设置页可一键关闭）与云端 /admin 运营数据面板",
                "新增应用内中英双语即时无缝切换，并完善非商用开源许可协议（禁止商用）",
            ),
        ),
        ChangelogEntry(
            versionName = "0.1.0",
            versionCode = 1,
            releaseDate = "2026-11-26",
            summary = "首个公开版本 · Bit-Perfect USB 独占与黑胶沉浸体验",
            highlights = listOf(
                "自研 C++17 + libusb 1.0.27 用户态 UAC1/UAC2 独占驱动，支持异步 Feedback 闭环与 24-bit/32-bit 无损通路",
                "UAC 硬件音量优先调节、全场景物理音量键接管与四重防炸耳护耳上限保护",
                "Spotify Dark 旋转黑胶播放页、纯享黑胶态、沉浸音乐模式、5 键通知栏与黑胶锁屏",
                "支持 Subsonic/OpenSubsonic 多服务器无损直通、本地/远程歌单与离线下载、双端 WiFi 传歌与五级流光同步歌词",
            ),
        ),
    )

    val entriesEn: List<ChangelogEntry> = listOf(
        ChangelogEntry(
            versionName = "1.4.0",
            versionCode = 140,
            releaseDate = "2026-12-30",
            summary = "Global Edge-to-Edge Immersion, 60fps Fluid Motion System, Rotation Crossfade & Collapse-to-Library",
            highlights = listOf(
                "Global edge-to-edge immersion: unified SystemBarsController and all 13 modal bottom sheets to eliminate navigation bar leaks across screens, sheets, and IME dismiss",
                "60fps fluid motion system: added SonifyMotion spring curves across bottom sheets, song lists, 3-tab transitions, playlists, Subsonic library, heart burst, and global search",
                "Two-stage portrait ↔ landscape crossfade: ROTATION_ANIMATION_CROSSFADE transition with staggered vinyl & lyrics entrance and exit choreography",
                "Top-left collapse-to-library docking: smooth scale-down from NowPlaying back to the MiniPlayer with spring pulse, plus USB volume session isolation & download fixes",
            ),
        ),
        ChangelogEntry(
            versionName = "1.3.0",
            versionCode = 130,
            releaseDate = "2026-12-30",
            summary = "Landscape Vinyl × Lyrics Mode, Vinyl Noir Particles & Global Ear-Guard Volume Control",
            highlights = listOf(
                "New Landscape Vinyl × Lyrics split layout: left minimalist back header, progressive-sweep lyrics, cover-accent slim scrubber & capsule play pill; right oversized cover-tinted rotating vinyl with rim dust glow and 3 utility toggles (Keep Screen On, Style Drawer, Portrait Return) with zero-rebuild orientation switching",
                "New default Vinyl Noir lyric backdrop with peripheral ambient dust particles that avoid the central reading zone and pause with zero background CPU",
                "Minimalist borderless < exit button on portrait lyrics, plus an ultra-subtle ghost < in 5s auto-hidden Zen mode for distraction-free exit",
                "Global physical volume key interception & in-app 4-layer ear-guard HUD across all screens, bottom sheets, dialogs, and lockscreen",
            ),
        ),
        ChangelogEntry(
            versionName = "1.2.0",
            versionCode = 120,
            releaseDate = "2026-12-02",
            summary = "Major Bit-Perfect USB Audio (UAC1/UAC2) Native .so Engine Upgrade",
            highlights = listOf(
                "Full UAC2 AC topology & Clock Selector support with strict PCM Alt filtering (blocks Native DSD RAW_DATA blasts) and standard wIndex probing with zero initial STALL",
                "Rebuilt async feedback engine (dual URB, 16.16/10.14 & 2x/8x shift auto-calibration), adaptive 6-URB (24ms) screen-off resilient pipeline, nice=-19 audio thread & UAF-free teardown",
                "Split JNI locks, CONFLATED hardware volume coalescing, real UAC hardware mute, and zero-window hardware volume re-lock on sample-rate switches",
                "Added consumer-side 8ms smooth volume ramp, raised-cosine fade, TPDF dither, and on-demand Kaiser-Sinc fallback for 48k-only dongles (100% bypassed for native rates)",
            ),
        ),
        ChangelogEntry(
            versionName = "1.1.0",
            versionCode = 110,
            releaseDate = "2026-12-01",
            summary = "WebDAV Cloud Backup, Audio Source Quality Card & Subsonic Cover/Lyrics Fix",
            highlights = listOf(
                "Added RFC 4918 WebDAV configuration backup & cross-device sync (Jianguoyun, Nextcloud, NAS, Alist) with optional PBKDF2 + AES-256-GCM encryption and daily Wi-Fi auto-backup",
                "Upgraded Audio Output & Signal Path with a structured 2×2 Audio Source quality card showing Codec & Compression, Sample Rate, Bit Depth, Bitrate, and Quality Tier badge",
                "Fixed Subsonic remote album/track cover art loading in Coil 2.7 (Fetcher.Factory<Uri>) and improved multi-artist & filename-cleaned Subsonic/LRCLIB lyrics matching",
                "Fixed WebDAV MKCOL HTTP 400 compatibility on Synology/NAS servers",
            ),
        ),
        ChangelogEntry(
            versionName = "1.0.0",
            versionCode = 100,
            releaseDate = "2026-11-27",
            summary = "Official 1.0 Release · Multi-ABI APKs, Bilingual UI & Full HiFi Suite",
            highlights = listOf(
                "Official signed release APKs for arm64-v8a (ARMv8), armeabi-v7a (ARMv7), and universal architectures",
                "Zero-interruption English / Simplified Chinese 1-frame switching across all screens, dialogs, lockscreen, :crash recovery, and WiFi transfer Web UI",
                "Complete HiFi suite: Bit-Perfect UAC1/UAC2 USB driver, 4-layer ear guard, aurora synced lyrics, Subsonic lossless streaming & downloads, global search, crash auto-restart & SHA-256 updates",
                "Released under Sonify Non-Commercial License v1.0 with standardized i18n contributor docs & key catalog",
            ),
        ),
        ChangelogEntry(
            versionName = "0.2.0",
            versionCode = 2,
            releaseDate = "2026-11-27",
            summary = "Global Search, Isolated Crash Recovery, Force Update, Analytics & Bilingual UI",
            highlights = listOf(
                "Full-screen cross-source global search across local library, playlists, Subsonic remote servers, and cached .lrc lyrics with spec filtering",
                "Isolated :crash recovery process with safe USB DAC teardown, 3-second auto-restart, loop breaker, and sanitized crash reporting",
                "In-app updates with mandatory SHA-256 verification, full-lifecycle Force Update lock, in-app changelog, and GitHub links",
                "Privacy-first anonymous DAU telemetry (random UUID only, opt-out toggle in Settings) and authenticated /admin ops dashboard",
                "Added instant zero-interruption English / Simplified Chinese switching and Sonify Non-Commercial License v1.0",
            ),
        ),
        ChangelogEntry(
            versionName = "0.1.0",
            versionCode = 1,
            releaseDate = "2026-11-26",
            summary = "Initial Public Release · Bit-Perfect USB Exclusive & Vinyl Immersion",
            highlights = listOf(
                "Custom C++17 + libusb 1.0.27 userspace UAC1/UAC2 driver with async feedback pacing and 24-bit/32-bit lossless pipeline",
                "DAC hardware volume control, full physical volume key hijacking, and 4-layer ear protection ceilings",
                "Spotify-dark spinning vinyl Now Playing, Zen Vinyl mode, immersive system bars, 5-button notification, and Vinyl Lockscreen",
                "Subsonic/OpenSubsonic lossless streaming & offline downloads, local/remote playlists, dual-mode WiFi transfer, and synced aurora lyrics",
            ),
        ),
    )

    /** 默认列表（保留兼容旧调用与单测） */
    val entries: List<ChangelogEntry> get() = entriesZh

    fun entriesFor(locale: Locale = Locale.getDefault()): List<ChangelogEntry> =
        if (locale.language.equals("zh", ignoreCase = true)) entriesZh else entriesEn

    fun formatCurrentNotes(
        serverRelease: ReleaseInfo?,
        currentVersionName: String,
        locale: Locale = Locale.getDefault(),
    ): String {
        val isZh = locale.language.equals("zh", ignoreCase = true)
        val remote = serverRelease?.releaseNotes?.trim().orEmpty()
        // If UI is English and remote notes contain Chinese, prefer built-in English notes for current version
        val useRemote = remote.isNotEmpty() && (isZh || remote.none { it in '\u4e00'..'\u9fff' })
        if (useRemote) return remote
        val list = entriesFor(locale)
        val matched = list.firstOrNull { it.versionName == currentVersionName } ?: list.first()
        return matched.highlights.joinToString("\n") { "- $it" }
    }

    fun formatPublishedDate(rawIso: String): String {
        val trimmed = rawIso.trim()
        if (trimmed.length >= 10 && trimmed[4] == '-' && trimmed[7] == '-') {
            return trimmed.substring(0, 10)
        }
        return ""
    }
}
