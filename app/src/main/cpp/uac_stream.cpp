#include "uac_stream.h"

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstring>

#ifndef UAC_HOST_TEST
#include <pthread.h>
#include <sys/resource.h>
#include <sys/time.h>
#endif

// ---------------------------------------------------------------------------
// 纯函数：采样率辅助 & Feedback 定点解码（含 10.14 / 16.16 / 2x-8x 移位自校准）
// ---------------------------------------------------------------------------

bool uac_supports_rate(const StreamAlt &alt, uint32_t rate) {
    if (!alt.fmt.isPcm) return false;
    if (alt.fmt.continuous) return rate >= alt.fmt.minRate && rate <= alt.fmt.maxRate;
    if (alt.fmt.sampleRates.empty()) return true;   // 未知，交给 SET_CUR 去试
    return std::find(alt.fmt.sampleRates.begin(), alt.fmt.sampleRates.end(), rate) !=
           alt.fmt.sampleRates.end();
}

uint32_t uac_nearest_rate(const UacDeviceInfo &info, uint32_t rate) {
    uint32_t best = 0;
    uint32_t bestDiff = UINT32_MAX;
    for (const auto &a : info.alts) {
        if (!a.fmt.isPcm) continue;
        for (uint32_t r : a.fmt.sampleRates) {
            if (!uac_alt_fits_bandwidth(a, info.speed, r)) continue;
            uint32_t d = (r > rate) ? (r - rate) : (rate - r);
            if (d < bestDiff) { bestDiff = d; best = r; }
        }
        if (a.fmt.continuous && rate >= a.fmt.minRate && rate <= a.fmt.maxRate &&
            uac_alt_fits_bandwidth(a, info.speed, rate)) {
            return rate;
        }
    }
    return best ? best : rate;
}

bool uac_decode_feedback_rate(const uint8_t *buf, int actualLen, int speed,
                              uint32_t targetRate, int *shiftInOut,
                              uint32_t *outRaw, double *outRateHz,
                              const char **outModeTag) {
    if (!buf || actualLen < 3 || targetRate == 0) return false;

    const bool isHighSpeed = (speed == LIBUSB_SPEED_HIGH || speed == LIBUSB_SPEED_SUPER);
    uint32_t raw = 0;
    double baseSr = 0.0;
    bool is1616 = false;

    if (actualLen >= 4 && isHighSpeed) {
        // UAC2 High-Speed 标准：4 字节 16.16 无符号定点，单位始终是 samples / microframe (8000 Hz)
        raw = (uint32_t)buf[0] | ((uint32_t)buf[1] << 8) |
              ((uint32_t)buf[2] << 16) | ((uint32_t)buf[3] << 24);
        baseSr = ((double)raw / 65536.0) * 8000.0;
        is1616 = true;
    } else if (actualLen == 3) {
        // UAC1 / Full-Speed 标准：3 字节 10.14 无符号定点，单位 samples / frame (1000 Hz)
        raw = (uint32_t)buf[0] | ((uint32_t)buf[1] << 8) | ((uint32_t)buf[2] << 16);
        baseSr = ((double)raw / 16384.0) * 1000.0;
        is1616 = false;
    } else {
        // Full-Speed 偶见发 4 字节（兼容 16.16 per-ms 或高字节补 0 的 10.14）
        raw = (uint32_t)buf[0] | ((uint32_t)buf[1] << 8) |
              ((uint32_t)buf[2] << 16) | ((uint32_t)buf[3] << 24);
        baseSr = ((double)raw / 65536.0) * 1000.0;
        is1616 = true;
    }

    if (raw == 0 || baseSr <= 0.0) return false;

    const double lo = (double)targetRate * 0.98;
    const double hi = (double)targetRate * 1.02;

    int curShift = shiftInOut ? *shiftInOut : 0;
    auto applyShift = [](double v, int s) -> double {
        if (s > 0) return v * (double)(1 << s);
        if (s < 0) return v / (double)(1 << (-s));
        return v;
    };

    double candidate = applyShift(baseSr, curShift);
    if (candidate >= lo && candidate <= hi) {
        if (outRaw)    *outRaw    = raw;
        if (outRateHz) *outRateHz = candidate;
        if (outModeTag) {
            if (is1616) *outModeTag = (curShift == 0) ? "16.16" : "16.16-shift";
            else        *outModeTag = (curShift == 0) ? "10.14" : "10.14-shift";
        }
        return true;
    }

    // Linux sound/usb 同款 2 的幂次移位自校准（兼容非标 10.14/16.16 偏移或 per-ms 固件）
    static const int kShifts[] = {0, -1, 1, -2, 2, -3, 3};
    const double tightLo = (double)targetRate * 0.985;
    const double tightHi = (double)targetRate * 1.015;
    for (int s : kShifts) {
        double v = applyShift(baseSr, s);
        if (v >= tightLo && v <= tightHi) {
            if (shiftInOut) *shiftInOut = s;
            if (outRaw)     *outRaw     = raw;
            if (outRateHz)  *outRateHz  = v;
            if (outModeTag) {
                if (is1616) *outModeTag = (s == 0) ? "16.16" : "16.16-shift";
                else        *outModeTag = (s == 0) ? "10.14" : "10.14-shift";
            }
            return true;
        }
    }

    return false;
}

