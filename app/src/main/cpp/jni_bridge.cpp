// JNI 桥：把 UAC 能力与无锁 PCM 环形缓冲暴露给 Kotlin
//
// 锁分层架构：
//   - gDeviceLock：仅保护慢速设备控制面（open / close / start / stop / USB Control Transfer）
//   - gPcmSrcLock：仅保护微秒级 gPcmSrc shared_ptr 拷贝与交换，绝不跨越任何 USB I/O
//   → 高频 nativeWritePcm / nativeGetPcmState / nativeFlushPcm 彻底不被 800ms 硬件音量控制阻塞！
#include "pcm_ring_buffer.h"
#include "uac_stream.h"

#include <jni.h>
#include <unistd.h>
#include <memory>
#include <mutex>
#include <string>

extern AudioSource *create_test_tone(double freqHz, int durationSec, double amplitude);

namespace {

std::mutex                              gDeviceLock;
std::mutex                              gPcmSrcLock;

libusb_context                         *gCtx       = nullptr;
libusb_device_handle                   *gHandle    = nullptr;
UacDeviceInfo                           gInfo;
StreamAlt                               gAlt;
uint32_t                                gRate      = 0;
UacStream                               gStream;
AudioSource                            *gToneSrc   = nullptr;
std::shared_ptr<PcmRingBufferSource>    gPcmSrc;
int                                     gWrappedFd = -1;

// 缓存软件音量与硬件音量目标状态：
// 防止新建流 / 切采样率瞬间（尤其 CS43131/ES9281 固件复位 0dB）发生炸耳！
double                                  gSwVolDb   = -45.0;
bool                                    gSwVolMute = false;
double                                  gSwMaxDb   = -24.0;

bool                                    gHwVolValid = false;
double                                  gHwVolDb    = -45.0;
bool                                    gHwVolMute  = false;

jstring to_jstring(JNIEnv *env, const std::string &s) {
    return env->NewStringUTF(s.c_str());
}

std::shared_ptr<PcmRingBufferSource> get_pcm_src() {
    std::lock_guard<std::mutex> lk(gPcmSrcLock);
    return gPcmSrc;
}

void set_pcm_src(std::shared_ptr<PcmRingBufferSource> next) {
    std::lock_guard<std::mutex> lk(gPcmSrcLock);
    gPcmSrc = std::move(next);
}

bool ensure_ctx() {
    if (gCtx) return true;
    struct libusb_init_option opt[1];
    opt[0].option    = LIBUSB_OPTION_NO_DEVICE_DISCOVERY;
    opt[0].value.ival = 1;
    int r = libusb_init_context(&gCtx, opt, 1);
    if (r != 0) {
        LOGE("libusb_init_context 失败: %s", libusb_strerror((libusb_error)r));
        gCtx = nullptr;
        return false;
    }
    LOGI("libusb 初始化完成（NO_DEVICE_DISCOVERY）");
    return true;
}

const char *speed_label(int speed) {
    switch (speed) {
        case LIBUSB_SPEED_LOW:   return "LS";
        case LIBUSB_SPEED_FULL:  return "FS";
        case LIBUSB_SPEED_HIGH:  return "HS";
        case LIBUSB_SPEED_SUPER: return "SS";
        default:                 return "UNK";
    }
}

int urbs_for_buffer_ms(int bufferMs) {
    if (bufferMs <= 120) return UacStream::kMinUrbs;      // 4 URB (~16ms 低延迟)
    if (bufferMs <= 220) return UacStream::kDefaultUrbs;  // 6 URB (~24ms 平衡抗息屏)
    return UacStream::kMaxUrbs;                           // 8 URB (~32ms 高稳定)
}

// 挑选最匹配的 PCM alt setting：
//   1. 严格要求 isPcm == true（彻底拦截 DSD RAW_DATA 等非 PCM alt，防满幅白噪）
//   2. 严格校验 maxPacket 带宽能否容纳目标采样率（先带校验选，实在没有再宽松兜底）
const StreamAlt *pick_alt(uint32_t rate, int preferredChannels = 2, int preferredSubslot = 0) {
    auto selectBest = [&](bool checkBandwidth) -> const StreamAlt * {
        const StreamAlt *best = nullptr;
        int bestScore = -1;
        for (const auto &a : gInfo.alts) {
            if (!a.fmt.isPcm) continue;
            if (!uac_supports_rate(a, rate)) continue;
            if (checkBandwidth && !uac_alt_fits_bandwidth(a, gInfo.speed, rate)) continue;

            int score = 0;
            if ((int)a.fmt.channels == preferredChannels) score += 1000;
            else if (a.fmt.channels >= 2) score += 500;
            else score += (int)a.fmt.channels * 100;

            if (preferredSubslot > 0 && (int)a.fmt.subslotSize == preferredSubslot) {
                score += 200;
            }
            // 优先选带异步 Feedback 端点的 alt（时钟抖动最小）
            if (a.feedbackEpAddr >= 0 && a.syncType == 1) score += 50;
            score += (int)a.fmt.subslotSize * 20;
            score += (int)a.fmt.bitResolution;

            if (!best || score > bestScore) {
                best = &a;
                bestScore = score;
            }
        }
        return best;
    };

    if (const StreamAlt *strict = selectBest(true)) return strict;
    return selectBest(false);
}

// 必须在持有 gDeviceLock 时调用
void stop_and_release() {
    gStream.stop();
    gStream.setSource(nullptr);
    if (gToneSrc) {
        delete gToneSrc;
        gToneSrc = nullptr;
    }
    set_pcm_src(nullptr);
}

// gPcmSrcLock protects the current ticket and fallback. Lock order: device -> PCM.
// Never hold the PCM lock across USB I/O; UI can supersede a pending request.
jlong volumeSession = 0, volumeRequest = 0;
double fallbackDb = -96, fallbackMax = -96;
bool fallbackMute = true;

void apply_gain_locked(bool confirmed) {
    gSwVolDb = confirmed ? 0 : fallbackDb;
    gSwMaxDb = confirmed ? 0 : fallbackMax;
    gSwVolMute = fallbackMute;
    if (gPcmSrc) gPcmSrc->setVolumeDb(gSwVolDb, gSwVolMute, gSwMaxDb);
}

void reset_volume(jlong session) {
    std::lock_guard<std::mutex> lk(gPcmSrcLock);
    volumeSession = session;
    volumeRequest = 0;
    fallbackDb = fallbackMax = -96;
    fallbackMute = true;
    apply_gain_locked(false);
    gHwVolValid = false;
}

// Called under gDeviceLock before starting a new stream.
void relock_hardware_volume_if_needed() {
    if (gHandle && gInfo.hwVol.supported && gHwVolValid &&
        !uac_set_hardware_volume_db(gHandle, &gInfo, gHwVolDb, gHwVolMute)) {
        std::lock_guard<std::mutex> lk(gPcmSrcLock);
        apply_gain_locked(false);
        gHwVolValid = false;
    }
}

}  // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_sonify_player_usb_UsbAudioNative_nativeOpen(JNIEnv *env, jclass, jint fd, jlong session) {
    std::lock_guard<std::mutex> lk(gDeviceLock);

    if (gHandle) {
        stop_and_release();
        uac_release_interfaces(gHandle, gInfo);
        libusb_close(gHandle);
        gHandle = nullptr;
    }
    if (gWrappedFd >= 0) {
        close(gWrappedFd);
        gWrappedFd = -1;
    }
    reset_volume(session);

    if (fd < 0) return to_jstring(env, "ERROR: fd 无效");
    if (!ensure_ctx()) return to_jstring(env, "ERROR: libusb 初始化失败");

    int dupFd = dup(fd);
    if (dupFd < 0) {
        return to_jstring(env, "ERROR: dup(fd) 失败");
    }

    libusb_device_handle *h = nullptr;
    int r = libusb_wrap_sys_device(gCtx, (intptr_t)dupFd, &h);
    if (r != 0 || !h) {
        close(dupFd);
        char buf[160];
        snprintf(buf, sizeof(buf), "ERROR: libusb_wrap_sys_device 失败 (%s)",
                 libusb_strerror((libusb_error)r));
        LOGE("%s", buf);
        return to_jstring(env, buf);
    }

    gHandle    = h;
    gWrappedFd = dupFd;
    gInfo      = UacDeviceInfo{};
    gAlt       = StreamAlt{};
    gRate      = 0;

    std::string err;
    if (!uac_parse_device(h, &gInfo, &err)) {
        libusb_close(gHandle);
        gHandle = nullptr;
        close(dupFd);
        gWrappedFd = -1;
        return to_jstring(env, "ERROR: " + err);
    }

    std::string claimErr;
    if (!uac_claim_interfaces(h, gInfo, &claimErr)) {
        LOGW("libusb claim 未完全成功（%s），继续使用 Java 侧已 detach 接口", claimErr.c_str());
    } else {
        LOGI("libusb 已 claim 全部播放音频接口");
    }

    uac_refresh_rates(h, &gInfo);
    uac_probe_hardware_volume(h, &gInfo);

    bool anyKnown = false;
    for (const auto &a : gInfo.alts) {
        if (a.fmt.isPcm && a.fmt.rateKnown) anyKnown = true;
    }
    if (!anyKnown) uac_diagnose_clock(h, gInfo);

    return to_jstring(env, uac_info_to_json(gInfo));
}

