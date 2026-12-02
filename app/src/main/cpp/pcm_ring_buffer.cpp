#include "pcm_ring_buffer.h"

#include <algorithm>
#include <cmath>
#include <cstring>

static constexpr double kPi = 3.14159265358979323846;

PcmRingBufferSource::PcmRingBufferSource(int bufferMs, bool fadeEnabled, uint32_t inputSampleRate)
        : ring_(kCapBytes, 0),
          inputRate_(inputSampleRate),
          bufferMs_(std::clamp(bufferMs, 60, 500)),
          fadeEnabled_(fadeEnabled) {}

void PcmRingBufferSource::onFormat(uint32_t sampleRate, int channels, int subslotBytes) {
    rate_       = sampleRate > 0 ? sampleRate : 44100;
    channels_   = (channels > 0 && channels <= 8) ? channels : 2;
    subslot_    = (subslotBytes >= 2 && subslotBytes <= 4) ? subslotBytes : 4;
    frameBytes_ = channels_ * subslot_;

    size_t waterFrames = (size_t)((uint64_t)rate_ * (uint64_t)bufferMs_ / 1000u);
    size_t waterBytes  = waterFrames * (size_t)frameBytes_;
    const size_t hardMax = kCapBytes - (size_t)frameBytes_ * 16u;
    if (waterBytes > hardMax) waterBytes = hardMax;
    if (waterBytes < (size_t)frameBytes_ * 256u) waterBytes = (size_t)frameBytes_ * 256u;
    maxWaterBytes_ = waterBytes;

    // 5ms 半余弦 S-Curve 防爆音淡变
    fadeFrames_ = (int)(rate_ / 200u);
    if (fadeFrames_ < 32) fadeFrames_ = 32;
    fadePos_ = fadeEnabled_ ? 0 : fadeFrames_;

    // 8ms 逐帧音量平滑斜坡，消除拉链声
    int rampFrames = (int)(rate_ / 125u);
    if (rampFrames < 32) rampFrames = 32;
    volRampStep_ = 1.0 / (double)rampFrames;
    volInited_ = false;

    // 仅当源采样率明确与 DAC 协商采样率不一致时才启用高精度 Sinc 重采样兜底
    if (inputRate_ > 0 && inputRate_ != rate_) {
        resampler_.configure(inputRate_, rate_, channels_);
        rsInBuf_.resize(2048u * (size_t)channels_);
        rsOutBuf_.resize(4096u * (size_t)channels_);
        LOGI("PcmRingBufferSource 启用兜底重采样: %u Hz → %u Hz (Kaiser-Sinc 32-tap)",
             inputRate_, rate_);
    } else {
        resampler_.configure(rate_, rate_, channels_);
        rsInBuf_.clear();
        rsOutBuf_.clear();
    }

    LOGI("PcmRingBufferSource 格式: %u Hz / %d ch / %dB subslot, 水位=%dms (%zu B), 淡变=%d帧, 重采样=%d",
         rate_, channels_, subslot_, bufferMs_, maxWaterBytes_, fadeFrames_,
         resampler_.active() ? 1 : 0);
}

int PcmRingBufferSource::inputSampleBytes(int pcmEncoding) {
    switch (pcmEncoding) {
        case PCM_ENC_16BIT:    return 2;
        case PCM_ENC_24BIT:
        case PCM_ENC_24BIT_BE: return 3;
        case PCM_ENC_32BIT:
        case PCM_ENC_32BIT_BE:
        case PCM_ENC_FLOAT:    return 4;
        default:               return 0;
    }
}

bool PcmRingBufferSource::isDirectCopyEncoding(int pcmEncoding, int srcChannels) const {
    if (srcChannels != channels_) return false;
    if (pcmEncoding == PCM_ENC_16BIT && subslot_ == 2) return true;
    if (pcmEncoding == PCM_ENC_24BIT && subslot_ == 3) return true;
    if (pcmEncoding == PCM_ENC_32BIT && subslot_ == 4) return true;
    return false;
}