#ifndef UAC_HOST_TEST
// ---------------------------------------------------------------------------
// 采样率协商（UAC2 Clock Selector + Clock Source / UAC1 标准端点控制）
// ---------------------------------------------------------------------------

bool uac_set_sample_rate(libusb_device_handle *h, const UacDeviceInfo &info,
                         const StreamAlt &alt, uint32_t rate) {
    if (info.uacVersion >= 2) {
        int clockId = -1;
        int selectorId = -1;
        int selectorPin = -1;
        if (!uac_pick_clock_for_rate(info, alt, rate, &clockId, &selectorId, &selectorPin) ||
            clockId < 0) {
            LOGE("UAC2 设备没有可用 Clock Source，无法设置采样率 %u", rate);
            return false;
        }

        const int mode = (info.clockIndexMode >= 0) ? info.clockIndexMode : 1;

        // 若该音频流通过 Clock Selector 供电（如双晶振 44.1k/48k DAC），先切到对应 pin
        if (selectorId >= 0 && selectorPin >= 1) {
            uint8_t pinByte = (uint8_t)(selectorPin & 0xFF);
            uint16_t selIdx = uac_make_entity_windex(selectorId, info.acInterface, mode);
            int rs = libusb_control_transfer(
                    h, 0x21, UAC2_CS_CUR,
                    (uint16_t)(UAC2_CX_SELECTOR_CONTROL << 8),
                    selIdx, &pinByte, 1, 1000);
            if (rs >= 0) {
                LOGI("UAC2 Clock Selector[%d] 已切至 pin %d → Clock[%d]",
                     selectorId, selectorPin, clockId);
            } else {
                LOGW("UAC2 Clock Selector[%d] 切 pin %d 失败 (%s)，继续尝试直接设时钟",
                     selectorId, selectorPin, libusb_strerror((libusb_error)rs));
            }
        }

        uint8_t data[4] = {
                (uint8_t)(rate & 0xFF),
                (uint8_t)((rate >> 8) & 0xFF),
                (uint8_t)((rate >> 16) & 0xFF),
                (uint8_t)((rate >> 24) & 0xFF),
        };
        const uint16_t wIdx = uac_make_entity_windex(clockId, info.acInterface, mode);
        int r = libusb_control_transfer(
                h, 0x21, UAC2_CS_CUR,
                (uint16_t)(UAC2_SAM_FREQ_CONTROL << 8),
                wIdx, data, sizeof(data), 2000);
        if (r < 0) {
            LOGE("UAC2 SET_CUR 采样率 %u 失败 (clock=%d, wIdx=0x%04x): %s",
                 rate, clockId, wIdx, libusb_strerror((libusb_error)r));
            return false;
        }
        LOGI("UAC2 采样率已设为 %u Hz (clock %d, wIdx=0x%04x)", rate, clockId, wIdx);
        return true;
    }

    // UAC1：如果端点声明不支持频率控制且仅单采样率匹配，直接跳过 SET_CUR 避免 STALL
    if (!alt.fmt.supportsSamplingFreqControl &&
        alt.fmt.sampleRates.size() == 1 && alt.fmt.sampleRates[0] == rate) {
        LOGI("UAC1 单采样率固定端点 (%u Hz)，跳过 SET_CUR", rate);
        return true;
    }

    // UAC1 规范：bmRequestType=0x22 (Recipient=Endpoint) 时，wIndex 仅放 Endpoint Address（高字节必须为 0）
    uint8_t data[3] = {
            (uint8_t)(rate & 0xFF),
            (uint8_t)((rate >> 8) & 0xFF),
            (uint8_t)((rate >> 16) & 0xFF),
    };
    const uint16_t epIdx = (uint16_t)(alt.dataEpAddr & 0xFF);
    int r = libusb_control_transfer(
            h,
            0x22,
            UAC1_SET_CUR,
            (uint16_t)(UAC1_SAMPLING_FREQ_CONTROL << 8),
            epIdx,
            data, sizeof(data), 2000);
    if (r < 0) {
        LOGE("UAC1 SET_CUR 采样率 %u 失败 (ep=0x%02X): %s",
             rate, epIdx, libusb_strerror((libusb_error)r));
        return false;
    }
    LOGI("UAC1 采样率已设为 %u Hz (ep=0x%02X)", rate, epIdx);
    return true;
}

