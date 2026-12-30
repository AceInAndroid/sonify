package com.sonify.player.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

enum class ParticleLayoutMode {
    PORTRAIT_LYRICS,
    LANDSCAPE_VINYL,
}

data class VinylParticle(
    val baseX: Float,
    val baseY: Float,
    val radiusDp: Float,
    val driftSpeedX: Float,
    val driftSpeedY: Float,
    val twinkleFreq: Float,
    val twinklePhase: Float,
    val tintMix: Float,
    val baseAlpha: Float,
)

data class VinylParticleSample(
    val x: Float,
    val y: Float,
    val alpha: Float,
)

/**
 * 纯函数确定性黑胶星尘微粒引擎（无 Android UI 依赖，100% JVM 可单测）：
 * - 竖屏歌词态：粒子轻缓环绕边缘暗角流转，中央歌词阅读区主动衰减至 16%，绝不抢占文字视线；
 * - 横屏黑胶态：粒子集中环绕右侧黑胶左缘散逸（仿星尘光晕），左侧歌词栏保持纯净高对比深黑底。
 */
object VinylParticleField {

    const val PORTRAIT_COUNT = 30
    const val LANDSCAPE_COUNT = 44

    fun generate(mode: ParticleLayoutMode): List<VinylParticle> {
        val count = when (mode) {
            ParticleLayoutMode.PORTRAIT_LYRICS -> PORTRAIT_COUNT
            ParticleLayoutMode.LANDSCAPE_VINYL -> LANDSCAPE_COUNT
        }
        var state = when (mode) {
            ParticleLayoutMode.PORTRAIT_LYRICS -> 0x5EED1029L
            ParticleLayoutMode.LANDSCAPE_VINYL -> 0x9E3779B9L
        }

        fun nextFloat(): Float {
            state = (state * 6364136223846793005L + 1442695040888963407L)
            val bits = ((state ushr 40) and 0xFFFFFFL).toFloat()
            return bits / 16777216f
        }

        return List(count) { idx ->
            val rawX = nextFloat()
            val rawY = nextFloat()
            val (bx, by) = when (mode) {
                ParticleLayoutMode.PORTRAIT_LYRICS -> {
                    // 优先分布在画面四周边缘带，保持中央歌词走廊清净
                    if (idx % 3 != 0) {
                        val edgeX = if (idx % 2 == 0) 0.03f + rawX * 0.14f else 0.83f + rawX * 0.14f
                        edgeX to rawY
                    } else {
                        val edgeY = if (idx % 6 == 0) 0.03f + rawY * 0.18f else 0.79f + rawY * 0.18f
                        rawX to edgeY
                    }
                }

                ParticleLayoutMode.LANDSCAPE_VINYL -> {
                    // 围绕右侧半露黑胶外缘形成弧形星尘晕带（x ≈ 0.48..0.88）
                    val bandX = 0.47f + rawX * 0.44f
                    val arcOffset = (0.5f - kotlin.math.abs(rawY - 0.5f)) * 0.07f
                    (bandX - arcOffset).coerceIn(0.44f, 0.96f) to rawY
                }
            }

            VinylParticle(
                baseX = bx.coerceIn(0f, 1f),
                baseY = by.coerceIn(0f, 1f),
                radiusDp = 0.75f + nextFloat() * 1.35f,
                driftSpeedX = (nextFloat() - 0.5f) * 0.012f,
                driftSpeedY = -0.004f - nextFloat() * 0.010f,
                twinkleFreq = 0.45f + nextFloat() * 0.85f,
                twinklePhase = nextFloat() * (2f * PI.toFloat()),
                tintMix = nextFloat(),
                baseAlpha = 0.18f + nextFloat() * 0.18f,
            )
        }
    }

