// 宿主侧 C++17 单元测试：直接验证 Sonify 原生 UAC 描述符拓扑、Feedback 闭环、Bit-Perfect 环形缓冲与 Sinc 重采样器
// 编译运行方式：
//   clang++ -std=c++17 -O2 -DUAC_HOST_TEST -Iapp/src/main/cpp \
//     app/src/main/cpp/uac_desc.cpp app/src/main/cpp/uac_stream.cpp \
//     app/src/main/cpp/pcm_resampler.cpp app/src/main/cpp/pcm_ring_buffer.cpp \
//     app/src/test/cpp/uac_native_test.cpp -o /tmp/uac_native_test && /tmp/uac_native_test
#include "uac_desc.h"
#include "uac_stream.h"
#include "pcm_resampler.h"
#include "pcm_ring_buffer.h"

#include <cassert>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <vector>

static int gPassed = 0;

#define CHECK(cond) do { \
    if (!(cond)) { \
        fprintf(stderr, "FAIL at %s:%d: %s\n", __FILE__, __LINE__, #cond); \
        return 1; \
    } \
} while (0)

static int test_uac2_topology_clock_selector_and_mixer_fu() {
    // 构造复杂双工 UAC2 AC 描述符：
    //   ClockSource 40 (44.1k 家族) + ClockSource 41 (48k 家族) → ClockSelector 42
    //   Mic InputTerminal 1 (0x0201) → Mic FU 2 → USB OutTerminal 3 (0x0101)
    //   USB Playback InputTerminal 4 (0x0101, cSrc=42) → Playback FU 10 → Mixer 12 → Headphones OutputTerminal 15 (0x0302)
    std::vector<uint8_t> ac;
    auto push = [&](std::initializer_list<uint8_t> bytes) {
        ac.insert(ac.end(), bytes.begin(), bytes.end());
    };

    // AC_HEADER (UAC2: bcdADC = 0x0200)
    push({9, 0x24, 0x01, 0x00, 0x02, 0x01, 0x40, 0x00, 0x00});
    // Clock Source 40 & 41
    push({8, 0x24, 0x0A, 40, 0x01, 0x07, 0x00, 0x00});
    push({8, 0x24, 0x0A, 41, 0x01, 0x07, 0x00, 0x00});
    // Clock Selector 42 (2 pins: 40, 41)
    push({9, 0x24, 0x0B, 42, 2, 40, 41, 0x03, 0x00});
    // Mic InputTerminal 1 (0x0201) & Mic FU 2 (故意排在 Playback FU 之前，验证不会被误选！)
    push({17, 0x24, 0x02, 1, 0x01, 0x02, 0, 41, 1, 0, 0, 0, 0, 0, 0, 0, 0});
    push({14, 0x24, 0x06, 2, 1, 0x0F, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0});
    // USB Playback InputTerminal 4 (0x0101, cSrc=42)
    push({17, 0x24, 0x02, 4, 0x01, 0x01, 0, 42, 2, 0x03, 0, 0, 0, 0, 0, 0, 0});
    // Playback FU 10 (src=4, master mute + ch1/ch2 vol)
    push({18, 0x24, 0x06, 10, 4,
          0x03, 0x00, 0x00, 0x00,  // ch0: master mute RW
          0x0C, 0x00, 0x00, 0x00,  // ch1: vol RW
          0x0C, 0x00, 0x00, 0x00,  // ch2: vol RW
          0});
    // Mixer Unit 12 (src=10)
    push({12, 0x24, 0x04, 12, 1, 10, 2, 0x03, 0, 0, 0, 0});
    // Output Terminal 15 (Headphones 0x0302, src=12, cSrc=42)
    push({12, 0x24, 0x03, 15, 0x02, 0x03, 0, 12, 42, 0, 0, 0});

    UacDeviceInfo info;
    info.acInterface = 0;
    info.speed = LIBUSB_SPEED_HIGH;
    uac_parse_ac_extra(ac.data(), (int)ac.size(), &info);

    CHECK(info.uacVersion == 2);
    CHECK(info.clockSources.size() == 2);
    CHECK(info.clockSelectors.size() == 1);

    // 添加两个 alt：alt 1 是 32-bit PCM，alt 2 是 32-bit Native DSD RAW_DATA
    StreamAlt pcmAlt;
    pcmAlt.interfaceNumber = 1;
    pcmAlt.altSetting = 1;
    pcmAlt.dataEpAddr = 0x01;
    pcmAlt.dataEpMaxPacket = 512;
    pcmAlt.dataEpInterval = 1;
    uint8_t asPcm[] = {
        16, 0x24, 0x01, 4, 0x00, 0x01, 0x01, 0x00, 0x00, 0x00, 2, 0x03, 0, 0, 0, 0,
        6,  0x24, 0x02, 0x01, 4, 32
    };
    CHECK(uac_parse_as_extra(asPcm, sizeof(asPcm), 2, &pcmAlt));
    CHECK(pcmAlt.fmt.isPcm);
    CHECK(!pcmAlt.fmt.isRawData);
    CHECK(pcmAlt.terminalLink == 4);

    StreamAlt dsdAlt;
    dsdAlt.interfaceNumber = 1;
    dsdAlt.altSetting = 2;
    dsdAlt.dataEpAddr = 0x01;
    dsdAlt.dataEpMaxPacket = 512;
    dsdAlt.dataEpInterval = 1;
    uint8_t asDsd[] = {
        16, 0x24, 0x01, 4, 0x00, 0x01, 0x00, 0x00, 0x00, 0x80, 2, 0x03, 0, 0, 0, 0,
        6,  0x24, 0x02, 0x01, 4, 32
    };
    CHECK(uac_parse_as_extra(asDsd, sizeof(asDsd), 2, &dsdAlt));
    CHECK(!dsdAlt.fmt.isPcm);
    CHECK(dsdAlt.fmt.isRawData);

    info.alts.push_back(pcmAlt);
    info.alts.push_back(dsdAlt);
    uac_resolve_topology(&info);

    // 验证 BFS 穿透 Mixer 12 选中了 Playback FU 10，而非排在前面的 Mic FU 2！
    CHECK(info.hwVol.unitId == 10);
    CHECK(info.hwVol.hasMute && info.hwVol.hasMasterMute);
    CHECK(!info.hwVol.hasMaster && info.hwVol.channels.size() == 2);

    // 模拟 GET_RANGE 返回双晶振各自支持的采样率
    auto *cs40 = info.findClockSource(40);
    auto *cs41 = info.findClockSource(41);
    CHECK(cs40 != nullptr && cs41 != nullptr);
    cs40->sampleRates = {44100, 88200, 176400, 352800};
    cs40->rateKnown = true;
    cs41->sampleRates = {48000, 96000, 192000, 384000};
    cs41->rateKnown = true;

    int cid = -1, sid = -1, pin = -1;
    CHECK(uac_pick_clock_for_rate(info, info.alts[0], 44100, &cid, &sid, &pin));
    CHECK(cid == 40 && sid == 42 && pin == 1);

    CHECK(uac_pick_clock_for_rate(info, info.alts[0], 192000, &cid, &sid, &pin));
    CHECK(cid == 41 && sid == 42 && pin == 2);

    // 校验 DSD alt 绝不通过 uac_supports_rate
    CHECK(!uac_supports_rate(info.alts[1], 44100));

    // 校验带宽：384kHz × 125us = 48 frames + 1 = 49 × 8B = 392 <= 512 (OK)；若 maxPacket=256 则不通过
    CHECK(uac_alt_fits_bandwidth(info.alts[0], LIBUSB_SPEED_HIGH, 384000));
    StreamAlt narrowAlt = info.alts[0];
    narrowAlt.dataEpMaxPacket = 256;
    CHECK(!uac_alt_fits_bandwidth(narrowAlt, LIBUSB_SPEED_HIGH, 384000));
    CHECK(uac_alt_fits_bandwidth(narrowAlt, LIBUSB_SPEED_HIGH, 192000));

    gPassed++;
    return 0;
}

