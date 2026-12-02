// 无锁 SPSC PCM 环形缓冲音源：连接 Media3 ExoPlayer AudioSink 与 UacStream
//
// 工程特性：
//   - alignas(64) 隔离读写原子游标，彻底消除多核 L1 Cache 伪共享
//   - 同格式直通零中转 memcpy 快路径（100% Bit-Perfect）
//   - 软件音量与护耳硬钳位在消费者 read() 侧做 8ms 逐帧平滑斜坡，延迟从 ~180ms 降至 ~24ms 且零拉链声
//   - 半余弦 S-Curve 淡入淡出 + 软件衰减时可选 TPDF 抖动（直通 1.0x 时绝对旁路，零比特改动）
//   - 当 DAC 硬件不支持源采样率时按需激活高精度 Kaiser-Sinc 重采样兜底（同采样率 100% 旁路）
#pragma once

#include "audio_source.h"
#include "pcm_resampler.h"

#include <atomic>
#include <cstddef>
#include <cstdint>
#include <vector>

// 输入 PCM 编码枚举，与 Kotlin UsbAudioNative 中常量严格对应
enum PcmEncoding : int {
    PCM_ENC_16BIT    = 1,   // 2B little-endian signed
    PCM_ENC_24BIT    = 2,   // 3B packed little-endian signed
    PCM_ENC_32BIT    = 3,   // 4B little-endian signed
    PCM_ENC_FLOAT    = 4,   // 4B IEEE 754 float32 [-1.0, 1.0]
    PCM_ENC_24BIT_BE = 5,   // 3B packed big-endian signed
    PCM_ENC_32BIT_BE = 6,   // 4B big-endian signed
};

class PcmRingBufferSource : public AudioSource {
public:
    explicit PcmRingBufferSource(int bufferMs = 180, bool fadeEnabled = true,
                                 uint32_t inputSampleRate = 0);
    ~PcmRingBufferSource() override = default;

    // UacStream 启动时通知目标 DAC 协商格式
    void onFormat(uint32_t sampleRate, int channels, int subslotBytes) override;

    // USB iso 回调线程（唯一消费者）调用：无锁、无堆分配
    size_t read(uint8_t *dst, size_t bytes) override;

    // ExoPlayer 渲染线程（唯一生产者）调用：返回实际消费的输入字节数（按整帧对齐）
    size_t write(const uint8_t *src, size_t bytes, int pcmEncoding, int srcChannels);

    // 清空缓冲（seek / 切歌），无锁通知消费者推进读指针
    void flush();

    // 暂停 / 恢复（半余弦 S-Curve 淡出 / 淡入防爆音）
    void setPaused(bool paused);

    // 软件音量（1.0f = bit-perfect 直通；始终受 maxGain_ 底层护耳硬钳位）
    void setVolume(float volume);

    // 对数 dB 软件音量 + 底层护耳硬上限钳位
    void setVolumeDb(double db, bool mute, double maxDb);

    // 标记输入流已结束，待缓冲播空后 isDrained() 返回 true
    void setEos();

    // 状态查询（供时钟对齐与实时诊断）
    uint64_t consumedFrames() const { return consumedFrames_.load(std::memory_order_acquire); }
    uint64_t ringUnderruns() const { return ringUnderruns_.load(std::memory_order_relaxed); }
    uint64_t bufferedFrames() const;
    double   bufferedMs() const;
    bool     isDrained() const;
    bool     isPaused() const { return paused_.load(std::memory_order_acquire); }
    bool     isResampling() const { return resampler_.active(); }
    uint32_t inputSampleRate() const { return inputRate_; }
    uint32_t outputSampleRate() const { return rate_; }

private:
    static constexpr size_t kCapBytes = 2u * 1024u * 1024u;  // 2MB (2 的幂)
    static constexpr size_t kCapMask  = kCapBytes - 1;

    static int     inputSampleBytes(int pcmEncoding);
    static int32_t readSampleAsInt32(const uint8_t *p, int pcmEncoding);
    static void    writeInt32ToSubslot(uint8_t *dst, int32_t s, int subslotBytes);
    static void    scaleSampleInPlace(uint8_t *p, int subslotBytes, double gain,
                                      uint32_t *ditherState);

    bool isDirectCopyEncoding(int pcmEncoding, int srcChannels) const;
    size_t writeResampled(const uint8_t *src, size_t inFrames, int pcmEncoding,
                          int srcChannels, size_t maxOutFrames, uint64_t curW);

    std::vector<uint8_t> ring_;

    uint32_t inputRate_     = 0;
    uint32_t rate_          = 44100;
    int      channels_      = 2;
    int      subslot_       = 4;
    int      frameBytes_    = 8;
    int      bufferMs_      = 180;
    size_t   maxWaterBytes_ = 65536;
    bool     fadeEnabled_   = true;
    int      fadeFrames_    = 220;   // ~5ms 半余弦 S-Curve
    double   volRampStep_   = 0.003; // ~8ms 逐帧平滑斜坡

    // 可选兜底重采样器（仅生产者线程访问；同采样率时 active()==false 零介入）
    WindowedSincResampler resampler_;
    std::vector<float>    rsInBuf_;
    std::vector<float>    rsOutBuf_;

    // 生产者热点缓存行（64B 对齐防伪共享）
    alignas(64) std::atomic<uint64_t> writePos_{0};
    std::atomic<uint64_t>             flushTarget_{0};
    std::atomic<bool>                 eos_{false};
    std::atomic<bool>                 hasReceivedData_{false};

    // 消费者热点缓存行（64B 对齐防伪共享）
    alignas(64) std::atomic<uint64_t> readPos_{0};
    std::atomic<uint64_t>             consumedFrames_{0};
    std::atomic<uint64_t>             ringUnderruns_{0};

    // 控制面原子状态（独立缓存行）
    alignas(64) std::atomic<bool>     paused_{false};
    std::atomic<float>                volume_{1.0f};
    std::atomic<float>                maxGain_{1.0f};

    // 仅由消费者线程访问的包络、平滑增益与 TPDF 抖动状态
    int      fadePos_      = 0;        // [0..fadeFrames_]
    double   curVolGain_   = 1.0;      // 实时平滑追踪的软件增益
    bool     volInited_    = false;
    uint32_t ditherState_  = 0x9E3779B9u;
};
