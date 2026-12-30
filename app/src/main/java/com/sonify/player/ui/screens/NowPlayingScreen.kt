package com.sonify.player.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.sonify.player.R
import com.sonify.player.audio.ActiveOutputRoute
import com.sonify.player.data.AppSettings
import com.sonify.player.data.CoverStyle
import com.sonify.player.data.LyricsBackdropStyle
import com.sonify.player.data.TrackEntity
import com.sonify.player.data.VolumeMode
import com.sonify.player.lyrics.LrcParser
import com.sonify.player.lyrics.OnlineLyricCandidate
import com.sonify.player.playback.AudioFocusState
import com.sonify.player.subsonic.SubsonicUri
import com.sonify.player.ui.LyricsUiState
import com.sonify.player.ui.components.AnimatedFavoriteButton
import com.sonify.player.ui.components.AnimatedPlayPauseIcon
import com.sonify.player.ui.components.BindDialogVolumeControl
import com.sonify.player.ui.PlaybackUiState
import com.sonify.player.ui.components.ImmersiveLyricsBackdrop
import com.sonify.player.ui.components.LandscapeVinylLyricsView
import com.sonify.player.ui.components.LyricsOverlayView
import com.sonify.player.ui.components.LyricsStyleActions
import com.sonify.player.ui.components.SonifyMotion
import com.sonify.player.ui.components.SonifySheetContainer
import com.sonify.player.ui.components.VinylDisc
import com.sonify.player.ui.components.pressScale
import com.sonify.player.ui.components.toComposeFontFamily
import com.sonify.player.ui.theme.AmbientColorExtractor
import com.sonify.player.ui.theme.AmbientPalette
import com.sonify.player.ui.theme.LocalHiFiColors
import com.sonify.player.ui.theme.SystemBarsSpec
import com.sonify.player.ui.theme.formatDuration
import com.sonify.player.ui.theme.sonifyBottomSheetWindowInsets
import com.sonify.player.usb.EffectiveVolumeEngine
import com.sonify.player.usb.UsbConnectionState
import com.sonify.player.usb.VolumeHudState
import kotlinx.coroutines.delay

