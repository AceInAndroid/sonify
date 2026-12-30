# Sonify 全链路 UI 动效与微交互真机 QA 验证报告

- **日期**：2026-12-30
- **验证设备**：`3917JR`（Android 10 / API 29，`1080x2340`，WiFi ADB `192.168.31.233:5555`）
- **外接硬件**：**Moondrop MOONRIVER 3** USB DAC（UAC2 48kHz/32bit & 44.1kHz/32bit 独占直通活跃）
- **构建版本**：`app-universal-debug.apk`

---

## 1. 变更模块与核心实现清单

| 模块 | 文件 | 动效与微交互升级内容 |
|---|---|---|
| 统一动效原语库 | `app/src/main/java/com/sonify/player/ui/components/SonifyMotion.kt` | `SonifyMotion` 减速/加速曲线与弹簧规范、纯 Kotlin 阻尼公式 `elasticDragOffset` / `collapseBackdropScale` / `equalizerBarHeights`、`Modifier.pressScale`（`PointerEventPass.Initial` 不吞触摸事件）、`SonifySheetContainer`、`AnimatedFavoriteIcon` / `AnimatedFavoriteButton`（过冲弹跳 + 6 星点径向扩散光环）、`AnimatedPlayPauseIcon`、`PlayingEqualizerIndicator`（3 柱 60fps 律动，暂停自动冻结）。 |
| 抽屉与底部弹窗 | `OutputDeviceSheet.kt`、`PlaylistDialogs.kt`、`SpotifyOptionSheet.kt`、`SubsonicAccountsSheet.kt`、`WifiTransferSheet.kt`、`WebDavBackupSheet.kt`、`CrashLogsSheet.kt`、`LyricsStyleSheet.kt`、`LyricsView.kt`、`LandscapeVinylLyricsView.kt`、`NowPlayingScreen.kt` | 全部 13 处 `ModalBottomSheet` 内容接入 `SonifySheetContainer`（220ms 柔和上浮淡入 + `animateContentSize` 弹簧高度自适应）；选项/菜单行接入 `pressScale` 与 `animateColorAsState`；`TrackActionSheet` 收藏行接入 `AnimatedFavoriteIcon`；`LyricsLiveStylePanel` 与 `LandscapeStyleDrawer` 升级为弹簧滑入与减速滑出。 |
| 主框架、MiniPlayer 与听歌列表 | `MainActivity.kt`、`MiniPlayerBar.kt`、`LibraryScreen.kt`、`PlaylistDetailScreen.kt`、`SubsonicLibraryContent.kt` | 底部 3-Tab 图标缩放/微抬与点击按压；`AnimatedContent` Tab 切换；`PlaylistDetailScreen` / `GlobalSearchScreen` / `GroupDetailScreen` 叠加式右入/上浮过渡（保留曲库滚动位置）；`MiniPlayerBar` 进退场、动态氛围色渐变、切歌滑入与拖动阻尼跟随、进度条平滑；`TrackRowItem` / `PlaylistTrackRow` 接入 `PlayingEqualizerIndicator` 与 `Modifier.animateItem()`；歌单详情与 Subsonic 钻取左右平滑过渡。 |
| 收藏与音乐播放页面 | `NowPlayingScreen.kt`、`LandscapeVinylLyricsView.kt`、`MainActivity.kt` | 竖屏↔横屏接入 `ROTATION_ANIMATION_CROSSFADE` 与两段式 `pendingLandscapeTarget` 调度（150ms 隐入黑幕 + 旋转后 440ms/380ms 错峰分层入场与回旋绽放）；播放页左上角 `v` 收起与下拉同步驱动 `sonifyPlayerExitTransition`（26dp 顶圆角卡片缩放下沉、延后渐隐）+ 底层音乐库 `0.93f→1.0f` 景深回弹 + `MiniPlayer` 落位微弹；封面/黑胶左右滑动阻尼与方向切歌、红心绽放与 `AnimatedPlayPauseIcon`。 |
| 全局搜索页面 | `GlobalSearchScreen.kt` | 空态（历史 + 快捷发现）↔ 实时搜索结果平滑过渡；`AnimatedVisibility` 清除 `X` 缩放淡入；`SearchCategory` 胶囊选色渐变与点击自动收起软键盘恢复全屏；专辑/艺人钻取叠加右入右出过渡；`SearchSongRow` 当前播放 3 柱律动指示器、`QuickExploreCard` `pressScale` 与列表 `animateItem()`。 |

---

## 2. 自动化门禁结果

