package com.sonify.player.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sign
import kotlin.math.sin

/**
 * Sonify 统一动效物理引擎与 60fps 微交互原语（兼容 API 24+，无 Modifier.blur 依赖）。
 */
object SonifyMotion {
    val DecelEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
    val AccelEasing = CubicBezierEasing(0.4f, 0f, 1f, 1f)

    const val SheetEnterDurationMs = 260
    const val SheetExitDurationMs = 200
    const val PageTransitionMs = 260
    const val MicroDurationMs = 180
    const val OrientationTransitionLeadOutMs = 150
    const val OrientationTransitionTimeoutMs = 650L
    const val LandscapeEntranceDurationMs = 440
    const val PortraitReturnDurationMs = 380
    const val PlayerExpandDurationMs = 360
    const val PlayerCollapseDurationMs = 340

    fun <T> snappySpring() = spring<T>(
        dampingRatio = 0.78f,
        stiffness = 480f,
    )

    fun <T> bouncyHeartSpring() = spring<T>(
        dampingRatio = 0.42f,
        stiffness = 560f,
    )

    fun <T> smoothSpring() = spring<T>(
        dampingRatio = 0.88f,
        stiffness = 360f,
    )

    /**
     * 阻尼软限幅弹性偏移公式：`sign(raw) * maxVisualPx * (1 - exp(-|raw| * resistance / maxVisualPx))`。
     * 用于黑胶封面左右滑动切歌与播放页下拉收起的跟手阻尼反馈。
     */
    fun elasticDragOffset(
        rawPx: Float,
        maxVisualPx: Float = 180f,
        resistance: Float = 0.45f,
    ): Float {
        if (rawPx == 0f || maxVisualPx <= 0f || resistance <= 0f) return 0f
        val magnitude = abs(rawPx)
        val damped = maxVisualPx * (1f - exp((-magnitude * resistance / maxVisualPx).toDouble()).toFloat())
        return sign(rawPx) * damped
    }

    /**
     * 全屏播放页弹出/下拉收起时底层音乐库主界面的景深缩放：`0.93f..1.0f`。
     */
    fun collapseBackdropScale(dragFraction: Float): Float {
        val clamped = dragFraction.coerceIn(0f, 1f)
        return 0.93f + 0.07f * clamped
    }

    /**
     * 全屏播放页弹出/下拉收起时底层音乐库主界面的透明度：`0.72f..1.0f`。
     */
    fun collapseBackdropAlpha(dragFraction: Float): Float {
        val clamped = dragFraction.coerceIn(0f, 1f)
        return 0.72f + 0.28f * clamped
    }

    /**
     * 横屏黑胶 × 歌词分层入场关键参数（右黑胶 / 左歌词 / 右上工具栏错峰滑入淡显）。
     */
    data class LandscapeEntranceMetrics(
        val discOffsetFraction: Float,
        val discScale: Float,
        val discAlpha: Float,
        val lyricsOffsetFraction: Float,
        val lyricsAlpha: Float,
        val utilityAlpha: Float,
    )

    fun landscapeEntranceMetrics(progress: Float): LandscapeEntranceMetrics {
        val p = progress.coerceIn(0f, 1f)
        val lp = ((p - 0.12f) / 0.83f).coerceIn(0f, 1f)
        val up = ((p - 0.28f) / 0.72f).coerceIn(0f, 1f)
        return LandscapeEntranceMetrics(
            discOffsetFraction = 1f - p,
            discScale = 0.88f + 0.12f * p,
            discAlpha = (p / 0.65f).coerceIn(0f, 1f),
            lyricsOffsetFraction = -(1f - lp),
            lyricsAlpha = lp,
            utilityAlpha = up,
        )
    }

    /**
     * 横屏退回竖屏时竖屏播放页的回旋绽放与播控区轻盈上浮入场参数。
     */
    data class PortraitReturnMetrics(
        val artworkScale: Float,
        val artworkRotationDeg: Float,
        val controlsOffsetFraction: Float,
        val contentAlpha: Float,
    )