// 全部高位对齐至 signed 32-bit 容器（最高有效位在 bit31），不损失 24-bit 精度
int32_t PcmRingBufferSource::readSampleAsInt32(const uint8_t *p, int pcmEncoding) {
    switch (pcmEncoding) {
        case PCM_ENC_16BIT: {
            uint32_t u = ((uint32_t)p[0] << 16) | ((uint32_t)p[1] << 24);
            return (int32_t)u;
        }
        case PCM_ENC_24BIT: {
            uint32_t u = ((uint32_t)p[0] << 8) | ((uint32_t)p[1] << 16) | ((uint32_t)p[2] << 24);
            return (int32_t)u;
        }
        case PCM_ENC_24BIT_BE: {
            uint32_t u = ((uint32_t)p[2] << 8) | ((uint32_t)p[1] << 16) | ((uint32_t)p[0] << 24);
            return (int32_t)u;
        }
        case PCM_ENC_32BIT: {
            uint32_t u = (uint32_t)p[0] | ((uint32_t)p[1] << 8) |
                         ((uint32_t)p[2] << 16) | ((uint32_t)p[3] << 24);
            return (int32_t)u;
        }
        case PCM_ENC_32BIT_BE: {
            uint32_t u = (uint32_t)p[3] | ((uint32_t)p[2] << 8) |
                         ((uint32_t)p[1] << 16) | ((uint32_t)p[0] << 24);
            return (int32_t)u;
        }
        case PCM_ENC_FLOAT: {
            float f = 0.0f;
            std::memcpy(&f, p, sizeof(float));
            if (f > 1.0f) f = 1.0f;
            else if (f < -1.0f) f = -1.0f;
            double scaled = (double)f * 2147483647.0;
            return (int32_t)std::llround(scaled);
        }
        default:
            return 0;
    }
}

void PcmRingBufferSource::writeInt32ToSubslot(uint8_t *dst, int32_t s, int subslotBytes) {
    uint32_t u = (uint32_t)s;
    switch (subslotBytes) {
        case 2:
            dst[0] = (uint8_t)((u >> 16) & 0xFF);
            dst[1] = (uint8_t)((u >> 24) & 0xFF);
            break;
        case 3:
            dst[0] = (uint8_t)((u >> 8) & 0xFF);
            dst[1] = (uint8_t)((u >> 16) & 0xFF);
            dst[2] = (uint8_t)((u >> 24) & 0xFF);
            break;
        default:  // 4 bytes
            dst[0] = (uint8_t)(u & 0xFF);
            dst[1] = (uint8_t)((u >> 8) & 0xFF);
            dst[2] = (uint8_t)((u >> 16) & 0xFF);
            dst[3] = (uint8_t)((u >> 24) & 0xFF);
            break;
    }
}

static inline double next_tpdf_lsb(uint32_t *state) {
    // 两个独立均匀 [-0.5, 0.5) 相加得到三角概率密度 TPDF [-1.0, 1.0)
    auto xorshift = [&]() -> double {
        uint32_t x = *state;
        x ^= x << 13;
        x ^= x >> 17;
        x ^= x << 5;
        *state = x;
        return (double)(x >> 8) * (1.0 / 16777216.0) - 0.5;
    };
    return xorshift() + xorshift();
}

void PcmRingBufferSource::scaleSampleInPlace(uint8_t *p, int subslotBytes, double gain,
                                             uint32_t *ditherState) {
    int32_t s = 0;
    switch (subslotBytes) {
        case 2: s = readSampleAsInt32(p, PCM_ENC_16BIT); break;
        case 3: s = readSampleAsInt32(p, PCM_ENC_24BIT); break;
        default: s = readSampleAsInt32(p, PCM_ENC_32BIT); break;
    }
    double v = (double)s * gain;
    // 在 16-bit / 24-bit 软件衰减或淡变时注入 ±1 LSB TPDF 抖动，消除低电平量化谐波失真
    if (ditherState && subslotBytes <= 3) {
        const double lsb32 = (subslotBytes == 2) ? 65536.0 : 256.0;
        v += next_tpdf_lsb(ditherState) * lsb32;
    }
    if (v > 2147483647.0) v = 2147483647.0;
    if (v < -2147483648.0) v = -2147483648.0;
    writeInt32ToSubslot(p, (int32_t)std::llround(v), subslotBytes);
}

