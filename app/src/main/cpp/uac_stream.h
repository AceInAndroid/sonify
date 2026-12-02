// UAC 流控制：采样率协商 + Clock Selector 切换 + 多 URB isochronous OUT + 异步 Feedback
#pragma once

#include "audio_source.h"
#include "uac_desc.h"

#include <atomic>
#include <cstdint>
#include <mutex>
#include <thread>
#include <vector>

// 纯函数：解码 UAC1(3B 10.14) / UAC2(4B 16.16) Feedback 原始包为 Hz，
// 支持 2 的幂次移位固件 quirk 自校准（可在宿主单元测试直接验证）。
// 返回 true 表示结果有效且落在目标采样率 ±2% 合法窗口内。
bool uac_decode_feedback_rate(const uint8_t *buf, int actualLen, int speed,
                              uint32_t targetRate, int *shiftInOut,
                              uint32_t *outRaw, double *outRateHz,
                              const char **outModeTag);

// 校验 alt 是否支持某采样率（仅考虑 PCM alt）
bool uac_supports_rate(const StreamAlt &alt, uint32_t rate);
// 找一个与 rate 最近的可用采样率，找不到就返回原值
uint32_t uac_nearest_rate(const UacDeviceInfo &info, uint32_t rate);

#ifndef UAC_HOST_TEST
// 设置采样率。UAC2 走 Clock Selector + Clock Source，UAC1 走标准 Endpoint wIndex。
bool uac_set_sample_rate(libusb_device_handle *h, const UacDeviceInfo &info,
                         const StreamAlt &alt, uint32_t rate);

// 切换到某个 alt setting
bool uac_set_alt(libusb_device_handle *h, int interfaceNumber, int altSetting);

class UacStream {
public:
    static constexpr int kMinUrbs         = 4;
    static constexpr int kDefaultUrbs     = 6;   // 6 × 4ms = 24ms 抗息屏在飞缓冲
    static constexpr int kMaxUrbs         = 8;   // 8 × 4ms = 32ms 高稳定档
    static constexpr int kNumFeedbackUrbs = 2;   // 双 Feedback URB 消除监听空窗

    UacStream() = default;
    ~UacStream();

    // 必须先 uac_set_alt + uac_set_sample_rate，再 start
    bool start(libusb_context *ctx, libusb_device_handle *handle, const StreamAlt &alt,
               uint32_t sampleRate, int subslotBytes, int desiredUrbs = kDefaultUrbs);

    void stop();

    bool running() const { return running_.load(std::memory_order_acquire); }
    uint64_t underruns() const { return underruns_.load(std::memory_order_relaxed); }
    uint64_t isoPacketErrors() const { return isoPacketErrors_.load(std::memory_order_relaxed); }
    uint64_t bytesSent() const { return bytesSent_.load(std::memory_order_relaxed); }
    uint64_t samplesSent() const { return samplesSent_.load(std::memory_order_relaxed); }
    int numUrbs() const { return numUrbs_.load(std::memory_order_relaxed); }

    void setSource(AudioSource *src) { source_ = src; }

    uint32_t feedbackRaw() const { return feedbackRaw_.load(std::memory_order_relaxed); }
    double   feedbackRate() const { return feedbackRate_.load(std::memory_order_relaxed); }
    uint64_t feedbackCount() const { return feedbackCount_.load(std::memory_order_relaxed); }
    const char *feedbackModeTag() const { return feedbackModeTag_.load(std::memory_order_relaxed); }

    void setFeedbackControlEnabled(bool enabled) {
        feedbackControlEnabled_.store(enabled, std::memory_order_relaxed);
    }
    double effectiveRate() const { return effectiveRate_.load(std::memory_order_relaxed); }

    // 管道中在飞 URB 对应的音频帧数（用于进度条扣除 USB 管线延迟）
    uint64_t inFlightFrames() const {
        uint32_t r = rate_.load(std::memory_order_relaxed);
        int n = numUrbs_.load(std::memory_order_relaxed);
        int p = packetsPerUrb_.load(std::memory_order_relaxed);
        int us = intervalUs_.load(std::memory_order_relaxed);
        if (r == 0 || n <= 0 || p <= 0 || us <= 0) return 0;
        return (uint64_t)((double)n * p * us * r / 1000000.0);
    }

private:
    static void LIBUSB_CALL onTransfer(libusb_transfer *t);
    void handleComplete(libusb_transfer *t);
    void fillTransfer(libusb_transfer *t);
    void eventLoop();

    bool startFeedback();
    static void LIBUSB_CALL onFeedback(libusb_transfer *t);
    void handleFeedbackComplete(libusb_transfer *t);

    libusb_device_handle *handle_ = nullptr;
    libusb_context       *ctx_    = nullptr;
    StreamAlt             alt_{};
    int                   speed_  = LIBUSB_SPEED_HIGH;
    std::atomic<uint32_t> rate_{0};
    int                   subslot_    = 4;
    int                   frameBytes_ = 8;

    std::atomic<int>      intervalUs_{125};
    std::atomic<int>      packetsPerUrb_{32};
    std::atomic<int>      numUrbs_{kDefaultUrbs};

    libusb_transfer      *xfer_[kMaxUrbs] = {nullptr};
    std::atomic<bool>     xferActive_[kMaxUrbs]{};
    std::vector<uint8_t>  buffer_[kMaxUrbs];

    AudioSource          *source_ = nullptr;
    std::atomic<bool>     running_{false};
    std::atomic<int>      dataInFlight_{0};
    std::atomic<int>      fbInFlight_{0};
    std::atomic<uint64_t> underruns_{0};
    std::atomic<uint64_t> isoPacketErrors_{0};
    std::atomic<uint64_t> bytesSent_{0};
    std::atomic<uint64_t> samplesSent_{0};

    // 分数采样累加器（仅由 eventThread_ / start 访问）
    double                fracAcc_ = 0.0;
    std::thread           eventThread_;

    // 双异步 Feedback URB
    libusb_transfer      *fbXfer_[kNumFeedbackUrbs] = {nullptr};
    std::atomic<bool>     fbActive_[kNumFeedbackUrbs]{};
    uint8_t               fbBuf_[kNumFeedbackUrbs][8] = {{0}};
    int                   fbShift_ = 0;   // 2 的幂次移位自校准值（仅在反馈回调线程读写）

    std::atomic<uint32_t>     feedbackRaw_{0};
    std::atomic<double>       feedbackRate_{0.0};
    std::atomic<uint64_t>     feedbackCount_{0};
    std::atomic<bool>         feedbackControlEnabled_{true};
    std::atomic<double>       effectiveRate_{0.0};
    std::atomic<const char *> feedbackModeTag_{"none"};
};
#endif