bool uac_set_alt(libusb_device_handle *h, int interfaceNumber, int altSetting) {
    int r = libusb_set_interface_alt_setting(h, interfaceNumber, altSetting);
    if (r != 0) {
        LOGE("set_interface_alt_setting(if=%d, alt=%d) 失败: %s",
             interfaceNumber, altSetting, libusb_strerror((libusb_error)r));
        return false;
    }
    LOGI("已切到 if=%d alt=%d", interfaceNumber, altSetting);
    return true;
}

// ---------------------------------------------------------------------------
// UacStream
// ---------------------------------------------------------------------------

UacStream::~UacStream() { stop(); }

bool UacStream::start(libusb_context *ctx, libusb_device_handle *handle, const StreamAlt &alt,
                      uint32_t sampleRate, int subslotBytes, int desiredUrbs) {
    if (running_.load(std::memory_order_acquire) || eventThread_.joinable()) {
        LOGW("流已在运行，先 stop");
        stop();
    }
    if (alt.dataEpAddr < 0 || alt.dataEpMaxPacket <= 0) {
        LOGE("alt setting 无效（没有数据端点）");
        return false;
    }

    handle_     = handle;
    ctx_        = ctx;
    alt_        = alt;
    speed_      = libusb_get_device_speed(libusb_get_device(handle));
    subslot_    = subslotBytes;
    frameBytes_ = (int)alt.fmt.channels * subslotBytes;
    if (frameBytes_ <= 0) frameBytes_ = 6;

    const int intervalUs = uac_interval_us(speed_, alt.dataEpInterval);
    // 每个 URB 装约 4ms（Full-Speed 约 5ms），URB 数按缓冲档位动态 4 / 6 / 8 个（16 / 24 / 32 ms）
    const int targetUrbUs = (speed_ == LIBUSB_SPEED_FULL || speed_ == LIBUSB_SPEED_LOW) ? 5000 : 4000;
    int pkts = targetUrbUs / intervalUs;
    if (pkts < 2)  pkts = 2;
    if (pkts > 64) pkts = 64;

    int nUrbs = std::clamp(desiredUrbs, kMinUrbs, kMaxUrbs);

    rate_.store(sampleRate, std::memory_order_relaxed);
    intervalUs_.store(intervalUs, std::memory_order_relaxed);
    packetsPerUrb_.store(pkts, std::memory_order_relaxed);
    numUrbs_.store(nUrbs, std::memory_order_relaxed);

    fracAcc_ = 0.0;
    fbShift_ = 0;
    underruns_.store(0, std::memory_order_relaxed);
    isoPacketErrors_.store(0, std::memory_order_relaxed);
    bytesSent_.store(0, std::memory_order_relaxed);
    samplesSent_.store(0, std::memory_order_relaxed);
    feedbackRaw_.store(0, std::memory_order_relaxed);
    feedbackRate_.store(0.0, std::memory_order_relaxed);
    feedbackCount_.store(0, std::memory_order_relaxed);
    effectiveRate_.store((double)sampleRate, std::memory_order_relaxed);
    feedbackModeTag_.store(alt.feedbackEpAddr >= 0 ? "wait" : "none", std::memory_order_relaxed);

    dataInFlight_.store(0, std::memory_order_relaxed);
    fbInFlight_.store(0, std::memory_order_relaxed);
    for (int i = 0; i < kMaxUrbs; i++) {
        xfer_[i] = nullptr;
        xferActive_[i].store(false, std::memory_order_relaxed);
    }
    for (int i = 0; i < kNumFeedbackUrbs; i++) {
        fbXfer_[i] = nullptr;
        fbActive_[i].store(false, std::memory_order_relaxed);
    }

    running_.store(true, std::memory_order_release);

    const int bufLen = pkts * alt.dataEpMaxPacket;
    for (int i = 0; i < nUrbs; i++) {
        buffer_[i].assign((size_t)bufLen, 0);
        xfer_[i] = libusb_alloc_transfer(pkts);
        if (!xfer_[i]) {
            LOGE("alloc_transfer(%d) 失败", i);
            running_.store(false, std::memory_order_release);
            stop();
            return false;
        }
        libusb_fill_iso_transfer(xfer_[i], handle_, (unsigned char)alt.dataEpAddr,
                                 buffer_[i].data(), bufLen, pkts,
                                 &UacStream::onTransfer, this, 1000);
        libusb_set_iso_packet_lengths(xfer_[i], (unsigned int)alt.dataEpMaxPacket);
    }

    if (source_) source_->onFormat(sampleRate, alt.fmt.channels, subslot_);

    // 填满所有 URB 后再提交，避免起播欠载
    for (int i = 0; i < nUrbs; i++) {
        fillTransfer(xfer_[i]);
        xferActive_[i].store(true, std::memory_order_release);
        dataInFlight_.fetch_add(1, std::memory_order_acq_rel);
        int r = libusb_submit_transfer(xfer_[i]);
        if (r != 0) {
            xferActive_[i].store(false, std::memory_order_release);
            dataInFlight_.fetch_sub(1, std::memory_order_acq_rel);
            LOGE("首个 URB[%d] 提交失败: %s", i, libusb_strerror((libusb_error)r));
            running_.store(false, std::memory_order_release);
            // 启动事件线程来收割前面已提交的 URB，再 stop 干净释放
            if (dataInFlight_.load(std::memory_order_acquire) > 0) {
                eventThread_ = std::thread(&UacStream::eventLoop, this);
            }
            stop();
            return false;
        }
    }

    // 启动双 Feedback 监听，随后拉起唯一 libusb 事件线程
    startFeedback();
    eventThread_ = std::thread(&UacStream::eventLoop, this);

    LOGI("iso 流已启动: %u Hz / %d bit / %d ch, ep=0x%02X, 每包 %dus, "
         "%d URB x %d 包 (%.1fms 总在飞), 每包约 %.3f 采样",
         sampleRate, subslot_ * 8, alt.fmt.channels, alt.dataEpAddr, intervalUs,
         nUrbs, pkts, (double)nUrbs * pkts * intervalUs / 1000.0,
         (double)sampleRate * intervalUs / 1000000.0);
    return true;
}