size_t PcmRingBufferSource::writeResampled(const uint8_t *src, size_t inFrames, int pcmEncoding,
                                           int srcChannels, size_t maxOutFrames, uint64_t curW) {
    const int inSampleBytes = inputSampleBytes(pcmEncoding);
    const size_t inFrameBytes = (size_t)(inSampleBytes * srcChannels);

    const size_t maxBatchIn  = rsInBuf_.size() / (size_t)channels_;
    const size_t maxBatchOut = rsOutBuf_.size() / (size_t)channels_;
    if (maxBatchIn == 0 || maxBatchOut == 0) return 0;

    size_t consumedInFrames = 0;
    size_t producedTotalOut = 0;

    while (consumedInFrames < inFrames && producedTotalOut < maxOutFrames) {
        const size_t availOut = std::min(maxOutFrames - producedTotalOut, maxBatchOut);
        const size_t wantIn   = std::min(inFrames - consumedInFrames, maxBatchIn);

        // 将当前批次转为交错 float32 [-1, 1]
        for (size_t f = 0; f < wantIn; f++) {
            const uint8_t *inFrame = src + (consumedInFrames + f) * inFrameBytes;
            float *dstF = rsInBuf_.data() + f * (size_t)channels_;
            for (int c = 0; c < channels_; c++) {
                const int sc = (c < srcChannels) ? c : (srcChannels - 1);
                int32_t s32 = readSampleAsInt32(inFrame + (size_t)sc * (size_t)inSampleBytes, pcmEncoding);
                dstF[c] = (float)((double)s32 * (1.0 / 2147483648.0));
            }
        }

        size_t gotOut = 0;
        size_t usedIn = resampler_.process(rsInBuf_.data(), wantIn,
                                           rsOutBuf_.data(), availOut, &gotOut);
        if (usedIn == 0 && gotOut == 0) break;

        // 直接打包写入环形缓冲
        for (size_t f = 0; f < gotOut; f++) {
            const size_t idx = (size_t)(curW & kCapMask);
            uint8_t *outPtr = ring_.data() + idx;
            const float *srcF = rsOutBuf_.data() + f * (size_t)channels_;
            if (idx + (size_t)frameBytes_ <= kCapBytes) {
                for (int c = 0; c < channels_; c++) {
                    double scaled = (double)srcF[c] * 2147483647.0;
                    if (scaled > 2147483647.0) scaled = 2147483647.0;
                    if (scaled < -2147483648.0) scaled = -2147483648.0;
                    writeInt32ToSubslot(outPtr + (size_t)c * (size_t)subslot_,
                                        (int32_t)std::llround(scaled), subslot_);
                }
            } else {
                uint8_t tmp[32];
                for (int c = 0; c < channels_; c++) {
                    double scaled = (double)srcF[c] * 2147483647.0;
                    if (scaled > 2147483647.0) scaled = 2147483647.0;
                    if (scaled < -2147483648.0) scaled = -2147483648.0;
                    writeInt32ToSubslot(tmp + (size_t)c * (size_t)subslot_,
                                        (int32_t)std::llround(scaled), subslot_);
                }
                const size_t p1 = kCapBytes - idx;
                std::memcpy(ring_.data() + idx, tmp, p1);
                std::memcpy(ring_.data(), tmp + p1, (size_t)frameBytes_ - p1);
            }
            curW += (uint64_t)frameBytes_;
        }

        consumedInFrames += usedIn;
        producedTotalOut += gotOut;
        if (gotOut == 0) break;
    }

    eos_.store(false, std::memory_order_relaxed);
    if (producedTotalOut > 0) {
        hasReceivedData_.store(true, std::memory_order_release);
    }
    writePos_.store(curW, std::memory_order_release);
    return consumedInFrames * inFrameBytes;
}