static int test_uac1_continuous_range_and_volume_sentinel() {
    // UAC1 AS_GENERAL (PCM=0x0001) + Format Type I (bSamFreqType=0, 44100..96000)
    uint8_t asUac1[] = {
        7, 0x24, 0x01, 1, 1, 0x01, 0x00,
        14, 0x24, 0x02, 0x01, 2, 3, 24, 0,
        0x44, 0xAC, 0x00,   // 44100
        0x00, 0x77, 0x01    // 96000
    };
    StreamAlt alt;
    CHECK(uac_parse_as_extra(asUac1, sizeof(asUac1), 1, &alt));
    CHECK(alt.fmt.isPcm);
    CHECK(alt.fmt.continuous);
    CHECK(alt.fmt.minRate == 44100 && alt.fmt.maxRate == 96000);
    CHECK(uac_supports_rate(alt, 48000));
    CHECK(!uac_supports_rate(alt, 192000));

    // CS_ENDPOINT bmAttributes=0x00 (不支持采样率控制)
    uint8_t epCs[] = {7, 0x25, 0x01, 0x00, 0x00, 0x00, 0x00};
    uac_parse_ep_extra(epCs, sizeof(epCs), &alt);
    CHECK(!alt.fmt.supportsSamplingFreqControl);

    // UAC2 Feature Unit GET_RANGE 含 0x8000 (-128dB) 静音哨兵子区间 + [-60..0 dB, step 0.5dB]
    uint8_t volRange[] = {
        0x02, 0x00,                   // wNumSubRanges = 2
        0x00, 0x80, 0x00, 0x80, 0x00, 0x01, // [-128dB, -128dB] sentinel
        0x00, 0xC4, 0x00, 0x00, 0x80, 0x00, // [-60dB (-15360=0xC400), 0dB, res=128 (0.5dB)]
    };
    int16_t mn = 0, mx = 0;
    uint16_t res = 0;
    CHECK(uac_parse_volume_range_buf(volRange, sizeof(volRange), &mn, &mx, &res));
    CHECK(mn == -15360 && mx == 0 && res == 128);

    // 标准 UAC2 wIndex 顺序验证 (mode=1: eid<<8|acIf)
    CHECK(uac_make_entity_windex(0x29, 0x00, 1) == 0x2900);
    CHECK(uac_make_entity_windex(0x29, 0x00, 0) == 0x0029);

    gPassed++;
    return 0;
}

