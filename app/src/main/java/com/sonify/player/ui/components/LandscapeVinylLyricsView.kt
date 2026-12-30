package com.sonify.player.ui.components

import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sonify.player.R
import com.sonify.player.data.AppSettings
import com.sonify.player.data.LyricsHighlightStyle
import com.sonify.player.data.TrackEntity
import com.sonify.player.lyrics.LrcParser
import com.sonify.player.lyrics.LyricsProgressMath
import com.sonify.player.lyrics.OnlineLyricCandidate
import com.sonify.player.ui.LyricsUiState
import com.sonify.player.ui.PlaybackUiState
import com.sonify.player.ui.theme.AmbientPalette
import com.sonify.player.ui.theme.LocalHiFiColors
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * 横屏「黑胶 × 歌词」沉浸式双栏播放页：
 * - 左侧（~52%）：极简 `<` 退出按钮 + `歌名 - 歌手`、左对齐聚焦同步歌词（上下羽化渐隐）、
 *   专辑主色超细进度条 + 胶囊主播放键 + 收藏红心；
 * - 右侧（~48%）：半露超大旋转黑胶（支持封面主色调金属光泽着色）+ 外缘星尘粒子光晕 +
 *   右上角 3 枚极简功能键（屏幕常亮 / 氛围样式抽屉 / 切回竖屏）。
 */