size_t PcmRingBufferSource::write(const uint8_t *src, size_t bytes,
                                  int pcmEncoding, int srcChannels) {
    if (!src || bytes == 0 || frameBytes_ <= 0) return 0;
    const int inSampleBytes = inputSampleBytes(pcmEncoding);
    if (inSampleBytes <= 0 || srcChannels <= 0) return 0;

    const size_t inFrameBytes = (size_t)(inSampleBytes * srcChannels);
    const size_t inFrames = bytes / inFrameBytes;
    if (inFrames == 0) return 0;

    const uint64_t w  = writePos_.load(std::memory_order_relaxed);
    const uint64_t r  = readPos_.load(std::memory_order_acquire);
    const uint64_t ft = flushTarget_.load(std::memory_order_relaxed);
    const uint64_t effectiveRead = (ft > r) ? ft : r;

    const uint64_t used = (w >= effectiveRead) ? (w - effectiveRead) : 0;
    if (used >= maxWaterBytes_) return 0;

    const size_t freeBytes = (size_t)(maxWaterBytes_ - used);
    const size_t maxOutFrames = freeBytes / (size_t)frameBytes_;
    if (maxOutFrames == 0) return 0;

    // 路径 A：仅当硬件不支持源采样率时启用高精度重采样兜底
    if (resampler_.active()) {
        return writeResampled(src, inFrames, pcmEncoding, srcChannels, maxOutFrames, w);
    }

    const size_t framesToWrite = std::min(inFrames, maxOutFrames);
    const size_t outBytes      = framesToWrite * (size_t)frameBytes_;

    // 路径 B：Bit-Perfect 同格式零中转直拷快路径（16→2B, 24→3B, 32→4B，零栈拷贝、零位重排）
    if (isDirectCopyEncoding(pcmEncoding, srcChannels)) {
        const size_t idx = (size_t)(w & kCapMask);
        const size_t firstPart = std::min(outBytes, kCapBytes - idx);
        std::memcpy(ring_.data() + idx, src, firstPart);
        if (firstPart < outBytes) {
            std::memcpy(ring_.data(), src + firstPart, outBytes - firstPart);
        }
        eos_.store(false, std::memory_order_relaxed);
        hasReceivedData_.store(true, std::memory_order_release);
        writePos_.store(w + outBytes, std::memory_order_release);
        return framesToWrite * inFrameBytes;
    }

    // 路径 C：纯整型容器对齐转换直接写入环形缓冲（如 16/24/Float → 32-bit 容器，软件音量延后至消费者侧）
    uint64_t curW = w;
    for (size_t f = 0; f < framesToWrite; f++) {
        const uint8_t *inFrame = src + f * inFrameBytes;
        const size_t idx = (size_t)(curW & kCapMask);
        if (idx + (size_t)frameBytes_ <= kCapBytes) {
            uint8_t *out = ring_.data() + idx;
            for (int c = 0; c < channels_; c++) {
                const int sc = (c < srcChannels) ? c : (srcChannels - 1);
                int32_t s32 = readSampleAsInt32(inFrame + (size_t)sc * (size_t)inSampleBytes, pcmEncoding);
                writeInt32ToSubslot(out, s32, subslot_);
                out += subslot_;
            }
        } else {
            uint8_t tmp[32];
            uint8_t *out = tmp;
            for (int c = 0; c < channels_; c++) {
                const int sc = (c < srcChannels) ? c : (srcChannels - 1);
                int32_t s32 = readSampleAsInt32(inFrame + (size_t)sc * (size_t)inSampleBytes, pcmEncoding);
                writeInt32ToSubslot(out, s32, subslot_);
                out += subslot_;
            }
            const size_t p1 = kCapBytes - idx;
            std::memcpy(ring_.data() + idx, tmp, p1);
            std::memcpy(ring_.data(), tmp + p1, (size_t)frameBytes_ - p1);
        }
        curW += (uint64_t)frameBytes_;
    }

    eos_.store(false, std::memory_order_relaxed);
    hasReceivedData_.store(true, std::memory_order_release);
    writePos_.store(curW, std::memory_order_release);
    return framesToWrite * inFrameBytes;
}

