package com.sonify.player.audio

import androidx.annotation.StringRes
import com.sonify.player.R
import com.sonify.player.data.TrackEntity
import java.util.Locale

/**
 * 音频源压缩方式分类。
 */
enum class AudioCompressionType(@StringRes val labelRes: Int) {
    UNCOMPRESSED_PCM(R.string.audio_compression_uncompressed),
    LOSSLESS_COMPRESSED(R.string.audio_compression_lossless),
    LOSSY_COMPRESSED(R.string.audio_compression_lossy),
    UNKNOWN(R.string.audio_compression_unknown),
}

/**
 * 音频源音质等级标识。
 */
enum class AudioQualityTier(@StringRes val labelRes: Int) {
    HI_RES_LOSSLESS(R.string.audio_quality_tier_hires),
    CD_LOSSLESS(R.string.audio_quality_tier_lossless),
    LOSSY(R.string.audio_quality_tier_lossy),
    UNKNOWN(R.string.audio_compression_unknown),
}

/**
 * ExoPlayer 实时解码输入流快照，用于：
 * 1. 精准区分 M4A 容器内部的 ALAC（无损压缩）与 AAC（有损压缩）；
 * 2. 补齐老版本 Subsonic 服务器未返回的采样率/位深/码率；
 * 3. 在移动网络开启转码时反映真实解码流格式。
 */
data class LiveAudioSourceInfo(
    val mediaId: String,
    val sampleRate: Int = 0,
    val bitDepth: Int = 0,
    val bitrateKbps: Int = 0,
    val channels: Int = 0,
    val sampleMimeType: String? = null,
    val containerMimeType: String? = null,
    val codecs: String? = null,
)

/**
 * 「音频输出与信号链路」弹窗「音频源」区块展示所需的完整结构化音质信息。
 */
data class AudioSourceQualitySpec(
    val codecName: String,
    val compressionType: AudioCompressionType,
    val qualityTier: AudioQualityTier,
    val sampleRateHz: Int,
    val bitDepth: Int,
    val bitrateKbps: Int,
    val channels: Int,
) {
    val isLossy: Boolean
        get() = compressionType == AudioCompressionType.LOSSY_COMPRESSED

    /** 格式化采样率，例如 `44.1 kHz` / `96 kHz` / `192 kHz`；未知返回空串 */
    fun formattedSampleRate(): String = when {
        sampleRateHz <= 0 -> ""
        sampleRateHz % 1000 == 0 -> "${sampleRateHz / 1000} kHz"
        else -> String.format(Locale.US, "%.1f kHz", sampleRateHz / 1000.0)
    }

    /** 格式化位深度（仅无损/无压缩有效，例如 `16-bit` / `24-bit`）；有损或未知返回空串 */
    fun formattedBitDepth(): String = when {
        isLossy -> ""
        bitDepth > 0 -> "${bitDepth}-bit"
        else -> ""
    }

    /** 格式化码率，例如 `861 kbps` / `1,411 kbps`；未知返回空串 */
    fun formattedBitrate(): String = when {
        bitrateKbps <= 0 -> ""
        bitrateKbps >= 1000 -> String.format(Locale.US, "%,d kbps", bitrateKbps)
        else -> "$bitrateKbps kbps"
    }
}

/**
 * 纯 Kotlin 音频源音质解析与合并器（无 Android 框架依赖，可直接运行于 JVM 单元测试）。
 */
object AudioSourceQualityResolver {

    fun resolve(
        track: TrackEntity,
        live: LiveAudioSourceInfo? = null,
    ): AudioSourceQualitySpec {
        val matchingLive = live?.takeIf { it.mediaId == track.path }

        val (codecName, compressionType) = resolveCodecAndCompression(
            trackFormat = track.format,
            liveMime = matchingLive?.sampleMimeType,
            liveContainerMime = matchingLive?.containerMimeType,
            liveCodecs = matchingLive?.codecs,
        )

        // 若实时流为有损转码（与原文件无损属性不同），优先采用实时流参数；否则静态元数据优先、实时流兜底
        val liveOverrodeToLossy = compressionType == AudioCompressionType.LOSSY_COMPRESSED &&
            classifyFormatString(track.format).second != AudioCompressionType.LOSSY_COMPRESSED

        val sampleRate = when {
            liveOverrodeToLossy && (matchingLive?.sampleRate ?: 0) > 0 -> matchingLive!!.sampleRate
            track.sampleRate > 0 -> track.sampleRate
            (matchingLive?.sampleRate ?: 0) > 0 -> matchingLive!!.sampleRate
            else -> 0
        }

        val bitDepth = when {
            compressionType == AudioCompressionType.LOSSY_COMPRESSED -> 0
            track.bitDepth > 0 -> track.bitDepth
            (matchingLive?.bitDepth ?: 0) > 0 -> matchingLive!!.bitDepth
            else -> 0
        }

        val estimatedBitrate = if (track.fileSize > 0L && track.durationMs > 0L) {
            ((track.fileSize * 8L) / track.durationMs).toInt()
        } else {
            0
        }

        val bitrate = when {
            liveOverrodeToLossy && (matchingLive?.bitrateKbps ?: 0) > 0 -> matchingLive!!.bitrateKbps
            track.bitrateKbps > 0 -> track.bitrateKbps
            (matchingLive?.bitrateKbps ?: 0) > 0 -> matchingLive!!.bitrateKbps
            estimatedBitrate > 0 -> estimatedBitrate
            else -> 0
        }

        val channels = when {
            track.channels > 0 -> track.channels
            (matchingLive?.channels ?: 0) > 0 -> matchingLive!!.channels
            else -> 2
        }

        val qualityTier = when (compressionType) {
            AudioCompressionType.UNCOMPRESSED_PCM,
            AudioCompressionType.LOSSLESS_COMPRESSED -> {
                if (sampleRate > 48_000 || bitDepth > 16) {
                    AudioQualityTier.HI_RES_LOSSLESS
                } else {
                    AudioQualityTier.CD_LOSSLESS
                }
            }
            AudioCompressionType.LOSSY_COMPRESSED -> AudioQualityTier.LOSSY
            AudioCompressionType.UNKNOWN -> AudioQualityTier.UNKNOWN
        }

        return AudioSourceQualitySpec(
            codecName = codecName,
            compressionType = compressionType,
            qualityTier = qualityTier,
            sampleRateHz = sampleRate,
            bitDepth = bitDepth,
            bitrateKbps = bitrate,
            channels = channels,
        )
    }