void UacStream::fillTransfer(libusb_transfer *t) {
    int off = 0;
    uint64_t frames = 0;
    const uint32_t nominalRate = rate_.load(std::memory_order_relaxed);
    const int intervalUs = intervalUs_.load(std::memory_order_relaxed);

    double targetRate = (double)nominalRate;
    if (feedbackControlEnabled_.load(std::memory_order_relaxed) &&
        feedbackCount_.load(std::memory_order_relaxed) > 0) {
        double er = effectiveRate_.load(std::memory_order_relaxed);
        if (er > 0.0) targetRate = er;
    }

    // 严格按 frameBytes_ 整帧对齐的最大包长，绝不截断半个样本破坏左右声道对齐
    const int maxAlignedLen = (alt_.dataEpMaxPacket / frameBytes_) * frameBytes_;

    for (int i = 0; i < t->num_iso_packets; i++) {
        fracAcc_ += targetRate * (double)intervalUs / 1000000.0;
        int ns = (int)fracAcc_;
        fracAcc_ -= ns;

        int len = ns * frameBytes_;
        if (len > maxAlignedLen) {
            len = maxAlignedLen;
        }
        t->iso_packet_desc[i].length = (unsigned int)len;
        t->iso_packet_desc[i].actual_length = 0;

        if (source_ && len > 0) {
            uint8_t *dst = t->buffer + off;
            size_t got = source_->read(dst, (size_t)len);
            if (got < (size_t)len) {
                std::memset(dst + got, 0, (size_t)len - got);
            }
        } else if (len > 0) {
            std::memset(t->buffer + off, 0, (size_t)len);
        }
        off += len;

        if (frameBytes_ > 0 && len > 0) frames += (uint64_t)(len / frameBytes_);
    }

    samplesSent_.fetch_add(frames, std::memory_order_relaxed);
    bytesSent_.fetch_add((uint64_t)off, std::memory_order_relaxed);
    t->length = off;
}