size_t PcmRingBufferSource::read(uint8_t *dst, size_t bytes) {
    if (!dst || bytes == 0 || frameBytes_ <= 0) return 0;

    uint64_t r = readPos_.load(std::memory_order_relaxed);
    const uint64_t ft = flushTarget_.load(std::memory_order_acquire);
    if (ft > r) {
        r = ft;
        readPos_.store(r, std::memory_order_release);
        fadePos_ = fadeEnabled_ ? 0 : fadeFrames_;
    }

    const size_t reqFrames = bytes / (size_t)frameBytes_;
    const bool paused = paused_.load(std::memory_order_acquire);

    // 暂停态且淡出包络已归零：输出纯静音，不消费缓冲与进度帧计数
    if (paused && (!fadeEnabled_ || fadePos_ <= 0)) {
        std::memset(dst, 0, bytes);
        return bytes;
    }

    const uint64_t w = writePos_.load(std::memory_order_acquire);
    const uint64_t availBytes = (w >= r) ? (w - r) : 0;
    const size_t availFrames = (size_t)(availBytes / (uint64_t)frameBytes_);

    const size_t takeFrames = std::min(reqFrames, availFrames);
    const size_t takeBytes  = takeFrames * (size_t)frameBytes_;

    // 读取目标软件增益（受底层护耳 maxGain_ 硬钳位）
    const float maxG = maxGain_.load(std::memory_order_relaxed);
    const double targetVol = (double)std::min(volume_.load(std::memory_order_relaxed), maxG);
    if (!volInited_) {
        curVolGain_ = targetVol;
        volInited_  = true;
    }

    if (takeBytes > 0) {
        const size_t idx = (size_t)(r & kCapMask);
        const size_t firstPart = std::min(takeBytes, kCapBytes - idx);
        std::memcpy(dst, ring_.data() + idx, firstPart);
        if (firstPart < takeBytes) {
            std::memcpy(dst + firstPart, ring_.data(), takeBytes - firstPart);
        }
        r += takeBytes;
        readPos_.store(r, std::memory_order_release);
        consumedFrames_.fetch_add(takeFrames, std::memory_order_release);

        // ★ 100% Bit-Perfect 零触碰直通判定：
        // 非暂停 + 淡入已完成 + 软件增益处于 1.0 满幅（如硬件音量或直通模式）→ 不碰任何一个 PCM bit！
        const bool fadeSteady = !fadeEnabled_ || (!paused && fadePos_ >= fadeFrames_);
        const bool volUnity   = (curVolGain_ >= 0.99995 && targetVol >= 0.99995);

        if (!(fadeSteady && volUnity)) {
            for (size_t f = 0; f < takeFrames; f++) {
                // 1. 逐帧平滑追踪软件音量（~8ms 斜坡，无拉链声）
                if (curVolGain_ < targetVol) {
                    curVolGain_ = std::min(targetVol, curVolGain_ + volRampStep_);
                } else if (curVolGain_ > targetVol) {
                    curVolGain_ = std::max(targetVol, curVolGain_ - volRampStep_);
                }

                // 2. 半余弦 S-Curve 淡入 / 淡出包络（一阶导数连续为 0，零爆音）
                double fadeEnv = 1.0;
                if (fadeEnabled_) {
                    if (paused) {
                        if (fadePos_ > 0) fadePos_--;
                    } else if (fadePos_ < fadeFrames_) {
                        fadePos_++;
                    }
                    if (fadePos_ <= 0) {
                        fadeEnv = 0.0;
                    } else if (fadePos_ >= fadeFrames_) {
                        fadeEnv = 1.0;
                    } else {
                        const double t = (double)fadePos_ / (double)fadeFrames_;
                        fadeEnv = 0.5 * (1.0 - std::cos(kPi * t));
                    }
                }

                const double totalGain = curVolGain_ * fadeEnv;
                if (totalGain < 0.99995) {
                    uint8_t *fp = dst + f * (size_t)frameBytes_;
                    if (totalGain <= 0.000001) {
                        std::memset(fp, 0, (size_t)frameBytes_);
                    } else {
                        for (int c = 0; c < channels_; c++) {
                            scaleSampleInPlace(fp + (size_t)c * (size_t)subslot_,
                                               subslot_, totalGain, &ditherState_);
                        }
                    }
                }
            }
        }
    }

    if (takeBytes < bytes) {
        std::memset(dst + takeBytes, 0, bytes - takeBytes);
        if (!paused && !eos_.load(std::memory_order_acquire) &&
            hasReceivedData_.load(std::memory_order_acquire)) {
            ringUnderruns_.fetch_add(1, std::memory_order_relaxed);
            if (fadeEnabled_) fadePos_ = 0;   // 下次数据恢复做半余弦短淡入，防咔哒声
        } else if (paused) {
            fadePos_ = 0;
        }
    }
    return bytes;
}