static int test_feedback_decoder_1616_1014_and_shift_quirk() {
    uint32_t raw = 0;
    double sr = 0.0;
    const char *tag = nullptr;
    int shift = 0;

    // 1. 标准 UAC2 High-Speed 4B 16.16: 44100 / 8000 = 5.5125 → 0x00058333
    uint8_t hs441[4] = {0x33, 0x83, 0x05, 0x00};
    CHECK(uac_decode_feedback_rate(hs441, 4, LIBUSB_SPEED_HIGH, 44100, &shift, &raw, &sr, &tag));
    CHECK(std::fabs(sr - 44100.0) < 0.5);
    CHECK(shift == 0 && std::strcmp(tag, "16.16") == 0);

    // 2. 标准 UAC1 Full-Speed 3B 10.14: 44.1 * 16384 = 722534 = 0x0B0666
    shift = 0;
    uint8_t fs441[3] = {0x66, 0x06, 0x0B};
    CHECK(uac_decode_feedback_rate(fs441, 3, LIBUSB_SPEED_FULL, 44100, &shift, &raw, &sr, &tag));
    CHECK(std::fabs(sr - 44100.0) < 0.5);
    CHECK(shift == 0 && std::strcmp(tag, "10.14") == 0);

    // 3. 非标 HS 固件误发每 1ms 帧计数 (48.0 << 16 = 0x00300000，比 microframe 大 8 倍)
    //    应自动识别 shift = -3 并精确锁定 48000 Hz！
    shift = 0;
    uint8_t quirkHs48k[4] = {0x00, 0x00, 0x30, 0x00};
    CHECK(uac_decode_feedback_rate(quirkHs48k, 4, LIBUSB_SPEED_HIGH, 48000, &shift, &raw, &sr, &tag));
    CHECK(std::fabs(sr - 48000.0) < 0.5);
    CHECK(shift == -3 && std::strcmp(tag, "16.16-shift") == 0);

    // 4. 异常野值应被拒绝
    uint8_t bogus[4] = {0xFF, 0xFF, 0xFF, 0x00};
    CHECK(!uac_decode_feedback_rate(bogus, 4, LIBUSB_SPEED_HIGH, 44100, &shift, &raw, &sr, &tag));

    gPassed++;
    return 0;
}