void UacStream::handleComplete(libusb_transfer *t) {
    auto markInactive = [&]() {
        int n = numUrbs_.load(std::memory_order_relaxed);
        for (int i = 0; i < n; i++) {
            if (xfer_[i] == t) {
                xferActive_[i].store(false, std::memory_order_release);
                break;
            }
        }
        dataInFlight_.fetch_sub(1, std::memory_order_acq_rel);
    };

    if (t->status == LIBUSB_TRANSFER_CANCELLED || t->status == LIBUSB_TRANSFER_NO_DEVICE) {
        if (t->status == LIBUSB_TRANSFER_NO_DEVICE) {
            LOGE("USB DAC 已断开 (NO_DEVICE)");
            running_.store(false, std::memory_order_release);
        }
        markInactive();
        return;
    }

    // 统计整包异常与单微帧子包异常（usbfs 下单包出错整包 status 仍可能为 COMPLETED）
    if (t->status != LIBUSB_TRANSFER_COMPLETED) {
        underruns_.fetch_add(1, std::memory_order_relaxed);
        LOGW("iso URB 传输状态异常: %d", t->status);
    }
    uint64_t pktErr = 0;
    for (int i = 0; i < t->num_iso_packets; i++) {
        if (t->iso_packet_desc[i].status != LIBUSB_TRANSFER_COMPLETED) {
            pktErr++;
        }
    }
    if (pktErr > 0) {
        isoPacketErrors_.fetch_add(pktErr, std::memory_order_relaxed);
    }

    if (!running_.load(std::memory_order_acquire)) {
        markInactive();
        return;
    }

    fillTransfer(t);
    int r = libusb_submit_transfer(t);
    if (r != 0) {
        LOGE("iso URB 重新提交失败: %s", libusb_strerror((libusb_error)r));
        running_.store(false, std::memory_order_release);
        markInactive();
        return;
    }
}

void LIBUSB_CALL UacStream::onTransfer(libusb_transfer *t) {
    auto *self = static_cast<UacStream *>(t->user_data);
    if (self) self->handleComplete(t);
}

void UacStream::eventLoop() {
    pthread_setname_np(pthread_self(), "SonifyUsbIso");

    // 按 -19 (URGENT_AUDIO) → -16 (AUDIO) 逐级尝试最高实时调度优先级
    if (setpriority(PRIO_PROCESS, 0, -19) == 0) {
        LOGI("SonifyUsbIso 线程优先级已提升 (nice=-19)");
    } else if (setpriority(PRIO_PROCESS, 0, -16) == 0) {
        LOGI("SonifyUsbIso 线程优先级已提升 (nice=-16)");
    } else {
        LOGW("SonifyUsbIso 线程优先级提升受限，使用默认优先级继续");
    }

    using Clock = std::chrono::steady_clock;
    bool draining = false;
    Clock::time_point drainStart{};

    while (true) {
        const bool isRun = running_.load(std::memory_order_acquire);
        const int pending = dataInFlight_.load(std::memory_order_acquire) +
                            fbInFlight_.load(std::memory_order_acquire);

        if (!isRun) {
            if (pending <= 0) break;
            if (!draining) {
                draining = true;
                drainStart = Clock::now();
            } else {
                auto elapsedMs = std::chrono::duration_cast<std::chrono::milliseconds>(
                        Clock::now() - drainStart).count();
                if (elapsedMs >= 1200) {
                    LOGW("停止超时 (1200ms)，剩余未回包 data=%d fb=%d，退出事件线程",
                         dataInFlight_.load(std::memory_order_relaxed),
                         fbInFlight_.load(std::memory_order_relaxed));
                    break;
                }
            }
        }

        struct timeval tv;
        tv.tv_sec  = 0;
        tv.tv_usec = isRun ? 50000 : 20000;   // 停流排空阶段缩短轮询间隔至 20ms
        int r = libusb_handle_events_timeout_completed(ctx_, &tv, nullptr);
        if (r < 0 && r != LIBUSB_ERROR_INTERRUPTED) {
            LOGE("handle_events 出错: %s", libusb_strerror((libusb_error)r));
            running_.store(false, std::memory_order_release);
            break;
        }
    }
}