JNIEXPORT jstring JNICALL
Java_com_sonify_player_usb_UsbAudioNative_nativeSupportedRates(JNIEnv *env, jclass) {
    std::lock_guard<std::mutex> lk(gDeviceLock);
    if (!gHandle) return to_jstring(env, "");
    std::string s;
    for (uint32_t r : gInfo.allSampleRates()) {
        if (!s.empty()) s += ",";
        s += std::to_string(r);
    }
    return to_jstring(env, s);
}

JNIEXPORT jboolean JNICALL
Java_com_sonify_player_usb_UsbAudioNative_nativeSetRate(JNIEnv *, jclass, jint rate) {
    std::lock_guard<std::mutex> lk(gDeviceLock);
    if (!gHandle) return JNI_FALSE;

    if (gStream.running()) stop_and_release();

    const StreamAlt *a = pick_alt((uint32_t)rate);
    if (!a) {
        LOGE("没有 PCM alt setting 支持 %d Hz", rate);
        return JNI_FALSE;
    }
    if (!uac_set_alt(gHandle, a->interfaceNumber, a->altSetting)) return JNI_FALSE;
    if (!uac_set_sample_rate(gHandle, gInfo, *a, (uint32_t)rate)) return JNI_FALSE;
    relock_hardware_volume_if_needed();
    gAlt  = *a;
    gRate = (uint32_t)rate;
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_sonify_player_usb_UsbAudioNative_nativePlayTone(JNIEnv *, jclass,
                                                       jdouble freq, jint seconds,
                                                       jint sampleRate,
                                                       jdouble amplitude) {
    std::lock_guard<std::mutex> lk(gDeviceLock);
    if (!gHandle) return JNI_FALSE;

    stop_and_release();

    const StreamAlt *a = pick_alt((uint32_t)sampleRate);
    if (!a) {
        LOGE("没有 PCM alt setting 支持 %d Hz", sampleRate);
        return JNI_FALSE;
    }

    if (!uac_set_alt(gHandle, a->interfaceNumber, a->altSetting)) return JNI_FALSE;
    if (!uac_set_sample_rate(gHandle, gInfo, *a, (uint32_t)sampleRate)) {
        LOGW("SET_CUR 采样率 %d 失败，按自适应时钟继续", sampleRate);
    }
    relock_hardware_volume_if_needed();

    gAlt  = *a;
    gRate = (uint32_t)sampleRate;

    gToneSrc = create_test_tone(freq, seconds, amplitude);
    gStream.setSource(gToneSrc);
    gStream.setFeedbackControlEnabled(true);

    if (!gStream.start(gCtx, gHandle, *a, (uint32_t)sampleRate, a->fmt.subslotSize,
                       UacStream::kDefaultUrbs)) {
        delete gToneSrc;
        gToneSrc = nullptr;
        gStream.setSource(nullptr);
        return JNI_FALSE;
    }
    return JNI_TRUE;
}

// ---------------------------------------------------------------------------
// M2/M3 真实 PCM 流接口（含按需兜底重采样、零窗口护耳重锁与动态多 URB）
// ---------------------------------------------------------------------------

JNIEXPORT jboolean JNICALL
Java_com_sonify_player_usb_UsbAudioNative_nativeStartPcmStream(
        JNIEnv *, jclass,
        jint sampleRate,
        jint inputSampleRate,
        jint channels,
        jint preferredSubslot,
        jint bufferMs,
        jboolean fadeEnabled,
        jboolean feedbackEnabled,
        jboolean resetAlt) {
    std::lock_guard<std::mutex> lk(gDeviceLock);
    if (!gHandle) {
        LOGE("nativeStartPcmStream: 设备未打开");
        return JNI_FALSE;
    }

    stop_and_release();

    uint32_t reqRate = (uint32_t)sampleRate;
    const StreamAlt *a = pick_alt(reqRate, channels, preferredSubslot);
    if (!a) {
        uint32_t nearest = uac_nearest_rate(gInfo, reqRate);
        LOGW("设备不直接支持 %u Hz，回退到最近可用采样率 %u Hz（启用高精度重采样防变调）",
             reqRate, nearest);
        reqRate = nearest;
        a = pick_alt(reqRate, channels, preferredSubslot);
        if (!a) {
            LOGE("找不到可用的 PCM alt setting");
            return JNI_FALSE;
        }
    }

    if (resetAlt == JNI_TRUE) {
        uac_set_alt(gHandle, a->interfaceNumber, 0);
    }
    if (!uac_set_alt(gHandle, a->interfaceNumber, a->altSetting)) return JNI_FALSE;

    if (!uac_set_sample_rate(gHandle, gInfo, *a, reqRate)) {
        LOGW("SET_CUR 采样率 %u 失败，按自适应时钟继续", reqRate);
    }

    // ★ 零窗口防爆音/防炸耳：在首个 URB 提交之前立刻重锁硬件音量与静音状态
    relock_hardware_volume_if_needed();

    gAlt  = *a;
    gRate = reqRate;

    const uint32_t srcRate = (inputSampleRate > 0) ? (uint32_t)inputSampleRate : (uint32_t)sampleRate;
    auto pcm = std::make_shared<PcmRingBufferSource>(bufferMs, fadeEnabled == JNI_TRUE, srcRate);
    {
        std::lock_guard<std::mutex> slk(gPcmSrcLock);
        pcm->setVolumeDb(gSwVolDb, gSwVolMute, gSwMaxDb);
        gPcmSrc = pcm;
    }

    gStream.setSource(pcm.get());
    gStream.setFeedbackControlEnabled(feedbackEnabled == JNI_TRUE);

    const int desiredUrbs = urbs_for_buffer_ms(bufferMs);
    if (!gStream.start(gCtx, gHandle, *a, reqRate, a->fmt.subslotSize, desiredUrbs)) {
        gStream.setSource(nullptr);
        set_pcm_src(nullptr);
        return JNI_FALSE;
    }
    return JNI_TRUE;
}

// 高频零拷贝写入：仅持纳秒级 gPcmSrcLock，彻底不被慢速 USB 控制传输阻塞
JNIEXPORT jint JNICALL
Java_com_sonify_player_usb_UsbAudioNative_nativeWritePcm(
        JNIEnv *env, jclass,
        jobject directBuffer,
        jint offset,
        jint length,
        jint pcmEncoding,
        jint srcChannels) {
    if (!directBuffer || length <= 0 || offset < 0) return 0;

    auto src = get_pcm_src();
    if (!src) return 0;

    auto *base = static_cast<const uint8_t *>(env->GetDirectBufferAddress(directBuffer));
    jlong cap  = env->GetDirectBufferCapacity(directBuffer);
    if (!base || (jlong)offset + (jlong)length > cap) return 0;

    size_t consumed = src->write(base + offset, (size_t)length, pcmEncoding, srcChannels);
    return (jint)consumed;
}

JNIEXPORT void JNICALL
Java_com_sonify_player_usb_UsbAudioNative_nativeFlushPcm(JNIEnv *, jclass) {
    auto src = get_pcm_src();
    if (src) src->flush();
}

JNIEXPORT void JNICALL
Java_com_sonify_player_usb_UsbAudioNative_nativeSetPaused(JNIEnv *, jclass, jboolean paused) {
    auto src = get_pcm_src();
    if (src) src->setPaused(paused == JNI_TRUE);
}

JNIEXPORT void JNICALL
Java_com_sonify_player_usb_UsbAudioNative_nativeSetVolume(JNIEnv *, jclass, jfloat volume) {
    auto src = get_pcm_src();
    if (src) src->setVolume(volume);
}

JNIEXPORT jboolean JNICALL
Java_com_sonify_player_usb_UsbAudioNative_nativeHasHardwareVolume(JNIEnv *, jclass) {
    std::lock_guard<std::mutex> lk(gDeviceLock);
    return (gHandle && gInfo.hwVol.supported) ? JNI_TRUE : JNI_FALSE;
}

// 返回 [minDb, maxDb, curDb]
JNIEXPORT jboolean JNICALL
Java_com_sonify_player_usb_UsbAudioNative_nativeGetHardwareVolumeRange(JNIEnv *env, jclass,
                                                                     jfloatArray outArr) {
    std::lock_guard<std::mutex> lk(gDeviceLock);
    if (!gHandle || !gInfo.hwVol.supported || !outArr || env->GetArrayLength(outArr) < 3) {
        return JNI_FALSE;
    }
    jfloat vals[3] = {
        (jfloat)gInfo.hwVol.minDb(),
        (jfloat)gInfo.hwVol.maxDb(),
        (jfloat)gInfo.hwVol.curDb(),
    };
    env->SetFloatArrayRegion(outArr, 0, 3, vals);
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_sonify_player_usb_UsbAudioNative_nativeSetHardwareVolumeDb(JNIEnv *, jclass,
        jlong session, jlong request, jfloat db, jboolean mute, jboolean autoMode) {
    std::lock_guard<std::mutex> device(gDeviceLock);
    if (!gHandle || !gInfo.hwVol.supported) return JNI_FALSE;
    {
        std::lock_guard<std::mutex> pcm(gPcmSrcLock);
        if (!session || session != volumeSession || request != volumeRequest) return JNI_FALSE;
    }
    gHwVolValid = false;
    if (!uac_set_hardware_volume_db(gHandle, &gInfo, db, mute)) return JNI_FALSE;
    std::lock_guard<std::mutex> pcm(gPcmSrcLock);
    if (session != volumeSession || request != volumeRequest) return JNI_FALSE;
    gHwVolDb = db;
    gHwVolMute = mute;
    gHwVolValid = true;
    if (autoMode) apply_gain_locked(true);
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_sonify_player_usb_UsbAudioNative_nativeSetSoftwareVolumeDb(JNIEnv *, jclass,
        jlong session, jlong request, jfloat db, jboolean mute, jfloat maxDb) {
    std::lock_guard<std::mutex> pcm(gPcmSrcLock);
    if (!session || session != volumeSession || request <= volumeRequest) return;
    volumeRequest = request;
    fallbackDb = db;
    fallbackMax = maxDb;
    fallbackMute = mute;
    apply_gain_locked(false);
}

JNIEXPORT void JNICALL
Java_com_sonify_player_usb_UsbAudioNative_nativeSetEos(JNIEnv *, jclass) {
    auto src = get_pcm_src();
    if (src) src->setEos();
}

// 批量返回 6 个状态数值（零 gDeviceLock、零字符串 GC）：
//   [0] consumedFrames  [1] bufferedFrames  [2] ringUnderruns
//   [3] inFlightFrames  [4] isRunning(0/1)  [5] isDrained(0/1)
JNIEXPORT jboolean JNICALL
Java_com_sonify_player_usb_UsbAudioNative_nativeGetPcmState(JNIEnv *env, jclass, jlongArray outArr) {
    if (!outArr || env->GetArrayLength(outArr) < 6) return JNI_FALSE;

    auto src = get_pcm_src();
    if (!src) return JNI_FALSE;

    jlong vals[6];
    vals[0] = (jlong)src->consumedFrames();
    vals[1] = (jlong)src->bufferedFrames();
    vals[2] = (jlong)src->ringUnderruns();
    vals[3] = (jlong)gStream.inFlightFrames();
    vals[4] = gStream.running() ? 1L : 0L;
    vals[5] = src->isDrained() ? 1L : 0L;
    env->SetLongArrayRegion(outArr, 0, 6, vals);
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_sonify_player_usb_UsbAudioNative_nativeStop(JNIEnv *, jclass) {
    std::lock_guard<std::mutex> lk(gDeviceLock);
    stop_and_release();
}

JNIEXPORT void JNICALL
Java_com_sonify_player_usb_UsbAudioNative_nativeClose(JNIEnv *, jclass) {
    std::lock_guard<std::mutex> lk(gDeviceLock);
    stop_and_release();
    if (gHandle) {
        uac_release_interfaces(gHandle, gInfo);
        libusb_close(gHandle);
        gHandle = nullptr;
    }
    if (gWrappedFd >= 0) {
        close(gWrappedFd);
        gWrappedFd = -1;
    }
    gAlt = StreamAlt{};
    gRate = 0;
    reset_volume(0);
    LOGI("设备已关闭");
}

JNIEXPORT jstring JNICALL
Java_com_sonify_player_usb_UsbAudioNative_nativeStats(JNIEnv *env, jclass) {
    std::lock_guard<std::mutex> lk(gDeviceLock);
    auto pcm = get_pcm_src();

    const char *mode = "idle";
    uint64_t ringUnderruns = 0;
    double bufferFillMs = 0.0;
    bool resampled = false;
    uint32_t inputRate = gRate;
    if (pcm) {
        mode = "pcm";
        ringUnderruns = pcm->ringUnderruns();
        bufferFillMs  = pcm->bufferedMs();
        resampled     = pcm->isResampling();
        if (pcm->inputSampleRate() > 0) inputRate = pcm->inputSampleRate();
    } else if (gToneSrc) {
        mode = "tone";
    }

    double swVolDb = 0.0;
    {
        std::lock_guard<std::mutex> slk(gPcmSrcLock);
        swVolDb = gSwVolDb;
    }

    char buf[896];
    snprintf(buf, sizeof(buf),
             "{\"running\":%s,\"mode\":\"%s\",\"underruns\":%llu,\"ringUnderruns\":%llu,"
             "\"isoPacketErrors\":%llu,\"bufferFillMs\":%.1f,\"rate\":%u,\"inputRate\":%u,"
             "\"resampled\":%s,\"effectiveRate\":%.1f,"
             "\"bits\":%u,\"subslot\":%u,\"channels\":%u,"
             "\"ep\":%d,\"feedbackEp\":%d,\"syncType\":%d,\"fbMode\":\"%s\","
             "\"fbRaw\":%u,\"fbRate\":%.1f,\"numUrbs\":%d,\"usbSpeed\":\"%s\","
             "\"clockSourceId\":%d,\"hasHwVol\":%s,\"hasHwMute\":%s,"
             "\"hwVolDb\":%.2f,\"swVolDb\":%.2f,\"buildTime\":\"%s %s\"}",
             gStream.running() ? "true" : "false",
             mode,
             (unsigned long long)gStream.underruns(),
             (unsigned long long)ringUnderruns,
             (unsigned long long)gStream.isoPacketErrors(),
             bufferFillMs,
             gRate,
             inputRate,
             resampled ? "true" : "false",
             gStream.effectiveRate(),
             gAlt.fmt.bitResolution,
             gAlt.fmt.subslotSize,
             gAlt.fmt.channels,
             gAlt.dataEpAddr,
             gAlt.feedbackEpAddr,
             gAlt.syncType,
             gStream.feedbackModeTag(),
             gStream.feedbackRaw(),
             gStream.feedbackRate(),
             gStream.numUrbs(),
             speed_label(gInfo.speed),
             gAlt.clockSourceId >= 0 ? gAlt.clockSourceId : gInfo.clockSourceId,
             (gHandle && gInfo.hwVol.supported) ? "true" : "false",
             (gHandle && gInfo.hwVol.hasMute) ? "true" : "false",
             gInfo.hwVol.curDb(),
             swVolDb,
             __DATE__, __TIME__);
    return to_jstring(env, buf);
}

JNIEXPORT jint JNI_OnLoad(JavaVM *, void *) {
    LOGI("libhifiaudio 已加载（构建于 %s %s）", __DATE__, __TIME__);
    return JNI_VERSION_1_6;
}

}  // extern "C"