@Composable
fun LandscapeVinylLyricsView(
    track: TrackEntity,
    playback: PlaybackUiState,
    lyricsState: LyricsUiState,
    settings: AppSettings,
    ambientPalette: AmbientPalette,
    isExitingToPortrait: Boolean = false,
    onExitLandscape: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipPrev: () -> Unit,
    onSkipNext: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleFavorite: (TrackEntity) -> Unit,
    onToggleKeepScreenOn: (Boolean) -> Unit,
    styleActions: LyricsStyleActions,
    onSearchOnline: (String) -> Unit,
    onApplyCandidate: (OnlineLyricCandidate) -> Unit,
    onImportLocalLrc: (Uri) -> Unit,
    onClearOverride: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val vinylAccent by animateColorAsState(ambientPalette.vinylAccent, tween(650), label = "land_vinyl_accent")
    val primaryGlow by animateColorAsState(ambientPalette.primary, tween(650), label = "land_primary_glow")

    val listState = rememberLazyListState()
    var showStyleDrawer by remember { mutableStateOf(false) }
    var showSearchSheet by remember { mutableStateOf(false) }
    var userDraggingPause by remember { mutableStateOf(false) }
    var viewportHeightPx by remember { mutableIntStateOf(0) }
    var keepScreenToast by remember { mutableStateOf<String?>(null) }

    val keepOnHint = stringResource(R.string.player_keep_screen_on_hint)
    val keepOffHint = stringResource(R.string.player_keep_screen_off_hint)

    LaunchedEffect(keepScreenToast) {
        if (keepScreenToast != null) {
            delay(1600)
            keepScreenToast = null
        }
    }

    val lrcPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onImportLocalLrc(uri)
    }

    val doc = lyricsState.document

    // 60fps 局部时钟平滑推进
    var smoothPositionMs by remember(track.path) { mutableLongStateOf(playback.positionMs) }
    LaunchedEffect(playback.positionMs, playback.isPlaying, doc?.isSynced) {
        val anchorPos = playback.positionMs
        val anchorWall = SystemClock.elapsedRealtime()
        smoothPositionMs = anchorPos
        if (!playback.isPlaying || doc == null || !doc.isSynced) return@LaunchedEffect
        while (true) {
            withFrameNanos {
                val elapsed = (SystemClock.elapsedRealtime() - anchorWall).coerceIn(0L, 650L)
                smoothPositionMs = (anchorPos + elapsed).coerceAtMost(playback.durationMs.coerceAtLeast(anchorPos + 650L))
            }
        }
    }

    val activeIndex = remember(doc, smoothPositionMs) {
        if (doc != null && doc.isSynced) {
            LrcParser.findActiveIndex(doc.lines, smoothPositionMs, doc.offsetMs)
        } else -1
    }

    val sweepProgress = remember(doc, activeIndex, smoothPositionMs, playback.durationMs) {
        if (doc != null && doc.isSynced && activeIndex >= 0) {
            LyricsProgressMath.lineProgress(
                lines = doc.lines,
                activeIndex = activeIndex,
                positionMs = smoothPositionMs,
                offsetMs = doc.offsetMs,
                trackDurationMs = playback.durationMs,
            )
        } else 0f
    }

    val isUserDragging by listState.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(isUserDragging) {
        if (isUserDragging) {
            userDraggingPause = true
        } else if (userDraggingPause) {
            delay(4000)
            userDraggingPause = false
        }
    }

    LaunchedEffect(activeIndex, userDraggingPause, doc?.lines?.size, viewportHeightPx) {
        if (!userDraggingPause && activeIndex >= 0 && doc != null && doc.isSynced) {
            val offsetPx = if (viewportHeightPx > 0) -(viewportHeightPx * 0.34f).toInt() else -140
            runCatching {
                listState.animateScrollToItem(index = activeIndex, scrollOffset = offsetPx)
            }
        }
    }

    val durationMs = playback.durationMs.coerceAtLeast(1L)
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubFraction by remember { mutableFloatStateOf(0f) }
    val liveFraction = (smoothPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    val displayFraction = if (isScrubbing) scrubFraction else liveFraction

    val composeFont = settings.lyricsFontFamily.toComposeFontFamily()
    val letterSpacing = settings.lyricsFontFamily.letterSpacingSp().sp
    // 横屏垂直高度较紧凑，针对单屏 4~5 行舒适排版自动微调字号
    val activeSp = (settings.lyricsFontSizeSp * 0.88f).coerceIn(17f, 24f)
    val inactiveSp = (activeSp * 0.74f).coerceAtLeast(13.5f)
    val lineMult = settings.lyricsLineSpacing.lineHeightMultiplier

    var vinylSwipeDrag by remember { mutableFloatStateOf(0f) }
    val dampedVinylDragX by animateFloatAsState(
        targetValue = SonifyMotion.elasticDragOffset(vinylSwipeDrag, maxVisualPx = 68f, resistance = 0.5f),
        animationSpec = SonifyMotion.snappySpring(),
        label = "ls_vinyl_drag_x",
    )

    val enterAnim = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(32)
        enterAnim.animateTo(
            targetValue = 1f,
            animationSpec = tween(SonifyMotion.LandscapeEntranceDurationMs, easing = SonifyMotion.DecelEasing),
        )
    }
    val exitProgress by animateFloatAsState(
        targetValue = if (isExitingToPortrait) 1f else 0f,
        animationSpec = tween(SonifyMotion.OrientationTransitionLeadOutMs, easing = SonifyMotion.DecelEasing),
        label = "ls_exit_progress",
    )
    val em = SonifyMotion.landscapeEntranceMetrics(enterAnim.value)
    val exitAlpha = 1f - exitProgress
    val density = LocalDensity.current
    val discEnterPx = with(density) { em.discOffsetFraction * 120.dp.toPx() + exitProgress * 84.dp.toPx() }
    val lyricsEnterPx = with(density) { em.lyricsOffsetFraction * 32.dp.toPx() - exitProgress * 28.dp.toPx() }
    val utilityOffsetYPx = with(density) { (1f - em.utilityAlpha) * (-12.dp.toPx()) - exitProgress * 10.dp.toPx() }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF050608))
            .pointerInput(showStyleDrawer) {
                detectTapGestures {
                    if (showStyleDrawer) showStyleDrawer = false
                }
            },
    ) {
        val discDiameter = (maxHeight * 1.24f).coerceIn(340.dp, 620.dp)
        val discOffsetX = discDiameter * 0.32f
        val discOffsetY = -maxHeight * 0.03f

        // 1. 纯黑曜石氛围底 + 仅环绕右侧黑胶缘的低饱和光晕
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = em.discAlpha * exitAlpha }
        ) {
            val w = size.width
            val h = size.height
            drawRect(color = Color(0xFF050608))

            val rimCenter = Offset(w * 0.80f, h * 0.48f)
            val rimRadius = h * 0.92f
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to vinylAccent.copy(alpha = 0.19f),
                    0.46f to primaryGlow.copy(alpha = 0.10f),
                    1.0f to Color.Transparent,
                    center = rimCenter,
                    radius = rimRadius,
                ),
                radius = rimRadius,
                center = rimCenter,
            )
        }

        // 2. 黑胶外缘星尘微粒层（主动避开左侧纯黑歌词阅读栏）
        AmbientParticleCanvas(
            mode = ParticleLayoutMode.LANDSCAPE_VINYL,
            primaryColor = primaryGlow,
            accentColor = vinylAccent,
            isPlaying = playback.isPlaying,
            enabled = settings.lyricsAmbientParticles,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = em.discAlpha * exitAlpha },
        )

        // 3. 右侧半露超大旋转黑胶唱片（支持轻点播放/暂停与左右滑动切歌）
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .offset(x = discOffsetX, y = discOffsetY)
                .graphicsLayer {
                    translationX = dampedVinylDragX + discEnterPx
                    val sc = em.discScale * (1f - 0.06f * exitProgress)
                    scaleX = sc
                    scaleY = sc
                    alpha = em.discAlpha * exitAlpha
                }
                .pointerInput(track.path) {
                    detectTapGestures { onTogglePlayPause() }
                }
                .pointerInput(track.path) {
                    detectHorizontalDragGestures(
                        onDragStart = { vinylSwipeDrag = 0f },
                        onHorizontalDrag = { _, drag -> vinylSwipeDrag += drag },
                        onDragEnd = {
                            if (vinylSwipeDrag < -90f) onSkipNext()
                            else if (vinylSwipeDrag > 90f) onSkipPrev()
                            vinylSwipeDrag = 0f
                        },
                        onDragCancel = { vinylSwipeDrag = 0f },
                    )
                },
        ) {
            VinylDisc(
                coverPath = track.coverPath,
                isPlaying = playback.isPlaying,
                size = discDiameter,
                discTintColor = if (settings.landscapeVinylTint) vinylAccent else null,
                labelFraction = 0.62f,
                showSpindleHole = false,
                showLabelBorder = false,
            )
        }

        // 4. 左侧歌词与播控主列（~52% 宽，适配挖孔屏安全区）
        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxWidth(0.54f)
                .fillMaxHeight()
                .graphicsLayer {
                    translationX = lyricsEnterPx
                    alpha = em.lyricsAlpha * exitAlpha
                }
                .displayCutoutPadding()
                .padding(start = 24.dp, end = 16.dp, top = 14.dp, bottom = 14.dp),
        ) {
            // 顶栏：极简 < 返回 + 歌名 - 歌手
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable { onExitLandscape() },
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                        contentDescription = stringResource(R.string.player_exit_landscape),
                        tint = Color.White.copy(alpha = 0.86f),
                        modifier = Modifier.size(28.dp),
                    )
                }
                Spacer(Modifier.width(4.dp))
                AnimatedContent(
                    targetState = track.path,
                    transitionSpec = {
                        fadeIn(tween(220, easing = SonifyMotion.DecelEasing)) togetherWith
                            fadeOut(tween(150))
                    },
                    label = "ls_track_title",
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = "${track.title} - ${track.artist}",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // 中部左对齐聚焦同步歌词
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .onSizeChanged { viewportHeightPx = it.height },
            ) {
                when {
                    lyricsState.isLoading -> {
                        CircularProgressIndicator(
                            color = vinylAccent,
                            strokeWidth = 2.dp,
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .size(24.dp),
                        )
                    }

                    doc == null || doc.isEmpty -> {
                        Column(
                            modifier = Modifier.align(Alignment.CenterStart),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.lyrics_empty_title),
                                fontSize = 17.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White.copy(alpha = 0.82f),
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(vinylAccent)
                                        .clickable { showSearchSheet = true }
                                        .padding(horizontal = 14.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(Icons.Rounded.Search, contentDescription = null, tint = Color(0xFF07080B), modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(stringResource(R.string.lyrics_search_online), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF07080B))
                                }
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(Color.White.copy(alpha = 0.12f))
                                        .clickable { lrcPicker.launch(arrayOf("*/*")) }
                                        .padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(Icons.Rounded.FileOpen, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(stringResource(R.string.lyrics_import_lrc), fontSize = 12.sp, color = Color.White)
                                }
                            }
                        }
                    }

                    else -> {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                                .drawWithContent {
                                    drawContent()
                                    drawRect(
                                        brush = Brush.verticalGradient(
                                            0.0f to Color.Transparent,
                                            0.12f to Color.White,
                                            0.84f to Color.White,
                                            1.0f to Color.Transparent,
                                        ),
                                        blendMode = BlendMode.DstIn,
                                    )
                                },
                            contentPadding = PaddingValues(top = 24.dp, bottom = 36.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            itemsIndexed(doc.lines, key = { idx, line -> "${idx}_${line.timeMs}" }) { idx, line ->
                                val isActive = doc.isSynced && idx == activeIndex
                                val depth = if (doc.isSynced && activeIndex >= 0) {
                                    LyricsProgressMath.depthStyle(idx - activeIndex, userDraggingPause)
                                } else {
                                    LyricsProgressMath.depthStyle(0, isDragging = true)
                                }

                                val animatedAlpha by animateFloatAsState(
                                    targetValue = if (!doc.isSynced) 0.86f else depth.alpha,
                                    animationSpec = tween(240),
                                    label = "land_lyr_alpha",
                                )
                                val animatedScale by animateFloatAsState(
                                    targetValue = if (!doc.isSynced) 1.0f else depth.scale.coerceAtMost(1.03f),
                                    animationSpec = tween(240),
                                    label = "land_lyr_scale",
                                )
                                val blurMod = if (
                                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                                    doc.isSynced &&
                                    depth.blurDp > 0.1f
                                ) {
                                    Modifier.blur(depth.blurDp.dp)
                                } else Modifier

                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(blurMod)
                                        .graphicsLayer {
                                            scaleX = animatedScale
                                            scaleY = animatedScale
                                            transformOrigin = TransformOrigin(0f, 0.5f)
                                        }
                                        .clickable(
                                            enabled = doc.isSynced,
                                            indication = null,
                                            interactionSource = remember { MutableInteractionSource() },
                                        ) {
                                            userDraggingPause = false
                                            onSeekTo((line.timeMs - doc.offsetMs).coerceAtLeast(0L))
                                        }
                                        .padding(vertical = 1.dp),
                                ) {
                                    if (isActive) {
                                        ActiveLyricText(
                                            text = line.text,
                                            highlightStyle = settings.lyricsHighlightStyle,
                                            sweepProgress = sweepProgress,
                                            fontSizeSp = activeSp,
                                            lineHeightSp = activeSp * lineMult,
                                            fontFamily = settings.lyricsFontFamily,
                                            boldActive = settings.lyricsBoldActive,
                                            textAlign = TextAlign.Start,
                                            glowColor = vinylAccent,
                                            accentColor = vinylAccent,
                                        )
                                    } else {
                                        Text(
                                            text = line.text,
                                            style = TextStyle(
                                                fontSize = inactiveSp.sp,
                                                lineHeight = (inactiveSp * lineMult).sp,
                                                fontFamily = composeFont,
                                                fontWeight = FontWeight.Medium,
                                                letterSpacing = letterSpacing,
                                                color = Color.White.copy(alpha = animatedAlpha),
                                                textAlign = TextAlign.Start,
                                            ),
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }

                                    if (settings.lyricsShowTranslation && !line.translation.isNullOrBlank()) {
                                        Spacer(Modifier.height(3.dp))
                                        val transSp = (if (isActive) activeSp else inactiveSp) * 0.70f
                                        Text(
                                            text = line.translation,
                                            style = TextStyle(
                                                fontSize = transSp.sp,
                                                lineHeight = (transSp * 1.28f).sp,
                                                fontFamily = composeFont,
                                                color = Color.White.copy(alpha = if (isActive) 0.78f else animatedAlpha * 0.76f),
                                                textAlign = TextAlign.Start,
                                            ),
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 底部极细自定义进度条（2.5dp 轨道 + 9dp 柔白圆点，支持点击与拖动跳转）
            var trackWidthPx by remember { mutableFloatStateOf(1f) }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(26.dp)
                    .onSizeChanged { trackWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                    .pointerInput(durationMs) {
                        detectTapGestures { offset ->
                            val frac = (offset.x / trackWidthPx).coerceIn(0f, 1f)
                            onSeekTo((frac * durationMs).roundToInt().toLong())
                        }
                    }
                    .pointerInput(durationMs) {
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                isScrubbing = true
                                scrubFraction = (offset.x / trackWidthPx).coerceIn(0f, 1f)
                            },
                            onHorizontalDrag = { change, _ ->
                                change.consume()
                                scrubFraction = (change.position.x / trackWidthPx).coerceIn(0f, 1f)
                            },
                            onDragEnd = {
                                onSeekTo((scrubFraction * durationMs).roundToInt().toLong())
                                isScrubbing = false
                            },
                            onDragCancel = { isScrubbing = false },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val cy = size.height / 2f
                    val trackH = 2.6.dp.toPx()
                    val radius = trackH / 2f
                    val filledW = (size.width * displayFraction).coerceIn(0f, size.width)

                    // 未播轨道
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.24f),
                        topLeft = Offset(0f, cy - radius),
                        size = androidx.compose.ui.geometry.Size(size.width, trackH),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius, radius),
                    )
                    // 已播强调色轨道
                    if (filledW > 0f) {
                        drawRoundRect(
                            color = vinylAccent,
                            topLeft = Offset(0f, cy - radius),
                            size = androidx.compose.ui.geometry.Size(filledW, trackH),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius, radius),
                        )
                    }
                    // 柔白圆点滑块
                    drawCircle(
                        color = Color.White.copy(alpha = 0.94f),
                        radius = if (isScrubbing) 5.5.dp.toPx() else 4.2.dp.toPx(),
                        center = Offset(filledW, cy),
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            // 播控栏：强调色上一曲 / 胶囊主播放暂停键 / 下一曲 + 右侧收藏红心
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    IconButton(
                        onClick = onSkipPrev,
                        modifier = Modifier
                            .size(40.dp)
                            .pressScale(0.88f),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = stringResource(R.string.player_prev),
                            tint = vinylAccent,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .width(66.dp)
                            .height(40.dp)
                            .pressScale(0.91f)
                            .clip(RoundedCornerShape(999.dp))
                            .background(vinylAccent)
                            .clickable { onTogglePlayPause() },
                        contentAlignment = Alignment.Center,
                    ) {
                        AnimatedPlayPauseIcon(
                            isPlaying = playback.isPlaying,
                            tint = Color(0xFF07080C),
                            size = 26.dp,
                            contentDescription = stringResource(if (playback.isPlaying) R.string.common_pause else R.string.common_play),
                        )
                    }
                    IconButton(
                        onClick = onSkipNext,
                        modifier = Modifier
                            .size(40.dp)
                            .pressScale(0.88f),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = stringResource(R.string.player_next),
                            tint = vinylAccent,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }

                Spacer(Modifier.weight(1f))

                AnimatedFavoriteButton(
                    isFavorite = track.isFavorite,
                    activeTint = vinylAccent,
                    inactiveTint = Color.White.copy(alpha = 0.72f),
                    iconSize = 24.dp,
                    contentDescription = stringResource(R.string.player_favorite),
                    onClick = { onToggleFavorite(track) },
                    modifier = Modifier.size(40.dp),
                )
            }
        }

        // 5. 右上角 3 枚极简功能图标（屏幕常亮 / 氛围样式抽屉 / 切回竖屏）
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .graphicsLayer {
                    translationY = utilityOffsetYPx
                    alpha = em.utilityAlpha * exitAlpha
                }
                .displayCutoutPadding()
                .padding(top = 14.dp, end = 18.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Color.Black.copy(alpha = 0.28f))
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // 图标 1：屏幕常亮（带 On/Off 迷你角标）
            LandscapeUtilityIcon(
                icon = Icons.Rounded.WbSunny,
                contentDescription = stringResource(R.string.player_keep_screen_on),
                active = settings.immersiveKeepScreenOn,
                accentColor = vinylAccent,
                badgeText = stringResource(
                    if (settings.immersiveKeepScreenOn) R.string.player_landscape_badge_on
                    else R.string.player_landscape_badge_off
                ),
                onClick = {
                    val next = !settings.immersiveKeepScreenOn
                    onToggleKeepScreenOn(next)
                    keepScreenToast = if (next) keepOnHint else keepOffHint
                },
            )
            // 图标 2：氛围与歌词样式面板
            LandscapeUtilityIcon(
                icon = Icons.Rounded.AutoAwesome,
                contentDescription = stringResource(R.string.player_landscape_style_title),
                active = showStyleDrawer,
                accentColor = vinylAccent,
                onClick = { showStyleDrawer = !showStyleDrawer },
            )
            // 图标 3：切回竖屏
            LandscapeUtilityIcon(
                icon = Icons.Rounded.ScreenRotation,
                contentDescription = stringResource(R.string.player_exit_landscape),
                active = false,
                accentColor = vinylAccent,
                onClick = onExitLandscape,
            )
        }

        // 屏幕常亮状态轻提示胶囊
        AnimatedVisibility(
            visible = keepScreenToast != null,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(240)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 18.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xE0141519))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text(
                    text = keepScreenToast.orEmpty(),
                    fontSize = 12.sp,
                    color = Color.White,
                )
            }
        }

        // 6. 右侧滑出紧凑氛围样式抽屉（支持实时开关黑胶染色、微尘粒子、歌词高亮与在线搜词）
        AnimatedVisibility(
            visible = showStyleDrawer,
            enter = sonifyDrawerSlideInRight(),
            exit = sonifyDrawerSlideOutRight(),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .displayCutoutPadding()
                .padding(12.dp),
        ) {
            LandscapeStyleDrawer(
                settings = settings,
                accentColor = vinylAccent,
                actions = styleActions,
                onOpenSearch = {
                    showStyleDrawer = false
                    showSearchSheet = true
                },
                onClose = { showStyleDrawer = false },
            )
        }
    }

    if (showSearchSheet) {
        LyricsSearchSheet(
            track = track,
            lyricsState = lyricsState,
            onSearch = onSearchOnline,
            onSelectCandidate = { cand ->
                onApplyCandidate(cand)
                showSearchSheet = false
            },
            onImportLocalLrc = {
                showSearchSheet = false
                lrcPicker.launch(arrayOf("*/*"))
            },
            onRestoreAuto = {
                onClearOverride()
                showSearchSheet = false
            },
            onDismiss = { showSearchSheet = false },
        )
    }
}