void UacStream::stop() {
    if (!handle_ && !eventThread_.joinable()) return;

    const bool wasRunning = running_.exchange(false, std::memory_order_acq_rel);

    // 1. 统一发起全部 data & feedback URB 取消（不在此线程调 handle_events，避免与 eventThread_ 竞态）
    for (int i = 0; i < kNumFeedbackUrbs; i++) {
        if (fbXfer_[i] && fbActive_[i].load(std::memory_order_acquire)) {
            libusb_cancel_transfer(fbXfer_[i]);
        }
    }
    const int nUrbs = numUrbs_.load(std::memory_order_relaxed);
    for (int i = 0; i < nUrbs; i++) {
        if (xfer_[i] && xferActive_[i].load(std::memory_order_acquire)) {
            libusb_cancel_transfer(xfer_[i]);
        }
    }

    // 2. 等待唯一事件线程将所有取消回调安全收割完毕
    if (eventThread_.joinable()) {
        eventThread_.join();
    } else if (ctx_ && (dataInFlight_.load(std::memory_order_acquire) > 0 ||
                        fbInFlight_.load(std::memory_order_acquire) > 0)) {
        // 仅在 eventThread_ 未启动的异常回滚路径下兜底排空
        for (int spin = 0; spin < 25 &&
                           (dataInFlight_.load(std::memory_order_acquire) > 0 ||
                            fbInFlight_.load(std::memory_order_acquire) > 0); spin++) {
            struct timeval tv{0, 20000};
            libusb_handle_events_timeout_completed(ctx_, &tv, nullptr);
        }
    }

    // 3. 仅释放确认已不再在飞的 transfer，彻底杜绝任何内核迟到回调导致的 UAF
    for (int i = 0; i < kNumFeedbackUrbs; i++) {
        if (fbXfer_[i]) {
            if (!fbActive_[i].load(std::memory_order_acquire)) {
                libusb_free_transfer(fbXfer_[i]);
            } else {
                LOGW("跳过释放仍被内核持有的 fbXfer_[%d] 防 UAF", i);
            }
            fbXfer_[i] = nullptr;
        }
    }
    for (int i = 0; i < kMaxUrbs; i++) {
        if (xfer_[i]) {
            if (!xferActive_[i].load(std::memory_order_acquire)) {
                libusb_free_transfer(xfer_[i]);
            } else {
                LOGW("跳过释放仍被内核持有的 xfer_[%d] 防 UAF", i);
            }
            xfer_[i] = nullptr;
        }
    }
    dataInFlight_.store(0, std::memory_order_relaxed);
    fbInFlight_.store(0, std::memory_order_relaxed);

    // 4. 流结束后切回 alt 0（零带宽）释放总线带宽与 DAC 占用
    if (handle_ && alt_.interfaceNumber >= 0 && wasRunning) {
        libusb_set_interface_alt_setting(handle_, alt_.interfaceNumber, 0);
    }

    LOGI("流已停止: urbErr=%llu, isoPktErr=%llu, fbMode=%s",
         (unsigned long long)underruns_.load(std::memory_order_relaxed),
         (unsigned long long)isoPacketErrors_.load(std::memory_order_relaxed),
         feedbackModeTag_.load(std::memory_order_relaxed));
    handle_ = nullptr;
}

// ---------------------------------------------------------------------------
// 异步反馈端点（双 URB 交替 + 16.16 / 10.14 / 移位自适应）
// ---------------------------------------------------------------------------