/**
 * 全屏播放页（Spotify Dark × 简约黑胶风格）：
 * - 封面主色顶部暗调渐变
 * - 居中极简旋转黑胶唱片（支持左右滑切歌、设置可切极简方形封面）
 * - 极简 HiFi 双徽章信号链路胶囊（实时展示真实协商采样率与位深）
 * - Spotify 左对齐曲目信息、细进度条、64dp 纯白圆形主播放键
 * - 左下 Connect 绿色输出设备入口 + 右下播放队列弹窗
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingScreen(
    playback: PlaybackUiState,
    settings: AppSettings,
    usbState: UsbConnectionState,
    volumeState: VolumeHudState,
    activeRoute: ActiveOutputRoute,
    audioFocusState: AudioFocusState = AudioFocusState.NONE,
    barsSpec: SystemBarsSpec = SystemBarsSpec(),
    onCollapse: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrev: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: (TrackEntity) -> Unit,
    onSelectQueueIndex: (Int) -> Unit,
    onOpenOutputSheet: () -> Unit,
    onUsbVolumeChange: (Int) -> Unit,
    onToggleMute: (Boolean) -> Unit,
    onToggleImmersiveMode: (Boolean) -> Unit = {},
    isCurrentTrackDownloaded: Boolean = false,
    onAddCurrentToPlaylist: (TrackEntity) -> Unit = {},
    onDownloadCurrentTrack: (TrackEntity) -> Unit = {},
    lyricsState: LyricsUiState = LyricsUiState(),
    onAdjustLyricsOffset: (TrackEntity, Long) -> Unit = { _, _ -> },
    onResetLyricsOffset: (TrackEntity) -> Unit = {},
    lyricsStyleActions: LyricsStyleActions = LyricsStyleActions(),
    onSearchOnlineLyrics: (String) -> Unit = {},
    onApplyOnlineLyric: (TrackEntity, OnlineLyricCandidate) -> Unit = { _, _ -> },
    onImportLocalLrc: (TrackEntity, Uri) -> Unit = { _, _ -> },
    onClearLyricsOverride: (TrackEntity) -> Unit = {},
    isLandscape: Boolean = false,
    pendingLandscapeTarget: Boolean? = null,
    onCollapseDragFraction: (Float) -> Unit = {},
    onToggleLandscape: (Boolean) -> Unit = {},
    onToggleKeepScreenOn: (Boolean) -> Unit = {},
) {
    val track = playback.currentTrack ?: return
    val colors = LocalHiFiColors.current
    val ctx = LocalContext.current
    var showLyrics by remember { mutableStateOf(false) }

    BackHandler(enabled = isLandscape) {
        onToggleLandscape(false)
    }
    BackHandler(enabled = !isLandscape && showLyrics) {
        showLyrics = false
    }

    val liveMiniLyric = remember(lyricsState.document, playback.positionMs) {
        val doc = lyricsState.document ?: return@remember null
        if (!doc.isSynced || doc.lines.isEmpty()) return@remember null
        val idx = LrcParser.findActiveIndex(doc.lines, playback.positionMs, doc.offsetMs)
        if (idx in doc.lines.indices) doc.lines[idx].text else doc.lines.firstOrNull()?.text
    }

    var ambientPalette by remember(track.coverPath) { mutableStateOf(AmbientColorExtractor.DefaultPalette) }
    var blurredCover by remember(track.coverPath) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(track.coverPath, settings.ambientBackground) {
        ambientPalette = AmbientColorExtractor.extractPalette(track.coverPath)
    }
    LaunchedEffect(track.coverPath, settings.lyricsBackdropStyle, showLyrics) {
        if (showLyrics && settings.lyricsBackdropStyle == LyricsBackdropStyle.COVER_BLUR) {
            blurredCover = AmbientColorExtractor.extractBlurredCover(track.coverPath)
        }
    }
    val rawAmbient = if (settings.ambientBackground) ambientPalette.primary else colors.canvas
    val topColor by animateColorAsState(
        targetValue = rawAmbient,
        animationSpec = tween(550),
        label = "ambient",
    )

    var showQueue by remember { mutableStateOf(false) }
    var isDraggingSlider by remember { mutableStateOf(false) }
    var dragPosMs by remember { mutableFloatStateOf(0f) }
    var zenVinylMode by remember { mutableStateOf(false) }
    var immersiveHintText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(settings.immersiveMusicMode) {
        if (!settings.immersiveMusicMode) zenVinylMode = false
    }

    LaunchedEffect(immersiveHintText) {
        if (immersiveHintText != null) {
            delay(1800)
            immersiveHintText = null
        }
    }

    val durationMs = playback.durationMs.coerceAtLeast(1L)
    val displayPosMs = if (isDraggingSlider) dragPosMs.toLong() else playback.positionMs
    val progressFrac = (displayPosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)

    val isUsbExclusive = activeRoute == ActiveOutputRoute.USB_EXCLUSIVE && usbState.isConnected
    val stats = usbState.stats

    var verticalDrag by remember { mutableFloatStateOf(0f) }
    var horizontalDrag by remember { mutableFloatStateOf(0f) }
    var trackSlideDir by remember { mutableIntStateOf(1) }

    val collapseTranslationY by animateFloatAsState(
        targetValue = SonifyMotion.elasticDragOffset(
            rawPx = verticalDrag.coerceAtLeast(0f),
            maxVisualPx = 220f,
            resistance = 0.65f,
        ),
        animationSpec = SonifyMotion.snappySpring(),
        label = "collapse_drag_y",
    )
    val collapseDragScale = (1f - (collapseTranslationY / 220f) * 0.04f).coerceIn(0.95f, 1f)
    val artworkDragX by animateFloatAsState(
        targetValue = SonifyMotion.elasticDragOffset(
            rawPx = horizontalDrag,
            maxVisualPx = 92f,
            resistance = 0.55f,
        ),
        animationSpec = SonifyMotion.snappySpring(),
        label = "artwork_drag_x",
    )

    val screenWidth = LocalConfiguration.current.screenWidthDp
    val targetArtworkSize = if (zenVinylMode) {
        (screenWidth * 0.78f).coerceIn(250f, 330f).dp
    } else {
        (screenWidth * 0.66f).coerceIn(210f, 280f).dp
    }
    val artworkSize by animateDpAsState(
        targetValue = targetArtworkSize,
        animationSpec = tween(320, easing = SonifyMotion.DecelEasing),
        label = "vinyl_size",
    )

    val topSafeMod = if (barsSpec.hideStatusBar) Modifier.displayCutoutPadding() else Modifier.statusBarsPadding()
    val bottomSafeMod = if (barsSpec.hideNavBar) Modifier.padding(bottom = 8.dp) else Modifier.navigationBarsPadding()

    val isExitingToLandscape = !isLandscape && pendingLandscapeTarget == true
    val isExitingToPortrait = isLandscape && pendingLandscapeTarget == false
    val portraitExitProgress by animateFloatAsState(
        targetValue = if (isExitingToLandscape) 1f else 0f,
        animationSpec = tween(SonifyMotion.OrientationTransitionLeadOutMs, easing = SonifyMotion.DecelEasing),
        label = "portrait_exit_to_ls",
    )

    var lastIsLandscape by remember { mutableStateOf(isLandscape) }
    val portraitEnterAnim = remember { Animatable(1f) }
    LaunchedEffect(isLandscape) {
        if (lastIsLandscape && !isLandscape) {
            portraitEnterAnim.snapTo(0f)
            delay(32)
            portraitEnterAnim.animateTo(
                targetValue = 1f,
                animationSpec = tween(SonifyMotion.PortraitReturnDurationMs, easing = SonifyMotion.DecelEasing),
            )
        }
        lastIsLandscape = isLandscape
    }
    val pm = SonifyMotion.portraitReturnMetrics(portraitEnterAnim.value)
    val controlsEnterOffsetPx = with(androidx.compose.ui.platform.LocalDensity.current) {
        pm.controlsOffsetFraction * 24.dp.toPx()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF050608))
    ) {
    if (isLandscape) {
        LandscapeVinylLyricsView(
            track = track,
            playback = playback,
            lyricsState = lyricsState,
            settings = settings,
            ambientPalette = ambientPalette,
            isExitingToPortrait = isExitingToPortrait,
            onExitLandscape = { onToggleLandscape(false) },
            onTogglePlayPause = onTogglePlayPause,
            onSkipPrev = onSkipPrev,
            onSkipNext = onSkipNext,
            onSeekTo = onSeekTo,
            onToggleFavorite = onToggleFavorite,
            onToggleKeepScreenOn = onToggleKeepScreenOn,
            styleActions = lyricsStyleActions,
            onSearchOnline = onSearchOnlineLyrics,
            onApplyCandidate = { cand -> onApplyOnlineLyric(track, cand) },
            onImportLocalLrc = { uri -> onImportLocalLrc(track, uri) },
            onClearOverride = { onClearLyricsOverride(track) },
            modifier = Modifier.fillMaxSize(),
        )
    } else {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationY = collapseTranslationY
                val exitScale = 1f - 0.08f * portraitExitProgress
                scaleX = collapseDragScale * exitScale
                scaleY = collapseDragScale * exitScale
                rotationZ = -6f * portraitExitProgress
                alpha = pm.contentAlpha * (1f - portraitExitProgress)
            }
            .background(
                Brush.verticalGradient(
                    0.0f to topColor,
                    0.55f to colors.canvas,
                    1.0f to colors.canvas,
                )
            )
            .clickable(
                enabled = zenVinylMode,
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
            ) { zenVinylMode = false }
            .pointerInput(showLyrics) {
                if (showLyrics) return@pointerInput
                detectVerticalDragGestures(
                    onDragStart = {
                        verticalDrag = 0f
                        onCollapseDragFraction(0f)
                    },
                    onVerticalDrag = { _, drag ->
                        verticalDrag = (verticalDrag + drag).coerceAtLeast(0f)
                        onCollapseDragFraction((verticalDrag / 320f).coerceIn(0f, 1f))
                    },
                    onDragEnd = {
                        if (verticalDrag > 140f) {
                            if (zenVinylMode) {
                                zenVinylMode = false
                                onCollapseDragFraction(0f)
                            } else {
                                onCollapseDragFraction(0f)
                                onCollapse()
                            }
                        } else {
                            onCollapseDragFraction(0f)
                        }
                        verticalDrag = 0f
                    },
                    onDragCancel = {
                        verticalDrag = 0f
                        onCollapseDragFraction(0f)
                    },
                )
            }
    ) {
        // 边到边沉浸式歌词动态背景层（切入歌词页时柔和浮现覆盖整屏，与歌词零接缝融合）
        AnimatedVisibility(
            visible = showLyrics,
            enter = fadeIn(tween(340, easing = SonifyMotion.DecelEasing)),
            exit = fadeOut(tween(260, easing = SonifyMotion.DecelEasing)),
            modifier = Modifier.fillMaxSize(),
        ) {
            ImmersiveLyricsBackdrop(
                style = settings.lyricsBackdropStyle,
                palette = ambientPalette,
                blurredCover = blurredCover,
                isPlaying = playback.isPlaying,
                particlesEnabled = settings.lyricsAmbientParticles,
                modifier = Modifier.fillMaxSize(),
            )
        }

        AnimatedContent(
            targetState = showLyrics,
            transitionSpec = {
                val easing = SonifyMotion.DecelEasing
                if (targetState) {
                    (fadeIn(tween(280, easing = easing)) +
                        scaleIn(initialScale = 0.96f, animationSpec = tween(300, easing = easing))) togetherWith
                        (fadeOut(tween(200)) + scaleOut(targetScale = 1.03f, animationSpec = tween(220)))
                } else {
                    (fadeIn(tween(260, easing = easing)) +
                        scaleIn(initialScale = 1.03f, animationSpec = tween(280, easing = easing))) togetherWith
                        (fadeOut(tween(190)) + scaleOut(targetScale = 0.96f, animationSpec = tween(200)))
                }
            },
            label = "vinyl_lyrics_transition",
        ) { inLyrics ->
            if (inLyrics) {
                LyricsOverlayView(
                    track = track,
                    playback = playback,
                    lyricsState = lyricsState,
                    settings = settings,
                    ambientPalette = ambientPalette,
                    onBackToVinyl = { showLyrics = false },
                    onSeekTo = onSeekTo,
                    onTogglePlayPause = onTogglePlayPause,
                    onSkipPrev = onSkipPrev,
                    onSkipNext = onSkipNext,
                    onAdjustOffset = { delta -> onAdjustLyricsOffset(track, delta) },
                    onResetOffset = { onResetLyricsOffset(track) },
                    styleActions = lyricsStyleActions,
                    onSearchOnline = onSearchOnlineLyrics,
                    onApplyCandidate = { cand -> onApplyOnlineLyric(track, cand) },
                    onImportLocalLrc = { uri -> onImportLocalLrc(track, uri) },
                    onClearOverride = { onClearLyricsOverride(track) },
                    onEnterLandscape = { onToggleLandscape(true) },
                    modifier = Modifier
                        .fillMaxSize()
                        .then(topSafeMod)
                        .then(bottomSafeMod),
                )
            } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(topSafeMod)
                .then(bottomSafeMod)
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 顶部栏（纯享黑胶态淡出，居中标题不受右侧双图标偏移影响）
            AnimatedVisibility(
                visible = !zenVinylMode,
                enter = fadeIn(tween(240)),
                exit = fadeOut(tween(200)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                ) {
                    IconButton(
                        onClick = {
                            onCollapseDragFraction(0f)
                            onCollapse()
                        },
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .pressScale(0.84f),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = stringResource(R.string.player_collapse),
                            tint = colors.textPrimary,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 88.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = stringResource(R.string.player_playing_from),
                            fontSize = 10.sp,
                            color = colors.textSecondary,
                            letterSpacing = 0.8.sp,
                        )
                        Text(
                            text = playback.contextLabel,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(
                        modifier = Modifier.align(Alignment.CenterEnd),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // 横屏黑胶歌词模式切换按钮
                        IconButton(
                            onClick = { onToggleLandscape(true) },
                            modifier = Modifier
                                .size(40.dp)
                                .pressScale(0.90f),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ScreenRotation,
                                contentDescription = stringResource(R.string.player_enter_landscape),
                                tint = colors.textSecondary,
                                modifier = Modifier.size(21.dp),
                            )
                        }
                        // 一键沉浸音乐模式切换按钮
                        IconButton(
                            onClick = {
                                val next = !settings.immersiveMusicMode
                                onToggleImmersiveMode(next)
                                immersiveHintText = ctx.getString(
                                    if (next) R.string.player_immersive_on_hint else R.string.player_immersive_off_hint
                                )
                            },
                            modifier = Modifier.pressScale(0.90f),
                        ) {
                            Icon(
                                imageVector = if (settings.immersiveMusicMode) Icons.Rounded.FullscreenExit
                                else Icons.Rounded.Fullscreen,
                                contentDescription = stringResource(R.string.player_immersive_toggle),
                                tint = if (settings.immersiveMusicMode) colors.accent else colors.textSecondary,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.weight(if (zenVinylMode) 1.0f else 0.5f))

            // 中央黑胶唱片 / 极简方形封面（左右滑动切歌；沉浸模式下轻点切换纯享黑胶摆台态）
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        translationX = artworkDragX
                        scaleX = pm.artworkScale
                        scaleY = pm.artworkScale
                        rotationZ = artworkDragX * 0.03f + pm.artworkRotationDeg
                    }
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() },
                    ) {
                        if (settings.immersiveMusicMode) {
                            zenVinylMode = !zenVinylMode
                            if (zenVinylMode) {
                                immersiveHintText = ctx.getString(R.string.player_zen_vinyl_hint)
                            }
                        }
                    }
                    .pointerInput(track.path) {
                        detectHorizontalDragGestures(
                            onDragStart = { horizontalDrag = 0f },
                            onHorizontalDrag = { _, drag -> horizontalDrag += drag },
                            onDragEnd = {
                                if (horizontalDrag < -110f) {
                                    trackSlideDir = 1
                                    onSkipNext()
                                } else if (horizontalDrag > 110f) {
                                    trackSlideDir = -1
                                    onSkipPrev()
                                }
                                horizontalDrag = 0f
                            },
                            onDragCancel = { horizontalDrag = 0f },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                AnimatedContent(
                    targetState = track.path,
                    transitionSpec = {
                        val d = trackSlideDir
                        val easing = SonifyMotion.DecelEasing
                        (slideInHorizontally(tween(260, easing = easing)) { w -> d * w / 6 } +
                            fadeIn(tween(240, easing = easing)) +
                            scaleIn(initialScale = 0.94f, animationSpec = tween(260, easing = easing))) togetherWith
                            (slideOutHorizontally(tween(190, easing = easing)) { w -> -d * w / 6 } +
                                fadeOut(tween(170)))
                    },
                    label = "artwork_track_switch",
                ) {
                    if (settings.coverStyle == CoverStyle.VINYL) {
                        VinylDisc(
                            coverPath = track.coverPath,
                            isPlaying = playback.isPlaying,
                            size = artworkSize,
                            isMini = false,
                        )
                    } else {
                        CoverSquare(
                            coverPath = track.coverPath,
                            modifier = Modifier.size(artworkSize),
                            cornerDp = 12,
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            // ★ HiFi 核心：实时信号链路双徽章胶囊（显示真实协商值，点击弹诊断 Sheet）
            Row(
                modifier = Modifier
                    .pressScale(0.95f)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .border(
                        1.dp,
                        if (isUsbExclusive) colors.exclusiveGreen.copy(alpha = 0.35f) else colors.hairline,
                        RoundedCornerShape(999.dp),
                    )
                    .clickable { onOpenOutputSheet() }
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = track.formatBadgeShort(),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                    color = colors.accent,
                )
                Text("→", fontSize = 11.sp, color = colors.textMuted)
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (isUsbExclusive) colors.exclusiveGreen else colors.textMuted)
                )
                val outLabel = if (isUsbExclusive && stats.rate > 0) {
                    val sr = if (stats.rate % 1000 == 0) "${stats.rate / 1000}k"
                    else "%.1fk".format(stats.rate / 1000.0)
                    stringResource(R.string.player_usb_exclusive_spec, sr, stats.bits)
                } else if (isUsbExclusive) {
                    stringResource(R.string.player_usb_exclusive_dev, usbState.deviceDisplayName)
                } else {
                    stringResource(R.string.player_system_output)
                }
                Text(
                    text = outLabel,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                    color = if (isUsbExclusive) colors.exclusiveGreen else colors.textSecondary,
                )
            }

            // 系统音频焦点交互状态提示（临时避让 / 通话等待 / 被其他应用抢占）
            audioFocusState.bannerTextRes?.let { resId ->
                val focusTip = stringResource(resId)
                Spacer(Modifier.height(8.dp))
                Text(
                    text = focusTip,
                    fontSize = 11.sp,
                    color = if (audioFocusState == AudioFocusState.LOST_PERMANENT) colors.accent else colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .clickable {
                            if (!playback.isPlaying) onTogglePlayPause()
                        }
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }

            // 单行实时歌词预览（开启且有同步歌词时显示，轻点直接切入全屏歌词页）
            if (settings.lyricsShowMiniPreview && !zenVinylMode && !liveMiniLyric.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                AnimatedContent(
                    targetState = liveMiniLyric,
                    transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(180)) },
                    label = "mini_lyric_line",
                ) { lineText ->
                    Text(
                        text = lineText,
                        fontSize = 13.sp,
                        fontFamily = settings.lyricsFontFamily.toComposeFontFamily(),
                        fontWeight = FontWeight.Medium,
                        color = Color.White.copy(alpha = 0.82f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { showLyrics = true }
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                }
            }

            Spacer(Modifier.weight(if (zenVinylMode) 0.4f else 0.6f))

            if (zenVinylMode) {
                // 纯享黑胶（Zen Vinyl）极简居中曲目展示
                Text(
                    text = track.title,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${track.artist} · ${track.album}",
                    fontSize = 14.sp,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.weight(1.0f))
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer { translationY = controlsEnterOffsetPx }
                ) {
                // Spotify 标志性左对齐曲目信息 + 右侧收藏
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AnimatedContent(
                        targetState = track.path,
                        transitionSpec = {
                            val d = trackSlideDir
                            val easing = SonifyMotion.DecelEasing
                            (slideInHorizontally(tween(240, easing = easing)) { w -> d * w / 8 } +
                                fadeIn(tween(220, easing = easing))) togetherWith
                                (slideOutHorizontally(tween(160)) { w -> -d * w / 8 } + fadeOut(tween(140)))
                        },
                        label = "now_playing_meta",
                        modifier = Modifier.weight(1f),
                    ) {
                        Column {
                            Text(
                                text = track.title,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = "${track.artist} · ${track.album}",
                                fontSize = 14.sp,
                                color = colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    AnimatedFavoriteButton(
                        isFavorite = track.isFavorite,
                        activeTint = colors.exclusiveGreen,
                        inactiveTint = colors.textSecondary,
                        iconSize = 26.dp,
                        contentDescription = stringResource(R.string.player_favorite),
                        onClick = { onToggleFavorite(track) },
                    )
                }

                Spacer(Modifier.height(10.dp))

                // Spotify 极细进度条
                Slider(
                    value = displayPosMs.toFloat().coerceIn(0f, durationMs.toFloat()),
                    onValueChange = {
                        isDraggingSlider = true
                        dragPosMs = it
                    },
                    onValueChangeFinished = {
                        isDraggingSlider = false
                        onSeekTo(dragPosMs.toLong())
                    },
                    valueRange = 0f..durationMs.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = colors.textPrimary,
                        activeTrackColor = colors.textPrimary,
                        inactiveTrackColor = Color.White.copy(alpha = 0.22f),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = formatDuration(displayPosMs),
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = colors.textSecondary,
                    )
                    Text(
                        text = formatDuration(durationMs),
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = colors.textSecondary,
                    )
                }

                Spacer(Modifier.height(10.dp))

                // Spotify 经典 5 键播控栏（64dp 纯白主播放圆键）
                val shuffleTint by animateColorAsState(
                    targetValue = if (playback.shuffleEnabled) colors.exclusiveGreen else colors.textSecondary,
                    animationSpec = tween(200, easing = SonifyMotion.DecelEasing),
                    label = "shuffle_tint",
                )
                val repeatTint by animateColorAsState(
                    targetValue = if (playback.repeatMode != Player.REPEAT_MODE_OFF) colors.exclusiveGreen else colors.textSecondary,
                    animationSpec = tween(200, easing = SonifyMotion.DecelEasing),
                    label = "repeat_tint",
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onToggleShuffle,
                        modifier = Modifier.pressScale(0.88f),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shuffle,
                            contentDescription = stringResource(R.string.player_shuffle_mode),
                            tint = shuffleTint,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    IconButton(
                        onClick = {
                            trackSlideDir = -1
                            onSkipPrev()
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .pressScale(0.88f),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = stringResource(R.string.player_prev),
                            tint = colors.textPrimary,
                            modifier = Modifier.size(36.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(66.dp)
                            .pressScale(0.91f)
                            .clip(CircleShape)
                            .background(Color.White)
                            .clickable { onTogglePlayPause() },
                        contentAlignment = Alignment.Center,
                    ) {
                        AnimatedPlayPauseIcon(
                            isPlaying = playback.isPlaying,
                            tint = Color.Black,
                            size = 38.dp,
                            contentDescription = stringResource(if (playback.isPlaying) R.string.common_pause else R.string.common_play),
                        )
                    }
                    IconButton(
                        onClick = {
                            trackSlideDir = 1
                            onSkipNext()
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .pressScale(0.88f),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = stringResource(R.string.player_next),
                            tint = colors.textPrimary,
                            modifier = Modifier.size(36.dp),
                        )
                    }
                    IconButton(
                        onClick = onCycleRepeat,
                        modifier = Modifier.pressScale(0.88f),
                    ) {
                        val icon = if (playback.repeatMode == Player.REPEAT_MODE_ONE) {
                            Icons.Rounded.RepeatOne
                        } else {
                            Icons.Rounded.Repeat
                        }
                        Icon(
                            imageVector = icon,
                            contentDescription = stringResource(R.string.player_repeat_mode),
                            tint = repeatTint,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }

                // USB 独占模式下常驻精致护耳音量条（支持滑块 + 静音 + 实时 dB 与上限标示）
                if (usbState.isConnected && settings.usbExclusiveEnabled) {
                    Spacer(Modifier.height(6.dp))
                    if (settings.volumeMode == VolumeMode.FIXED_DIRECT) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.danger.copy(alpha = 0.14f))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = colors.danger,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = stringResource(R.string.player_fixed_direct_banner),
                                fontSize = 11.sp,
                                color = colors.danger,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else {
                        val isMuted = volumeState.volumePercent <= 0
                        val maxLimit = if (volumeState.protectionEnabled) volumeState.maxLimitPercent else 100
                        val volAccent = if (volumeState.engine == EffectiveVolumeEngine.HARDWARE_UAC) {
                            colors.exclusiveGreen
                        } else colors.accent
                        val engineLabel = stringResource(volumeState.engine.shortLabelRes)

                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                IconButton(
                                    onClick = { onToggleMute(!isMuted) },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(
                                        imageVector = if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff
                                        else Icons.AutoMirrored.Rounded.VolumeUp,
                                        contentDescription = stringResource(R.string.player_mute_toggle),
                                        tint = if (isMuted) colors.textMuted else volAccent,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                                Slider(
                                    value = volumeState.volumePercent.toFloat().coerceIn(0f, maxLimit.toFloat()),
                                    onValueChange = { onUsbVolumeChange(it.toInt()) },
                                    valueRange = 0f..100f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = volAccent,
                                        activeTrackColor = volAccent,
                                        inactiveTrackColor = colors.surface3,
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = 6.dp),
                                )
                                Text(
                                    text = if (isMuted) stringResource(R.string.player_muted)
                                    else "${volumeState.volumePercent}%",
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                    color = volAccent,
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = if (isMuted) stringResource(R.string.player_engine_muted, engineLabel)
                                    else "$engineLabel · %.1f dB".format(volumeState.effectiveDb),
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = colors.textMuted,
                                )
                                Text(
                                    text = if (volumeState.protectionEnabled) stringResource(R.string.player_ear_guard_on, maxLimit)
                                    else stringResource(R.string.player_ear_guard_off),
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = if (volumeState.protectionEnabled) colors.textSecondary else colors.danger,
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))

                // 底部辅助栏：左下 Spotify Connect 设备标 + 右下队列
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier
                            .pressScale(0.94f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onOpenOutputSheet() }
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = if (isUsbExclusive) Icons.Rounded.Usb else Icons.Rounded.Headphones,
                            contentDescription = stringResource(R.string.player_output_device),
                            tint = if (isUsbExclusive) colors.exclusiveGreen else colors.textSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = if (isUsbExclusive) usbState.deviceDisplayName else stringResource(R.string.player_system_output),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (isUsbExclusive) colors.exclusiveGreen else colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val hasLyrics = lyricsState.document != null && !lyricsState.document.isEmpty
                        IconButton(
                            onClick = { showLyrics = true },
                            modifier = Modifier.pressScale(0.88f),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lyrics,
                                contentDescription = stringResource(R.string.player_lyrics),
                                tint = if (hasLyrics) colors.accent else colors.textSecondary,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        if (SubsonicUri.isTrackUri(track.path)) {
                            IconButton(
                                onClick = { if (!isCurrentTrackDownloaded) onDownloadCurrentTrack(track) },
                                modifier = Modifier.pressScale(0.88f),
                            ) {
                                Icon(
                                    imageVector = if (isCurrentTrackDownloaded) Icons.Rounded.DownloadDone else Icons.Rounded.Download,
                                    contentDescription = stringResource(
                                        if (isCurrentTrackDownloaded) R.string.common_downloaded_full else R.string.player_download_track
                                    ),
                                    tint = if (isCurrentTrackDownloaded) colors.exclusiveGreen else colors.textSecondary,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                        IconButton(
                            onClick = { onAddCurrentToPlaylist(track) },
                            modifier = Modifier.pressScale(0.88f),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                contentDescription = stringResource(R.string.player_add_to_playlist),
                                tint = colors.textSecondary,
                                modifier = Modifier.size(23.dp),
                            )
                        }
                        IconButton(
                            onClick = { showQueue = true },
                            modifier = Modifier.pressScale(0.88f),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                contentDescription = stringResource(R.string.player_queue),
                                tint = colors.textSecondary,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                }
                }
            }
        }
            }
        }

        // 纯享黑胶态底缘 2dp 极细进度线
        if (zenVinylMode && !showLyrics) {
            LinearProgressIndicator(
                progress = { progressFrac },
                color = colors.accent,
                trackColor = Color.White.copy(alpha = 0.12f),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(2.dp),
            )
        }

        // 沉浸模式切换 1.8 秒极简顶部提示胶囊
        AnimatedVisibility(
            visible = immersiveHintText != null,
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(300)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .then(topSafeMod)
                .padding(top = 56.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xDE1E1E22))
                    .border(1.dp, colors.hairline, RoundedCornerShape(999.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(
                    text = immersiveHintText.orEmpty(),
                    fontSize = 12.sp,
                    color = colors.textPrimary,
                )
            }
        }
    }
    }
    }

    if (showQueue) {
        ModalBottomSheet(
            onDismissRequest = { showQueue = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.surface1,
            contentColor = colors.textPrimary,
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
            contentWindowInsets = { sonifyBottomSheetWindowInsets() },
        ) {
            BindDialogVolumeControl()
            SonifySheetContainer {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(420.dp)
            ) {
                Text(
                    text = stringResource(R.string.player_queue_header, playback.queue.size),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(playback.queue, key = { idx, t -> "${idx}_${t.path}" }) { idx, item ->
                        Box(modifier = Modifier.animateItem()) {
                            TrackRowItem(
                                track = item,
                                isCurrent = idx == playback.currentIndex,
                                isPlaying = playback.isPlaying && idx == playback.currentIndex,
                                onClick = {
                                    onSelectQueueIndex(idx)
                                    showQueue = false
                                },
                            )
                        }
                    }
                }
            }
            }
        }
    }
}