static int test_ring_buffer_bit_perfect_and_smooth_volume() {
    // 1. 24-bit packed → 3B subslot 零拷贝 Bit-Perfect 逐字节一致性验证
    {
        PcmRingBufferSource rb(180, /*fadeEnabled=*/false, /*inputSampleRate=*/96000);
        rb.onFormat(96000, 2, 3);
        rb.setVolumeDb(0.0, false, 0.0);
        CHECK(!rb.isResampling());

        std::vector<uint8_t> in(600);
        for (size_t i = 0; i < in.size(); i++) in[i] = (uint8_t)((i * 73 + 17) & 0xFF);

        size_t w = rb.write(in.data(), in.size(), PCM_ENC_24BIT, 2);
        CHECK(w == in.size());

        std::vector<uint8_t> out(600, 0);
        size_t r = rb.read(out.data(), out.size());
        CHECK(r == out.size());
        CHECK(std::memcmp(in.data(), out.data(), in.size()) == 0);
    }

    // 2. 消费者侧软件音量护耳硬钳位 + 平滑斜坡（无阶跃跳变）
    {
        PcmRingBufferSource rb(180, /*fadeEnabled=*/true, /*inputSampleRate=*/48000);
        rb.onFormat(48000, 2, 4);
        // 即使请求 0dB，护耳上限 -24dB (~0.0631) 必须硬钳位！
        rb.setVolumeDb(0.0, false, -24.0);

        const int frames = 1024;
        std::vector<int32_t> in(frames * 2, 1000000000); // ~0.466 full-scale DC
        size_t w = rb.write(reinterpret_cast<const uint8_t *>(in.data()),
                            in.size() * sizeof(int32_t), PCM_ENC_32BIT, 2);
        CHECK(w == in.size() * sizeof(int32_t));

        std::vector<int32_t> out(frames * 2, 0);
        rb.read(reinterpret_cast<uint8_t *>(out.data()), out.size() * sizeof(int32_t));

        // 淡入首帧接近 0（半余弦 S-Curve）
        CHECK(std::abs(out[0]) < 1000000);
        // 稳态末帧受 -24dB 护耳钳位（约 1e9 * 0.0631 = 6.31e7，绝不超过 7.0e7）
        int32_t steady = out[(frames - 1) * 2];
        CHECK(steady > 55000000 && steady < 70000000);
    }

    gPassed++;
    return 0;
}

static int test_sinc_resampler_44100_to_48000() {
    PcmRingBufferSource rb(250, /*fadeEnabled=*/false, /*inputSampleRate=*/44100);
    rb.onFormat(48000, 2, 4);
    rb.setVolumeDb(0.0, false, 0.0);
    CHECK(rb.isResampling());

    // 输入 4410 帧 (0.100s) 的 1000Hz 正弦波 @ 44100Hz
    const int inFrames = 4410;
    std::vector<float> in(inFrames * 2);
    for (int i = 0; i < inFrames; i++) {
        float v = 0.5f * std::sin(2.0 * 3.14159265358979323846 * 1000.0 * (double)i / 44100.0);
        in[i * 2] = v;
        in[i * 2 + 1] = v;
    }

    size_t consumed = rb.write(reinterpret_cast<const uint8_t *>(in.data()),
                               in.size() * sizeof(float), PCM_ENC_FLOAT, 2);
    CHECK(consumed == in.size() * sizeof(float));

    // 输出缓冲帧数应接近 4800 帧（误差在滤波器延迟 ~16 帧内）
    uint64_t avail = rb.bufferedFrames();
    CHECK(avail >= 4750 && avail <= 4820);

    std::vector<int32_t> out(avail * 2, 0);
    rb.read(reinterpret_cast<uint8_t *>(out.data()), out.size() * sizeof(int32_t));

    // 用过零计数校验中间稳态段的频率精确为 1000 Hz（@ 48000Hz → 每周期 48 帧）
    int start = 500, end = (int)avail - 500;
    int zeroCrossings = 0;
    for (int i = start + 1; i < end; i++) {
        if (out[(i - 1) * 2] <= 0 && out[i * 2] > 0) zeroCrossings++;
    }
    double measuredHz = (double)zeroCrossings * 48000.0 / (double)(end - start);
    CHECK(std::fabs(measuredHz - 1000.0) < 15.0);

    gPassed++;
    return 0;
}

int main() {
    if (test_uac2_topology_clock_selector_and_mixer_fu() != 0) return 1;
    if (test_uac1_continuous_range_and_volume_sentinel() != 0) return 1;
    if (test_feedback_decoder_1616_1014_and_shift_quirk() != 0) return 1;
    if (test_ring_buffer_bit_perfect_and_smooth_volume() != 0) return 1;
    if (test_sinc_resampler_44100_to_48000() != 0) return 1;
    printf("[PASS] All %d native UAC C++ unit test suites passed!\n", gPassed);
    return 0;
}