bool UacStream::startFeedback() {
    if (alt_.feedbackEpAddr < 0) {
        LOGI("设备无独立 feedback 端点，按标称采样率发送");
        feedbackModeTag_.store("none", std::memory_order_relaxed);
        return false;
    }

    const bool isHighSpeed = (speed_ == LIBUSB_SPEED_HIGH || speed_ == LIBUSB_SPEED_SUPER);
    const int pktLen = (alt_.feedbackMaxPacket >= 3 && alt_.feedbackMaxPacket <= 8)
                       ? alt_.feedbackMaxPacket
                       : (isHighSpeed ? 4 : 3);

    int submitted = 0;
    for (int i = 0; i < kNumFeedbackUrbs; i++) {
        fbXfer_[i] = libusb_alloc_transfer(1);
        if (!fbXfer_[i]) {
            LOGE("feedback transfer[%d] 分配失败", i);
            continue;
        }
        std::memset(fbBuf_[i], 0, sizeof(fbBuf_[i]));
        libusb_fill_iso_transfer(fbXfer_[i], handle_, (unsigned char)alt_.feedbackEpAddr,
                                 fbBuf_[i], pktLen, 1, &UacStream::onFeedback, this, 250);
        libusb_set_iso_packet_lengths(fbXfer_[i], (unsigned int)pktLen);

        fbActive_[i].store(true, std::memory_order_release);
        fbInFlight_.fetch_add(1, std::memory_order_acq_rel);
        int r = libusb_submit_transfer(fbXfer_[i]);
        if (r != 0) {
            fbActive_[i].store(false, std::memory_order_release);
            fbInFlight_.fetch_sub(1, std::memory_order_acq_rel);
            LOGW("feedback URB[%d] 提交失败: %s", i, libusb_strerror((libusb_error)r));
            libusb_free_transfer(fbXfer_[i]);
            fbXfer_[i] = nullptr;
        } else {
            submitted++;
        }
    }

    if (submitted > 0) {
        LOGI("已启动 %d 个异步 feedback URB: ep=0x%02X pktLen=%d speed=%d",
             submitted, alt_.feedbackEpAddr, pktLen, speed_);
        return true;
    }
    feedbackModeTag_.store("none", std::memory_order_relaxed);
    return false;
}

void UacStream::handleFeedbackComplete(libusb_transfer *t) {
    auto markInactive = [&]() {
        for (int i = 0; i < kNumFeedbackUrbs; i++) {
            if (fbXfer_[i] == t) {
                fbActive_[i].store(false, std::memory_order_release);
                break;
            }
        }
        fbInFlight_.fetch_sub(1, std::memory_order_acq_rel);
    };

    if (t->status == LIBUSB_TRANSFER_NO_DEVICE || t->status == LIBUSB_TRANSFER_CANCELLED) {
        markInactive();
        return;
    }

    if (t->status == LIBUSB_TRANSFER_COMPLETED && t->iso_packet_desc[0].actual_length >= 3) {
        uint32_t raw = 0;
        double sr = 0.0;
        const char *tag = "wait";
        const uint32_t targetRate = rate_.load(std::memory_order_relaxed);
        if (uac_decode_feedback_rate(t->buffer, (int)t->iso_packet_desc[0].actual_length,
                                     speed_, targetRate, &fbShift_, &raw, &sr, &tag)) {
            feedbackRaw_.store(raw, std::memory_order_relaxed);
            feedbackRate_.store(sr, std::memory_order_relaxed);
            feedbackModeTag_.store(tag, std::memory_order_relaxed);

            double cur = effectiveRate_.load(std::memory_order_relaxed);
            if (cur <= 0.0) cur = (double)targetRate;
            // 一阶指数平滑消除单微帧量化抖动，闭环跟踪 DAC 晶振
            effectiveRate_.store(cur * 0.95 + sr * 0.05, std::memory_order_relaxed);

            uint64_t n = feedbackCount_.fetch_add(1, std::memory_order_relaxed) + 1;
            if (n % 1000 == 1) {
                LOGI("feedback[%s shift=%d]: raw=0x%08x → 设备 %.1f Hz (闭环 %.1f Hz / 目标 %u Hz)",
                     tag, fbShift_, raw, sr,
                     effectiveRate_.load(std::memory_order_relaxed), targetRate);
            }
        }
    }

    if (!running_.load(std::memory_order_acquire)) {
        markInactive();
        return;
    }

    int r = libusb_submit_transfer(t);
    if (r != 0) {
        LOGW("feedback 重新提交失败: %s", libusb_strerror((libusb_error)r));
        markInactive();
    }
}

void LIBUSB_CALL UacStream::onFeedback(libusb_transfer *t) {
    auto *self = static_cast<UacStream *>(t->user_data);
    if (self) self->handleFeedbackComplete(t);
}
#endif
