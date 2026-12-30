package com.sonify.player.usb

import org.json.JSONObject
import java.nio.ByteBuffer

data class UacStats(
    val running: Boolean = false,
    val mode: String = "idle",
    val underruns: Long = 0L,
    val ringUnderruns: Long = 0L,
    val isoPacketErrors: Long = 0L,
    val bufferFillMs: Double = 0.0,
    val rate: Int = 0,
    val inputRate: Int = 0,
    val resampled: Boolean = false,
    val effectiveRate: Double = 0.0,
    val bits: Int = 0,
    val subslot: Int = 0,
    val channels: Int = 0,
    val ep: Int = -1,
    val feedbackEp: Int = -1,
    val syncType: Int = 0,
    val fbMode: String = "none",
    val fbRaw: Long = 0L,
    val fbRate: Double = 0.0,
    val numUrbs: Int = 0,
    val usbSpeed: String = "",
    val clockSourceId: Int = -1,
    val hasHwVol: Boolean = false,
    val hasHwMute: Boolean = false,
    val hwVolDb: Double = 0.0,
    val swVolDb: Double = 0.0,
    val buildTime: String = "",
    val rawJson: String = "",
)

/**
 * JNI 桥：对应 cpp/jni_bridge.cpp。
 *
 * 生命周期约定：
 *   nativeOpen(fd) 之后必须保留 UsbDeviceConnection 引用，直到 nativeClose()。
 */
object UsbAudioNative {

    // 与 cpp/pcm_ring_buffer.h 中的 PcmEncoding 枚举严格对应
    const val PCM_ENC_16BIT = 1
    const val PCM_ENC_24BIT = 2
    const val PCM_ENC_32BIT = 3
    const val PCM_ENC_FLOAT = 4
    const val PCM_ENC_24BIT_BE = 5
    const val PCM_ENC_32BIT_BE = 6

    init {
        System.loadLibrary("hifiaudio")
    }

    @JvmStatic
    external fun nativeOpen(fd: Int, session: Long): String

    @JvmStatic
    external fun nativeSupportedRates(): String

    @JvmStatic
    external fun nativeSetRate(rate: Int): Boolean

    @JvmStatic
    external fun nativePlayTone(
        freq: Double,
        seconds: Int,
        sampleRate: Int,
        amplitude: Double,
    ): Boolean

    // ---- M2 PCM 流接口 ----

    @JvmStatic
    external fun nativeStartPcmStream(
        sampleRate: Int,
        inputSampleRate: Int,
        channels: Int,
        preferredSubslot: Int,
        bufferMs: Int,
        fadeEnabled: Boolean,
        feedbackEnabled: Boolean,
        resetAlt: Boolean,
    ): Boolean

    @JvmStatic
    external fun nativeWritePcm(
        directBuffer: ByteBuffer,
        offset: Int,
        length: Int,
        pcmEncoding: Int,
        srcChannels: Int,
    ): Int

    @JvmStatic
    external fun nativeFlushPcm()

    @JvmStatic
    external fun nativeSetPaused(paused: Boolean)

    @JvmStatic
    external fun nativeSetVolume(volume: Float)

    @JvmStatic
    external fun nativeHasHardwareVolume(): Boolean

    /** outDb 长度至少 3：[minDb, maxDb, curDb] */
    @JvmStatic
    external fun nativeGetHardwareVolumeRange(outDb: FloatArray): Boolean

    @JvmStatic
    external fun nativeSetHardwareVolumeDb(session: Long, request: Long, db: Float, mute: Boolean, auto: Boolean): Boolean

    @JvmStatic
    external fun nativeSetSoftwareVolumeDb(session: Long, request: Long, db: Float, mute: Boolean, maxDb: Float)

    @JvmStatic
    external fun nativeSetEos()

    /**
     * outArr 至少长度 6：
     *   [0] consumedFrames, [1] bufferedFrames, [2] ringUnderruns,
     *   [3] inFlightFrames, [4] isRunning(0/1), [5] isDrained(0/1)
     */
    @JvmStatic
    external fun nativeGetPcmState(outArr: LongArray): Boolean

    @JvmStatic
    external fun nativeStop()

    @JvmStatic
    external fun nativeClose()

    @JvmStatic
    external fun nativeStats(): String

    fun parseStats(json: String): UacStats = try {
        val o = JSONObject(json)
        UacStats(
            running = o.optBoolean("running", false),
            mode = o.optString("mode", "idle"),
            underruns = o.optLong("underruns", 0L),
            ringUnderruns = o.optLong("ringUnderruns", 0L),
            isoPacketErrors = o.optLong("isoPacketErrors", 0L),
            bufferFillMs = o.optDouble("bufferFillMs", 0.0),
            rate = o.optInt("rate", 0),
            inputRate = o.optInt("inputRate", 0),
            resampled = o.optBoolean("resampled", false),
            effectiveRate = o.optDouble("effectiveRate", 0.0),
            bits = o.optInt("bits", 0),
            subslot = o.optInt("subslot", 0),
            channels = o.optInt("channels", 0),
            ep = o.optInt("ep", -1),
            feedbackEp = o.optInt("feedbackEp", -1),
            syncType = o.optInt("syncType", 0),
            fbMode = o.optString("fbMode", "none"),
            fbRaw = o.optLong("fbRaw", 0L),
            fbRate = o.optDouble("fbRate", 0.0),
            numUrbs = o.optInt("numUrbs", 0),
            usbSpeed = o.optString("usbSpeed", ""),
            clockSourceId = o.optInt("clockSourceId", -1),
            hasHwVol = o.optBoolean("hasHwVol", false),
            hasHwMute = o.optBoolean("hasHwMute", false),
            hwVolDb = o.optDouble("hwVolDb", 0.0),
            swVolDb = o.optDouble("swVolDb", 0.0),
            buildTime = o.optString("buildTime", ""),
            rawJson = json,
        )
    } catch (_: Throwable) {
        UacStats(rawJson = json)
    }
}
