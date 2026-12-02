// 高精度 Kaiser 加窗 Sinc 多相重采样器（仅在 DAC 不支持源采样率时按需激活；同采样率 100% 旁路）
#pragma once

#include <cstddef>
#include <cstdint>
#include <vector>

class WindowedSincResampler {
public:
    static constexpr int kHalfTaps   = 16;          // 32-tap 线性相位 Sinc 滤波器
    static constexpr int kTaps       = kHalfTaps * 2;
    static constexpr int kPhaseSteps = 256;         // 256 档相位查找表 + 相位间线性插值

    WindowedSincResampler() = default;

    // 配置源/目标采样率与声道数；若 srcRate == dstRate 则保持 inactive
    void configure(uint32_t srcRate, uint32_t dstRate, int channels);

    void reset();

    bool active() const { return active_; }
    uint32_t srcRate() const { return srcRate_; }
    uint32_t dstRate() const { return dstRate_; }

    // 输入交错 float32 [-1, 1] 帧，产出目标采样率交错 float32 帧。
    // 返回实际消费的输入帧数（写入 outFramesProduced 个输出帧）。
    size_t process(const float *inInterleaved, size_t inFrames,
                   float *outInterleaved, size_t maxOutFrames,
                   size_t *outFramesProduced);

private:
    static double besselI0(double x);
    void buildTable();

    bool     active_   = false;
    uint32_t srcRate_  = 0;
    uint32_t dstRate_  = 0;
    int      channels_ = 2;
    double   step_     = 1.0;   // srcFrames / dstFrame
    double   phase_    = 0.0;   // 当前在 history_ 中的采样位置

    // (kPhaseSteps + 1) × kTaps 归一化 Kaiser-Sinc 滤波器核
    std::vector<float> table_;
    // 滑动输入历史缓冲（交错通道）
    std::vector<float> history_;
    size_t             histFrames_ = 0;
};