- **双语 i18n 与硬编码核查**（`python3 scripts/check_i18n.py --strict --sync-doc --scan-hardcoded`）：
  - **通过**：`en` / `zh` 975 个 Key 100% 同步，`docs/i18n/STRING_KEY_CATALOG.md` 已同步，`ui/` 目录 0 硬编码中文。
- **JVM 单元测试**（`./gradlew :app:testDebugUnitTest :app:assembleDebug`）：
  - 新增并扩展 `SonifyMotionTest.kt`（含阻尼公式对称性/单调有界、`collapseBackdropScale` / `collapseBackdropAlpha`、横竖屏编排参数 `landscapeEntranceMetrics` / `portraitReturnMetrics` 及 3 柱均衡器值域与暂停冻结）。
  - **通过**：`Suites=27, Total=113, Failures=0, Errors=0, Skipped=0`，`assembleDebug` 成功构建。

---

## 3. 真机端到端与视觉实测结果（`3917JR` Android 10 + `MOONRIVER 3`）

在 `192.168.31.233:5555` 上逐项完成实测，所有临时截图保存于工作区外 scratch 目录 `/Users/bingzhang/.gemini/antigravity/brain/17fa699c-c31d-4788-9a00-7ee53ed3493c/scratch/anim_qa/` 并人工逐张目视核查：

1. **曲库列表、均衡器与 BottomSheet 抽屉（`TC-ANIM-01` / `TC-ANIM-02`）**：
   - `02_library_playing.png`、`02b_equalizer_song_list.png`：点击播放后 MiniPlayer 柔和弹出并提取当前封面主题色，当前播放曲目 `可愛くてごめん` 标题左侧正确显示 3 柱金色律动均衡器与淡金选中底纹，无裁剪遮挡。
   - `03_track_action_sheet.png`、`04_sort_sheet.png`、`06_output_sheet.png`：`TrackActionSheet`、`TrackSortSheet`、`OutputDeviceSheet`（显示 `FLAC 48k/24b -> USB 独占 48k/32b` 及 `MOONRIVER 3`）全部柔和浮现，无截断、无系统导航栏泄漏。
2. **收藏与音乐播放页面 / 歌词 / 横屏抽屉（`TC-ANIM-03`）**：
   - `05_now_playing_portrait.png`、`07_fav_on.png`、`08_swipe_next_track.png`、`09_paused.png`：竖屏播放页收藏红心触发正常并完成状态恢复验证；封面左滑顺畅切至 `紅磨坊` 且顶部渐变随封面平滑切换；播放/暂停图标形态过渡清晰。
   - `10_lyrics_portrait.png`、`11_lyrics_style_panel.png`、`12_landscape_vinyl_lyrics.png`、`13_landscape_drawer.png`、`14_collapsed_library.png`：竖屏歌词黑胶微尘背景与底部实时样式面板、横屏半露染色黑胶与右侧氛围抽屉、下拉手势收起至 MiniPlayer 全流程流畅无黑屏闪烁。
   - **增量真机复测（`scratch/anim_qa/rotation/` `01`–`14`）**：验证分别从竖屏黑胶页与竖屏歌词页（`13_lyrics_to_landscape_verified.png`）切换至横屏后，经 `<` / 系统 Back（`04_portrait_returned.png`、`14_landscape_back_to_lyrics_verified.png`）返回竖屏，以及从竖屏播放页点击左上角 `v` 收起返回音乐库（`08_reopened_np.png` → `09_collapsed_settled.png` / `12_final_settled.png`），全程无畸变、无黑屏卡死、无布局错位且无系统导航栏漏出。
3. **全局搜索与 Tab / 专辑详情切换（`TC-ANIM-04`）**：
   - `15_search_empty.png`、`16_search_results.png`、`22b_search_cat_albums.png`、`23_search_album_drill.png`、`18_after_search_back.png`、`24_final_home.png`：搜索空态与结果过渡顺滑；点击分类胶囊 `专辑 1` 自动收起输入法并立刻恢复边到边无导航栏全屏；点击 `JAY` 平滑右滑进入专辑详情并保留底层搜索词；退出搜索返回曲库零系统导航栏残留。
   - `19_usb_tab.png`、`20_settings_tab.png`、`21_album_detail.png`：`USB 设备`（`MOONRIVER 3 · 44100 Hz / 32b / 4B`）、`设置` Tab 切换及本地 `JAY` 专辑钻取均保持全屏无遮挡。
4. **崩溃与 ANR 检查**：
   - 全程实测后执行 `adb -s 192.168.31.233:5555 logcat -d -s 'AndroidRuntime:E' 'FATAL:E'`，输出为空（**0 崩溃、0 ANR**）。