    fun portraitReturnMetrics(progress: Float): PortraitReturnMetrics {
        val p = progress.coerceIn(0f, 1f)
        val cp = ((p - 0.10f) / 0.90f).coerceIn(0f, 1f)
        return PortraitReturnMetrics(
            artworkScale = 0.88f + 0.12f * p,
            artworkRotationDeg = 8f * (1f - p),
            controlsOffsetFraction = 1f - cp,
            contentAlpha = (p / 0.70f).coerceIn(0f, 1f),
        )
    }

    /**
     * 3 根律动均衡器柱归一化高度 `[0.18f..1.0f]`；暂停态返回稳定静态高度。
     */
    fun equalizerBarHeights(phaseRad: Float, isPlaying: Boolean): FloatArray {
        if (!isPlaying) {
            return floatArrayOf(0.28f, 0.46f, 0.32f)
        }
        val b0 = 0.59f + 0.41f * sin(phaseRad.toDouble()).toFloat()
        val b1 = 0.59f + 0.41f * sin((phaseRad + 2.0943952f).toDouble()).toFloat()
        val b2 = 0.59f + 0.41f * sin((phaseRad + 4.1887903f).toDouble()).toFloat()
        return floatArrayOf(
            b0.coerceIn(0.18f, 1f),
            b1.coerceIn(0.18f, 1f),
            b2.coerceIn(0.18f, 1f),
        )
    }
}

fun sonifyPageSlideSpec(forward: Boolean): ContentTransform {
    val dur = SonifyMotion.PageTransitionMs
    val easing = SonifyMotion.DecelEasing
    val enterSlide = slideInHorizontally(
        animationSpec = tween(dur, easing = easing),
        initialOffsetX = { w -> if (forward) w / 5 else -w / 5 },
    )
    val exitSlide = slideOutHorizontally(
        animationSpec = tween(SonifyMotion.SheetExitDurationMs, easing = easing),
        targetOffsetX = { w -> if (forward) -w / 6 else w / 6 },
    )
    return (enterSlide + fadeIn(tween(dur, easing = easing))) togetherWith
        (exitSlide + fadeOut(tween(160, easing = easing)))
}

fun sonifyTabCrossfadeSpec(): ContentTransform {
    val easing = SonifyMotion.DecelEasing
    return (fadeIn(tween(200, easing = easing)) +
        scaleIn(initialScale = 0.985f, animationSpec = tween(220, easing = easing))) togetherWith
        fadeOut(tween(150, easing = easing))
}

fun sonifyDrawerSlideInRight(): EnterTransition =
    slideInHorizontally(
        animationSpec = spring(dampingRatio = 0.86f, stiffness = 420f),
        initialOffsetX = { it },
    ) + fadeIn(tween(200, easing = SonifyMotion.DecelEasing))

fun sonifyDrawerSlideOutRight(): ExitTransition =
    slideOutHorizontally(
        animationSpec = tween(200, easing = SonifyMotion.DecelEasing),
        targetOffsetX = { it },
    ) + fadeOut(tween(160, easing = SonifyMotion.DecelEasing))

fun sonifyDrawerSlideInBottom(): EnterTransition =
    slideInVertically(
        animationSpec = spring(dampingRatio = 0.86f, stiffness = 420f),
        initialOffsetY = { it },
    ) + fadeIn(tween(200, easing = SonifyMotion.DecelEasing))

fun sonifyDrawerSlideOutBottom(): ExitTransition =
    slideOutVertically(
        animationSpec = tween(200, easing = SonifyMotion.DecelEasing),
        targetOffsetY = { it },
    ) + fadeOut(tween(160, easing = SonifyMotion.DecelEasing))

/**
 * 全屏播放页从底部 MiniPlayer 卡片展开过渡。
 */
fun sonifyPlayerEnterTransition(): EnterTransition {
    val easing = SonifyMotion.DecelEasing
    val dur = SonifyMotion.PlayerExpandDurationMs
    return slideInVertically(tween(dur, easing = easing)) { it } +
        scaleIn(
            initialScale = 0.94f,
            transformOrigin = TransformOrigin(0.5f, 0.94f),
            animationSpec = tween(dur, easing = easing),
        ) +
        fadeIn(tween(140, easing = easing))
}