@Composable
private fun LandscapeUtilityIcon(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    accentColor: Color,
    badgeText: String? = null,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .pressScale(0.90f)
            .clip(CircleShape)
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (active) accentColor else Color.White.copy(alpha = 0.88f),
            modifier = Modifier.size(21.dp),
        )
        if (badgeText != null) {
            Text(
                text = badgeText,
                fontSize = 8.sp,
                fontWeight = FontWeight.Bold,
                color = if (active) accentColor else Color.White.copy(alpha = 0.78f),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 2.dp, end = 2.dp),
            )
        }
    }
}

@Composable
private fun LandscapeStyleDrawer(
    settings: AppSettings,
    accentColor: Color,
    actions: LyricsStyleActions,
    onOpenSearch: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = LocalHiFiColors.current
    Column(
        modifier = Modifier
            .width(290.dp)
            .fillMaxHeight()
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xF5121318))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(20.dp))
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
            ) {}
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.player_landscape_style_title),
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onClose, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.common_close), tint = colors.textSecondary, modifier = Modifier.size(18.dp))
            }
        }

        Spacer(Modifier.height(8.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            DrawerToggleRow(
                label = stringResource(R.string.lyrics_style_vinyl_tint),
                checked = settings.landscapeVinylTint,
                accentColor = accentColor,
                onCheckedChange = actions.onToggleLandscapeVinylTint,
            )
            DrawerToggleRow(
                label = stringResource(R.string.lyrics_style_particles),
                checked = settings.lyricsAmbientParticles,
                accentColor = accentColor,
                onCheckedChange = actions.onToggleAmbientParticles,
            )
            DrawerToggleRow(
                label = stringResource(R.string.lyrics_style_show_translation),
                checked = settings.lyricsShowTranslation,
                accentColor = accentColor,
                onCheckedChange = actions.onToggleShowTranslation,
            )

            // 字号微调
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(stringResource(R.string.lyrics_style_font_size), fontSize = 12.sp, color = colors.textSecondary)
                    Text("${settings.lyricsFontSizeSp} sp", fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = accentColor)
                }
                Slider(
                    value = settings.lyricsFontSizeSp.toFloat(),
                    onValueChange = { actions.onChangeFontSizeSp(it.roundToInt()) },
                    valueRange = 16f..32f,
                    colors = SliderDefaults.colors(
                        thumbColor = accentColor,
                        activeTrackColor = accentColor,
                        inactiveTrackColor = Color.White.copy(alpha = 0.18f),
                    ),
                )
            }

            // 高亮动效
            Column {
                Text(stringResource(R.string.lyrics_style_highlight), fontSize = 12.sp, color = colors.textSecondary)
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    LyricsHighlightStyle.entries.forEach { hl ->
                        val lbl = stringResource(
                            when (hl) {
                                LyricsHighlightStyle.PROGRESSIVE_SWEEP -> R.string.lyrics_hl_sweep_short
                                LyricsHighlightStyle.GLOW_PURE -> R.string.lyrics_hl_pure_short
                                LyricsHighlightStyle.ACCENT_TINT -> R.string.lyrics_hl_accent_short
                                LyricsHighlightStyle.CAPSULE_FOCUS -> R.string.lyrics_hl_capsule_short
                            }
                        )
                        val selected = settings.lyricsHighlightStyle == hl
                        val chipBg by animateColorAsState(
                            targetValue = if (selected) accentColor else Color.White.copy(alpha = 0.08f),
                            animationSpec = tween(180, easing = SonifyMotion.DecelEasing),
                            label = "ls_hl_bg",
                        )
                        val chipFg by animateColorAsState(
                            targetValue = if (selected) Color(0xFF07080C) else Color.White,
                            animationSpec = tween(180, easing = SonifyMotion.DecelEasing),
                            label = "ls_hl_fg",
                        )
                        Box(
                            modifier = Modifier
                                .pressScale(0.94f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(chipBg)
                                .clickable { actions.onChangeHighlightStyle(hl) }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = lbl,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = chipFg,
                            )
                        }
                    }
                }
            }

            // 在线搜词快捷入口
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .pressScale(0.96f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .clickable { onOpenSearch() }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(Icons.Rounded.Search, contentDescription = null, tint = accentColor, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.lyrics_sheet_search_title), fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun DrawerToggleRow(
    label: String,
    checked: Boolean,
    accentColor: Color,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 12.sp, color = Color.White, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = accentColor,
                uncheckedThumbColor = Color(0xFFB3B3B3),
                uncheckedTrackColor = Color(0xFF2E2E2E),
            ),
        )
    }
}
