#include "pcm_resampler.h"

#include <algorithm>
#include <cmath>
#include <cstring>

static constexpr double kPi = 3.14159265358979323846;

double WindowedSincResampler::besselI0(double x) {
    double sum = 1.0;
    double term = 1.0;
    const double halfX = x * 0.5;
    for (int k = 1; k <= 24; k++) {
        term *= (halfX / (double)k) * (halfX / (double)k);
        sum += term;
        if (term < 1e-12 * sum) break;
    }
    return sum;
}

void WindowedSincResampler::configure(uint32_t srcRate, uint32_t dstRate, int channels) {
    srcRate_  = srcRate;
    dstRate_  = dstRate;
    channels_ = (channels > 0 && channels <= 8) ? channels : 2;

    if (srcRate_ == 0 || dstRate_ == 0 || srcRate_ == dstRate_) {
        active_ = false;
        step_   = 1.0;
        phase_  = 0.0;
        history_.clear();
        histFrames_ = 0;
        return;
    }

    active_ = true;
    step_   = (double)srcRate_ / (double)dstRate_;
    buildTable();
    reset();
}

void WindowedSincResampler::buildTable() {
    // 降采样时按 Nyquist 比例收窄截止频率，防混叠；升采样保持 0.94 宽带通带
    const double ratio  = (double)dstRate_ / (double)srcRate_;
    const double cutoff = std::min(1.0, ratio) * 0.94;
    const double beta   = 8.0;   // Kaiser beta=8 → >80 dB 阻带衰减
    const double invI0  = 1.0 / besselI0(beta);

    table_.assign((size_t)(kPhaseSteps + 1) * (size_t)kTaps, 0.0f);

    for (int p = 0; p <= kPhaseSteps; p++) {
        const double frac = (double)p / (double)kPhaseSteps;
        double sum = 0.0;
        double tmp[kTaps];

        for (int t = 0; t < kTaps; t++) {
            const double x = (double)(t - kHalfTaps + 1) - frac;
            const double norm = x / (double)kHalfTaps;
            double w = 0.0;
            if (std::fabs(norm) < 1.0) {
                w = besselI0(beta * std::sqrt(1.0 - norm * norm)) * invI0;
            }
            const double sx = kPi * cutoff * x;
            const double sinc = (std::fabs(sx) < 1e-9) ? 1.0 : (std::sin(sx) / sx);
            tmp[t] = sinc * cutoff * w;
            sum += tmp[t];
        }

        const double normGain = (std::fabs(sum) > 1e-9) ? (1.0 / sum) : 1.0;
        float *row = table_.data() + (size_t)p * (size_t)kTaps;
        for (int t = 0; t < kTaps; t++) {
            row[t] = (float)(tmp[t] * normGain);
        }
    }
}

void WindowedSincResampler::reset() {
    phase_ = 0.0;
    histFrames_ = (size_t)kHalfTaps;
    // 预填充 kHalfTaps 帧静音作为初始左边界历史
    history_.assign((size_t)(kTaps + 512) * (size_t)channels_, 0.0f);
    std::fill(history_.begin(), history_.begin() + (ptrdiff_t)(histFrames_ * (size_t)channels_), 0.0f);
}

size_t WindowedSincResampler::process(const float *inInterleaved, size_t inFrames,
                                      float *outInterleaved, size_t maxOutFrames,
                                      size_t *outFramesProduced) {
    if (outFramesProduced) *outFramesProduced = 0;
    if (!active_ || !inInterleaved || !outInterleaved || inFrames == 0 || maxOutFrames == 0) {
        return 0;
    }

    const int ch = channels_;
    // 估算本批可安全吸收的输入帧数（保证历史缓冲不会无限增长）
    const size_t estNeedIn = (size_t)std::ceil((double)maxOutFrames * step_) + (size_t)kHalfTaps + 4;
    const size_t takeIn = std::min(inFrames, std::max<size_t>(estNeedIn, 64));

    if ((histFrames_ + takeIn) * (size_t)ch > history_.size()) {
        history_.resize((histFrames_ + takeIn + 128) * (size_t)ch, 0.0f);
    }

    std::memcpy(history_.data() + histFrames_ * (size_t)ch,
                inInterleaved,
                takeIn * (size_t)ch * sizeof(float));
    histFrames_ += takeIn;

    size_t produced = 0;
    // 需要中心点左右各有足够 tap：索引 [base - kHalfTaps + 1 .. base + kHalfTaps] 必须合法
    // phase_ 对应 history_ 中的中心索引 (base = floor(phase_) + kHalfTaps - 1)
    while (produced < maxOutFrames) {
        const size_t intPos = (size_t)phase_;
        const size_t center = intPos + (size_t)(kHalfTaps - 1);
        if (center + (size_t)kHalfTaps >= histFrames_) break;

        const double frac = phase_ - (double)intPos;
        const double fIdx = frac * (double)kPhaseSteps;
        const int    p0   = std::clamp((int)fIdx, 0, kPhaseSteps - 1);
        const float  a    = (float)(fIdx - (double)p0);
        const float  b    = 1.0f - a;

        const float *row0 = table_.data() + (size_t)p0 * (size_t)kTaps;
        const float *row1 = table_.data() + (size_t)(p0 + 1) * (size_t)kTaps;
        const size_t startFrame = center - (size_t)(kHalfTaps - 1);

        float *dst = outInterleaved + produced * (size_t)ch;
        for (int c = 0; c < ch; c++) {
            float acc = 0.0f;
            for (int t = 0; t < kTaps; t++) {
                const float coeff = row0[t] * b + row1[t] * a;
                acc += history_[(startFrame + (size_t)t) * (size_t)ch + (size_t)c] * coeff;
            }
            if (acc > 1.0f) acc = 1.0f;
            else if (acc < -1.0f) acc = -1.0f;
            dst[c] = acc;
        }

        produced++;
        phase_ += step_;
    }

    // 滑动窗口：丢弃已完全越过左边界的历史帧
    const size_t drop = (size_t)phase_;
    if (drop > 0 && drop <= histFrames_) {
        const size_t remain = histFrames_ - drop;
        if (remain > 0) {
            std::memmove(history_.data(),
                         history_.data() + drop * (size_t)ch,
                         remain * (size_t)ch * sizeof(float));
        }
        histFrames_ = remain;
        phase_ -= (double)drop;
    }

    if (outFramesProduced) *outFramesProduced = produced;
    return takeIn;
}