/**
 * 全屏播放页点击左上角收起/下拉退出回落至 MiniPlayer 的卡片缩放下滑过渡
 * （延后 fadeOut 至最后 130ms，完整展示下沉落位轨迹）。
 */
fun sonifyPlayerExitTransition(): ExitTransition {
    val easing = SonifyMotion.DecelEasing
    return slideOutVertically(tween(SonifyMotion.PlayerCollapseDurationMs, easing = easing)) { it } +
        scaleOut(
            targetScale = 0.92f,
            transformOrigin = TransformOrigin(0.5f, 0.94f),
            animationSpec = tween(320, easing = easing),
        ) +
        fadeOut(tween(130, delayMillis = 200, easing = easing))
}

/**
 * 不吞掉点击或列表滚动事件的轻量按压缩放反馈（使用 PointerEventPass.Initial 观测按下/抬起）。
 */
fun Modifier.pressScale(
    pressedScale: Float = 0.94f,
    enabled: Boolean = true,
): Modifier = composed {
    if (!enabled) return@composed this
    var isPressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = SonifyMotion.snappySpring(),
        label = "press_scale",
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .pointerInput(enabled) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                isPressed = true
                waitForUpOrCancellation(pass = PointerEventPass.Initial)
                isPressed = false
            }
        }
}

/**
 * ModalBottomSheet 内容统一入场与高度自适应丝滑容器：
 * 首次挂载时呈现 220ms 柔和上浮淡入，并在内部表单/列表高度变化时平滑弹簧伸缩。
 */
@Composable
fun SonifySheetContainer(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val alphaAnim = remember { Animatable(0f) }
    val initialOffsetPx = with(LocalDensity.current) { 14.dp.toPx() }
    val offsetYPxAnim = remember { Animatable(initialOffsetPx) }

    LaunchedEffect(Unit) {
        launch {
            alphaAnim.animateTo(
                targetValue = 1f,
                animationSpec = tween(220, easing = SonifyMotion.DecelEasing),
            )
        }
        launch {
            offsetYPxAnim.animateTo(
                targetValue = 0f,
                animationSpec = tween(240, easing = SonifyMotion.DecelEasing),
            )
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = alphaAnim.value
                translationY = offsetYPxAnim.value
            }
            .animateContentSize(
                animationSpec = spring(
                    dampingRatio = 0.86f,
                    stiffness = 400f,
                )
            )
    ) {
        content()
    }
}

/**
 * 收藏红心绽放图标（纯图标层，适用于菜单行或已有外部点击区的场景）。
 */