void PcmRingBufferSource::flush() {
    const uint64_t w = writePos_.load(std::memory_order_relaxed);
    flushTarget_.store(w, std::memory_order_release);
    consumedFrames_.store(0, std::memory_order_release);
    eos_.store(false, std::memory_order_release);
    hasReceivedData_.store(false, std::memory_order_release);
    if (resampler_.active()) {
        resampler_.reset();
    }
}

void PcmRingBufferSource::setPaused(bool paused) {
    paused_.store(paused, std::memory_order_release);
}

void PcmRingBufferSource::setVolume(float volume) {
    if (volume < 0.0f) volume = 0.0f;
    if (volume > 1.0f) volume = 1.0f;
    const float maxG = maxGain_.load(std::memory_order_relaxed);
    if (volume > maxG) volume = maxG;
    volume_.store(volume, std::memory_order_relaxed);
}

void PcmRingBufferSource::setVolumeDb(double db, bool mute, double maxDb) {
    if (maxDb > 0.0) maxDb = 0.0;
    if (maxDb < -96.0) maxDb = -96.0;
    const float maxG = (maxDb >= -0.01) ? 1.0f : (float)std::pow(10.0, maxDb / 20.0);
    maxGain_.store(maxG, std::memory_order_relaxed);

    if (mute) {
        volume_.store(0.0f, std::memory_order_relaxed);
        return;
    }
    if (db > maxDb) db = maxDb;
    const float gain = (db >= -0.01) ? 1.0f : (float)std::pow(10.0, db / 20.0);
    volume_.store(std::min(gain, maxG), std::memory_order_relaxed);
}

void PcmRingBufferSource::setEos() {
    eos_.store(true, std::memory_order_release);
}

uint64_t PcmRingBufferSource::bufferedFrames() const {
    if (frameBytes_ <= 0) return 0;
    const uint64_t w = writePos_.load(std::memory_order_acquire);
    const uint64_t r = readPos_.load(std::memory_order_acquire);
    const uint64_t ft = flushTarget_.load(std::memory_order_acquire);
    const uint64_t effR = (ft > r) ? ft : r;
    if (w <= effR) return 0;
    return (w - effR) / (uint64_t)frameBytes_;
}

double PcmRingBufferSource::bufferedMs() const {
    if (rate_ == 0) return 0.0;
    return (double)bufferedFrames() * 1000.0 / (double)rate_;
}

bool PcmRingBufferSource::isDrained() const {
    return eos_.load(std::memory_order_acquire) && bufferedFrames() == 0;
}