    fun sample(
        p: VinylParticle,
        timeSec: Float,
        mode: ParticleLayoutMode,
    ): VinylParticleSample {
        val x = wrapUnit(p.baseX + p.driftSpeedX * timeSec + 0.008f * sin(timeSec * 0.4f + p.twinklePhase))
        val y = wrapUnit(p.baseY + p.driftSpeedY * timeSec)

        val twinkle = 0.55f + 0.45f * sin(timeSec * p.twinkleFreq + p.twinklePhase)
        val attenuation = spatialAttenuation(x, y, mode)
        val alpha = (p.baseAlpha * twinkle * attenuation).coerceIn(0f, 0.42f)

        return VinylParticleSample(x = x, y = y, alpha = alpha)
    }

    fun spatialAttenuation(x: Float, y: Float, mode: ParticleLayoutMode): Float {
        return when (mode) {
            ParticleLayoutMode.PORTRAIT_LYRICS -> {
                // 中央阅读区域 [0.14..0.86] x [0.22..0.78] 平滑衰减，绝不干扰歌词阅读
                val dx = ((x - 0.50f) / 0.36f).let { it * it }
                val dy = ((y - 0.50f) / 0.28f).let { it * it }
                val radial = sqrt((dx + dy).coerceAtLeast(0f))
                when {
                    radial <= 0.72f -> 0.16f
                    radial >= 1.18f -> 1.0f
                    else -> {
                        val t = (radial - 0.72f) / (1.18f - 0.72f)
                        0.16f + 0.84f * (t * t * (3f - 2f * t))
                    }
                }
            }

            ParticleLayoutMode.LANDSCAPE_VINYL -> {
                // 左侧歌词列 [0..0.44] 极低衰减；右侧唱片左缘 [0.54..0.76] 达到柔光峰值
                when {
                    x <= 0.36f -> 0.04f
                    x < 0.52f -> {
                        val t = (x - 0.36f) / (0.52f - 0.36f)
                        0.04f + 0.96f * (t * t * (3f - 2f * t))
                    }
                    x <= 0.78f -> 1.0f
                    else -> 0.65f
                }
            }
        }
    }

    private fun wrapUnit(v: Float): Float {
        val m = v % 1.0f
        return if (m < 0f) m + 1.0f else m
    }
}

/**
 * 零运行期对象分配的黑胶微尘粒子画布：
 * - 暂停或关闭时协程立刻退出，零功耗；
 * - 仅绘制极细柔和光点，保持高对比歌词可读性。
 */
@Composable
fun AmbientParticleCanvas(
    mode: ParticleLayoutMode,
    primaryColor: Color,
    accentColor: Color,
    isPlaying: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    intensityScale: Float = 1.0f,
) {
    if (!enabled) return

    val particles = remember(mode) { VinylParticleField.generate(mode) }
    var timeSec by remember(mode) { mutableFloatStateOf(0f) }

    LaunchedEffect(isPlaying, enabled, mode) {
        if (!isPlaying || !enabled) return@LaunchedEffect
        var lastNs = 0L
        while (true) {
            withFrameNanos { frameNs ->
                if (lastNs != 0L) {
                    val dt = ((frameNs - lastNs) / 1_000_000_000f).coerceIn(0f, 0.08f)
                    timeSec = (timeSec + dt) % 3600f
                }
                lastNs = frameNs
            }
        }
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val densityPx = density

        for (i in particles.indices) {
            val p = particles[i]
            val sample = VinylParticleField.sample(p, timeSec, mode)
            val alpha = (sample.alpha * intensityScale).coerceIn(0f, 0.44f)
            if (alpha <= 0.015f) continue

            val dotColor = if (p.tintMix < 0.25f) {
                Color.White
            } else if (p.tintMix < 0.65f) {
                lerp(primaryColor, accentColor, p.tintMix)
            } else {
                accentColor
            }

            val cx = sample.x * w
            val cy = sample.y * h
            val r = p.radiusDp * densityPx

            // 外围微弱散射光晕 + 中心细尘亮点
            if (r > 1.3f * densityPx) {
                drawCircle(
                    color = dotColor.copy(alpha = alpha * 0.24f),
                    radius = r * 2.4f,
                    center = Offset(cx, cy),
                )
            }
            drawCircle(
                color = dotColor.copy(alpha = alpha),
                radius = r,
                center = Offset(cx, cy),
            )
        }
    }
}