@Composable
fun AnimatedFavoriteIcon(
    isFavorite: Boolean,
    activeTint: Color,
    inactiveTint: Color,
    size: Dp,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    val scale = remember { Animatable(1f) }
    val burstProgress = remember { Animatable(0f) }
    var lastFavorite by remember { mutableStateOf(isFavorite) }

    LaunchedEffect(isFavorite) {
        if (isFavorite != lastFavorite) {
            if (isFavorite) {
                burstProgress.snapTo(0.01f)
                launch {
                    burstProgress.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(380, easing = SonifyMotion.DecelEasing),
                    )
                    burstProgress.snapTo(0f)
                }
                scale.snapTo(0.76f)
                scale.animateTo(
                    targetValue = 1.32f,
                    animationSpec = tween(110, easing = FastOutSlowInEasing),
                )
                scale.animateTo(
                    targetValue = 1f,
                    animationSpec = SonifyMotion.bouncyHeartSpring(),
                )
            } else {
                burstProgress.snapTo(0f)
                scale.animateTo(0.84f, tween(90))
                scale.animateTo(1f, SonifyMotion.snappySpring())
            }
            lastFavorite = isFavorite
        }
    }

    val tint by animateColorAsState(
        targetValue = if (isFavorite) activeTint else inactiveTint,
        animationSpec = tween(220, easing = SonifyMotion.DecelEasing),
        label = "fav_tint",
    )

    val boxSize = size * 1.65f
    Box(
        modifier = modifier.size(boxSize),
        contentAlignment = Alignment.Center,
    ) {
        val p = burstProgress.value
        if (p > 0f && p < 1f) {
            Canvas(modifier = Modifier.size(boxSize)) {
                val center = Offset(this.size.width / 2f, this.size.height / 2f)
                val maxR = this.size.minDimension * 0.48f
                val minR = this.size.minDimension * 0.20f
                val ringRadius = minR + (maxR - minR) * p
                val alpha = (1f - p).coerceIn(0f, 1f)

                drawCircle(
                    color = activeTint.copy(alpha = alpha * 0.48f),
                    radius = ringRadius,
                    center = center,
                    style = Stroke(width = (2.2f * (1f - p * 0.55f)).dp.toPx()),
                )

                val dotRadius = (2.1f * (1f - p * 0.5f)).dp.toPx()
                val dotDist = minR + (maxR - minR) * (p * 1.08f)
                for (i in 0 until 6) {
                    val angle = i * (PI / 3.0) - PI / 2.0
                    val dx = center.x + (cos(angle) * dotDist).toFloat()
                    val dy = center.y + (sin(angle) * dotDist).toFloat()
                    drawCircle(
                        color = activeTint.copy(alpha = alpha * 0.85f),
                        radius = dotRadius,
                        center = Offset(dx, dy),
                    )
                }
            }
        }

        Icon(
            imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier
                .size(size)
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                },
        )
    }
}

/**
 * 带弹性过冲缩放与 6 星点径向扩散光环的收藏红心按钮。
 */
@Composable
fun AnimatedFavoriteButton(
    isFavorite: Boolean,
    activeTint: Color,
    inactiveTint: Color,
    iconSize: Dp = 26.dp,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    IconButton(
        onClick = onClick,
        modifier = modifier.pressScale(0.88f),
    ) {
        AnimatedFavoriteIcon(
            isFavorite = isFavorite,
            activeTint = activeTint,
            inactiveTint = inactiveTint,
            size = iconSize,
            contentDescription = contentDescription,
        )
    }
}

/**
 * 播放 / 暂停图标流畅缩放淡入淡出形态切换。
 */
@Composable
fun AnimatedPlayPauseIcon(
    isPlaying: Boolean,
    tint: Color,
    size: Dp,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    AnimatedContent(
        targetState = isPlaying,
        transitionSpec = {
            (scaleIn(initialScale = 0.72f, animationSpec = tween(160, easing = SonifyMotion.DecelEasing)) +
                fadeIn(tween(140))) togetherWith
                (scaleOut(targetScale = 0.72f, animationSpec = tween(110)) +
                    fadeOut(tween(100)))
        },
        label = "play_pause_morph",
        modifier = modifier,
    ) { playing ->
        Icon(
            imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(size),
        )
    }
}

/**
 * 3 根 60fps 律动均衡器柱，暂停时自动停止时钟并落回静态高度，零内存分配。
 */
@Composable
fun PlayingEqualizerIndicator(
    isPlaying: Boolean,
    color: Color,
    modifier: Modifier = Modifier.size(14.dp),
) {
    val phase = if (isPlaying) {
        val transition = rememberInfiniteTransition(label = "eq_bars")
        val anim by transition.animateFloat(
            initialValue = 0f,
            targetValue = (2f * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 900, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "eq_phase",
        )
        anim
    } else {
        0f
    }

    val heights = SonifyMotion.equalizerBarHeights(phase, isPlaying)

    Canvas(modifier = modifier) {
        val barCount = 3
        val barWidth = size.width * 0.22f
        val gap = (size.width - barWidth * barCount) / (barCount - 1)
        val corner = CornerRadius(barWidth / 2f, barWidth / 2f)

        for (i in 0 until barCount) {
            val h = size.height * heights[i]
            val left = i * (barWidth + gap)
            val top = size.height - h
            drawRoundRect(
                color = color,
                topLeft = Offset(left, top),
                size = Size(barWidth, h),
                cornerRadius = corner,
            )
        }
    }
}