    internal fun resolveCodecAndCompression(
        trackFormat: String,
        liveMime: String?,
        liveContainerMime: String?,
        liveCodecs: String?,
    ): Pair<String, AudioCompressionType> {
        val mime = liveMime?.trim()?.lowercase(Locale.US).orEmpty()
        val container = liveContainerMime?.trim()?.lowercase(Locale.US).orEmpty()
        val codecs = liveCodecs?.trim()?.lowercase(Locale.US).orEmpty()

        // 1. 优先用实时解码 MIME 精准区分容器编码（尤其是 M4A 内的 ALAC vs AAC，以及 Subsonic 实时转码流）
        if (mime.isNotEmpty()) {
            when {
                mime == "audio/alac" || codecs.contains("alac") ->
                    return "ALAC" to AudioCompressionType.LOSSLESS_COMPRESSED
                mime == "audio/flac" ->
                    return "FLAC" to AudioCompressionType.LOSSLESS_COMPRESSED
                mime == "audio/raw" || mime == "audio/wav" || mime == "audio/x-wav" -> {
                    val fmtUpper = trackFormat.trim().uppercase(Locale.US)
                    val label = if (fmtUpper == "AIFF" || fmtUpper == "AIF") "AIFF (PCM)" else "WAV (PCM)"
                    return label to AudioCompressionType.UNCOMPRESSED_PCM
                }
                mime == "audio/mpeg" || mime == "audio/mp3" ->
                    return "MP3" to AudioCompressionType.LOSSY_COMPRESSED
                mime == "audio/mp4a-latm" || mime == "audio/aac" -> {
                    val isM4a = container.contains("mp4") || trackFormat.equals("M4A", ignoreCase = true)
                    return (if (isM4a) "AAC (M4A)" else "AAC") to AudioCompressionType.LOSSY_COMPRESSED
                }
                mime == "audio/opus" ->
                    return "Opus" to AudioCompressionType.LOSSY_COMPRESSED
                mime == "audio/vorbis" ->
                    return "Vorbis (OGG)" to AudioCompressionType.LOSSY_COMPRESSED
            }
        }

        // 2. 回退到 TrackEntity 静态格式字段
        return classifyFormatString(trackFormat)
    }

    internal fun classifyFormatString(format: String): Pair<String, AudioCompressionType> {
        val norm = format.trim().uppercase(Locale.US)
        return when (norm) {
            "FLAC" -> "FLAC" to AudioCompressionType.LOSSLESS_COMPRESSED
            "ALAC" -> "ALAC" to AudioCompressionType.LOSSLESS_COMPRESSED
            "APE" -> "APE" to AudioCompressionType.LOSSLESS_COMPRESSED
            "WV", "WAVPACK" -> "WavPack" to AudioCompressionType.LOSSLESS_COMPRESSED
            "TTA" -> "TTA" to AudioCompressionType.LOSSLESS_COMPRESSED
            "WAV", "WAVE" -> "WAV (PCM)" to AudioCompressionType.UNCOMPRESSED_PCM
            "AIFF", "AIF", "AIFC" -> "AIFF (PCM)" to AudioCompressionType.UNCOMPRESSED_PCM
            "PCM" -> "PCM" to AudioCompressionType.UNCOMPRESSED_PCM
            "MP3" -> "MP3" to AudioCompressionType.LOSSY_COMPRESSED
            "AAC" -> "AAC" to AudioCompressionType.LOSSY_COMPRESSED
            "M4A" -> "AAC (M4A)" to AudioCompressionType.LOSSY_COMPRESSED
            "OGG", "VORBIS" -> "Vorbis (OGG)" to AudioCompressionType.LOSSY_COMPRESSED
            "OPUS" -> "Opus" to AudioCompressionType.LOSSY_COMPRESSED
            "WMA" -> "WMA" to AudioCompressionType.LOSSY_COMPRESSED
            "", "AUDIO" -> "AUDIO" to AudioCompressionType.UNKNOWN
            else -> norm to AudioCompressionType.UNKNOWN
        }
    }
}
