// UAC (USB Audio Class) 1.0 / 2.0 描述符模型、拓扑回溯与硬件控制
//
// 设计依据：USB Audio Device Class Spec 1.0 / 2.0 与 Linux sound/usb/{card,stream,clock,mixer}.c
#pragma once

#include "audio_source.h"

#include <cstdint>
#include <string>
#include <vector>

#ifndef UAC_HOST_TEST
#include <libusb.h>
#else
// 宿主单元测试用的最小速度常量，避免强依赖 libusb 头文件
enum {
    LIBUSB_SPEED_UNKNOWN = 0,
    LIBUSB_SPEED_LOW     = 1,
    LIBUSB_SPEED_FULL    = 2,
    LIBUSB_SPEED_HIGH    = 3,
    LIBUSB_SPEED_SUPER   = 4,
};
#endif

// ---- USB 描述符类型 -------------------------------------------------------
static constexpr uint8_t DESCRIPTOR_CS_INTERFACE = 0x24;
static constexpr uint8_t DESCRIPTOR_CS_ENDPOINT  = 0x25;

// ---- Audio Class 子类 -----------------------------------------------------
static constexpr uint8_t SUBCLASS_AUDIOCONTROL   = 0x01;
static constexpr uint8_t SUBCLASS_AUDIOSTREAMING = 0x02;

// ---- AC 接口描述符子类型 --------------------------------------------------
static constexpr uint8_t AC_HEADER           = 0x01;
static constexpr uint8_t AC_INPUT_TERMINAL   = 0x02;
static constexpr uint8_t AC_OUTPUT_TERMINAL  = 0x03;
static constexpr uint8_t AC_MIXER_UNIT       = 0x04;
static constexpr uint8_t AC_SELECTOR_UNIT    = 0x05;
static constexpr uint8_t AC_FEATURE_UNIT     = 0x06;
static constexpr uint8_t AC_PROCESSING_UNIT  = 0x07;   // UAC1 Processing / UAC2 Effect
static constexpr uint8_t AC_EXTENSION_UNIT   = 0x08;   // UAC1 Extension / UAC2 Processing
static constexpr uint8_t AC_CLOCK_SOURCE     = 0x0A;   // UAC2 only
static constexpr uint8_t AC_CLOCK_SELECTOR   = 0x0B;   // UAC2 only
static constexpr uint8_t AC_CLOCK_MULTIPLIER = 0x0C;   // UAC2 only

// ---- Feature Unit 控制选择器 ----------------------------------------------
static constexpr uint8_t UAC_FU_MUTE_CONTROL   = 0x01;
static constexpr uint8_t UAC_FU_VOLUME_CONTROL = 0x02;

// ---- UAC1 音频控制请求码 --------------------------------------------------
static constexpr uint8_t UAC1_SET_CUR = 0x01;
static constexpr uint8_t UAC1_GET_CUR = 0x81;
static constexpr uint8_t UAC1_GET_MIN = 0x82;
static constexpr uint8_t UAC1_GET_MAX = 0x83;
static constexpr uint8_t UAC1_GET_RES = 0x84;

// ---- AS 接口描述符子类型 --------------------------------------------------
static constexpr uint8_t AS_GENERAL     = 0x01;
static constexpr uint8_t AS_FORMAT_TYPE = 0x02;
static constexpr uint8_t EP_GENERAL     = 0x01;

// ---- Format Type & Format Tags -------------------------------------------
static constexpr uint8_t  FORMAT_TYPE_I           = 0x01;
static constexpr uint16_t UAC1_FORMAT_PCM         = 0x0001;
static constexpr uint32_t UAC2_FORMAT_PCM_BIT     = 0x00000001u;
static constexpr uint32_t UAC2_FORMAT_RAW_BIT     = 0x80000000u;

// ---- UAC2 控制选择器 ------------------------------------------------------
static constexpr uint8_t UAC2_CS_CUR             = 0x01;
static constexpr uint8_t UAC2_CS_RANGE           = 0x02;
static constexpr uint8_t UAC2_SAM_FREQ_CONTROL   = 0x01;
static constexpr uint8_t UAC2_CX_SELECTOR_CONTROL = 0x01;

// ---- UAC1 端点控制选择器 --------------------------------------------------
static constexpr uint8_t UAC1_SAMPLING_FREQ_CONTROL = 0x01;

// ---- 端点 bmAttributes 位域 ----------------------------------------------
static constexpr uint8_t EP_XFER_MASK       = 0x03;
static constexpr uint8_t EP_XFER_ISO        = 0x01;
static constexpr uint8_t EP_SYNC_MASK       = 0x0C;
static constexpr uint8_t EP_SYNC_ASYNC      = 0x04;
static constexpr uint8_t EP_SYNC_ADAPTIVE   = 0x08;
static constexpr uint8_t EP_SYNC_SYNC       = 0x0C;
static constexpr uint8_t EP_USAGE_MASK      = 0x30;
static constexpr uint8_t EP_USAGE_DATA      = 0x00;
static constexpr uint8_t EP_USAGE_FEEDBACK  = 0x10;
static constexpr uint8_t EP_USAGE_IMPLICIT  = 0x20;

struct SampleFormat {
    uint8_t  bitResolution = 0;      // 有效位深，如 16 / 24 / 32
    uint8_t  subslotSize   = 0;      // 容器字节数，通常 2 / 3 / 4
    uint16_t channels      = 0;
    bool     isPcm         = true;   // 严格区分 PCM 与 DSD RAW_DATA 等非 PCM 格式
    bool     isRawData     = false;  // UAC2 bmFormats bit 31 (Native DSD 常见)
    bool     supportsSamplingFreqControl = true; // UAC1 CS_ENDPOINT bmAttributes bit 0
    bool     continuous    = false;  // tSamFreq 是连续区间还是离散列表
    std::vector<uint32_t> sampleRates;   // 离散采样率列表
    uint32_t minRate = 0, maxRate = 0;   // 连续区间
    bool     rateKnown = false;      // UAC2 若 GET_RANGE 失败则为 false
};

// AC 拓扑实体模型（用于精准绑定播放通路时钟与硬件音量单元）
struct AcInputTerminal {
    int      id            = -1;
    uint16_t terminalType  = 0;      // 0x0101 = USB Streaming
    int      assocTerminal = 0;
    int      cSourceId     = -1;     // UAC2 bCSourceID（可指向 ClockSource 或 ClockSelector）
};

struct AcOutputTerminal {
    int      id            = -1;
    uint16_t terminalType  = 0;      // 0x0300..0x03FF = Speaker / Headphones
    int      assocTerminal = 0;
    int      sourceId      = -1;
    int      cSourceId     = -1;
};

struct AcUnitNode {
    int              id      = -1;
    uint8_t          subtype = 0;
    std::vector<int> sourceIds;
};

struct AcClockSource {
    int                   id         = -1;
    uint8_t               attributes = 0;
    uint8_t               controls   = 0;
    bool                  continuous = false;
    uint32_t              minRate    = 0;
    uint32_t              maxRate    = 0;
    std::vector<uint32_t> sampleRates;
    bool                  rateKnown  = false;

    bool supportsRate(uint32_t rate) const;
};

struct AcClockSelector {
    int              id = -1;
    std::vector<int> pinClockIds;    // pin 1..N 对应的 ClockSource ID
};

// 一个 alt setting 就是一条可用的流配置
struct StreamAlt {
    int         interfaceNumber   = -1;
    int         altSetting        = 0;
    int         terminalLink      = -1;    // AS_GENERAL bTerminalLink → InputTerminal ID
    int         clockEntityId     = -1;    // 解析后的时钟实体（ClockSource 或 ClockSelector）
    int         clockSourceId     = -1;    // 默认/首个 ClockSource ID
    int         clockSelectorId   = -1;    // 若通过 ClockSelector 供电，记录其 ID
    int         dataEpAddr        = -1;
    int         dataEpMaxPacket   = 0;
    int         dataEpInterval    = 1;     // bInterval，含义随总线速度变化
    int         feedbackEpAddr    = -1;
    int         feedbackMaxPacket = 0;
    int         feedbackInterval  = 0;
    uint8_t     syncType          = 0;     // 1=async 2=adaptive 3=sync
    SampleFormat fmt;
};

// UAC Feature Unit 硬件音量能力（8.8 有符号定点，单位 1/256 dB）
struct HardwareVolumeInfo {
    bool     supported   = false;
    int      unitId      = -1;
    int      sourceId    = -1;
    bool     hasMaster   = false;
    bool     hasMute     = false;
    bool     hasMasterMute = false;
    std::vector<int> channels;      // 若 !hasMaster，记录可写声道（如 {1, 2}）
    std::vector<int> muteChannels;  // 若 !hasMasterMute，记录可静音声道
    // wIndex 编码顺序：-1 未探测 / 1 标准 (unitId<<8)|acIf / 0 反序 (acIf<<8)|unitId
    int      wIndexMode  = -1;
    int16_t  minRaw      = -15360;  // 默认 -60.0 dB
    int16_t  maxRaw      = 0;       // 默认 0.0 dB
    uint16_t resRaw      = 256;     // 默认 1.0 dB
    int16_t  curRaw      = 0;
    bool     muted       = false;

    double minDb() const { return (double)minRaw / 256.0; }
    double maxDb() const { return (double)maxRaw / 256.0; }
    double curDb() const { return (double)curRaw / 256.0; }
};

struct UacDeviceInfo {
    int      uacVersion = 0;          // 1 或 2
    int      acInterface = -1;
    int      clockSourceId = -1;      // 主播放通路 ClockSource ID
    int      clockSelectorId = -1;    // 主播放通路 ClockSelector ID（若有）
    bool     hasClockSource = false;
    int      clockSourceControls = -1;
    // UAC2 规范要求高字节为 Entity ID、低字节为 acInterface：
    //   -1 未探测 / 1 = 标准 (eid<<8)|acIf / 0 = 反序兼容 (acIf<<8)|eid
    int      clockIndexMode = -1;
    int      speed = 0;               // libusb_speed
    uint16_t vid = 0, pid = 0;
    std::string productName;
    std::string manufacturerName;
    std::string serialNumber;

    // 拓扑实体表
    std::vector<AcInputTerminal>    inputTerminals;
    std::vector<AcOutputTerminal>   outputTerminals;
    std::vector<AcUnitNode>         unitNodes;
    std::vector<AcClockSource>      clockSources;
    std::vector<AcClockSelector>    clockSelectors;
    std::vector<HardwareVolumeInfo> candidateFus;

    HardwareVolumeInfo     hwVol;
    std::vector<StreamAlt> alts;

    // 便于 UI 展示：把所有 PCM alt 支持的采样率去重合并
    std::vector<uint32_t> allSampleRates() const;

    // 辅助拓扑查询
    const AcClockSource   *findClockSource(int id) const;
    AcClockSource         *findClockSource(int id);
    const AcClockSelector *findClockSelector(int id) const;
};

// ---- 纯解析与计算工具（可在宿主单元测试直接验证） --------------------------

// bInterval + 总线速度 → 每包间隔微秒数
int uac_interval_us(int speed, int bInterval);

// 解析 AC 接口 extra 描述符块，填充 info 的拓扑表与 candidateFus
void uac_parse_ac_extra(const uint8_t *extra, int extraLen, UacDeviceInfo *info);

// 解析单个 AS 接口 alt setting 的 extra 描述符块，填充 alt.terminalLink / alt.fmt
bool uac_parse_as_extra(const uint8_t *extra, int extraLen, int uacVersion, StreamAlt *alt);

// 解析 AS 端点级 class-specific 描述符（UAC1 采样率控制位）
void uac_parse_ep_extra(const uint8_t *extra, int extraLen, StreamAlt *alt);

// 基于 AC 拓扑图解析播放链路上的最优 Feature Unit 与各 alt 对应的时钟实体
void uac_resolve_topology(UacDeviceInfo *info);

// 解析 UAC2 Clock Source GET_RANGE 原始字节流到采样率列表
bool uac_parse_clock_range_buf(const uint8_t *buf, int len,
                               std::vector<uint32_t> *rates,
                               bool *continuous, uint32_t *minRate, uint32_t *maxRate);

// 解析 UAC2 Feature Unit GET_RANGE 原始字节流，自动跳过 0x8000 (-128dB) 静音占位区间
bool uac_parse_volume_range_buf(const uint8_t *buf, int len,
                                int16_t *outMin, int16_t *outMax, uint16_t *outRes);

// 校验 alt setting 的 wMaxPacketSize 是否足够容纳目标采样率（含 +1 帧异步冗余）
bool uac_alt_fits_bandwidth(const StreamAlt &alt, int speed, uint32_t rate);

// 根据拓扑为某个 (alt, rate) 找到对应的 (clockSourceId, selectorId, selectorPin1Based)
bool uac_pick_clock_for_rate(const UacDeviceInfo &info, const StreamAlt &alt, uint32_t rate,
                             int *outClockSourceId, int *outSelectorId, int *outSelectorPin);

// 按探测到的顺序拼 wIndex（mode == 1 标准 (eid<<8)|acIf；mode == 0 反序 (acIf<<8)|eid）
uint16_t uac_make_entity_windex(int entityId, int acInterface, int mode);

// 把 info 序列化成 JSON 字符串（给 Kotlin 侧诊断页用）
std::string uac_info_to_json(const UacDeviceInfo &info);

#ifndef UAC_HOST_TEST
// ---- libusb 交互接口 ------------------------------------------------------

bool uac_parse_device(libusb_device_handle *handle, UacDeviceInfo *info, std::string *err);

bool uac_claim_interfaces(libusb_device_handle *handle, const UacDeviceInfo &info,
                          std::string *err);
void uac_release_interfaces(libusb_device_handle *handle, const UacDeviceInfo &info);

// claim 之后调用：查询全部时钟源支持的采样率并回填到各个 StreamAlt
void uac_refresh_rates(libusb_device_handle *handle, UacDeviceInfo *info);

// claim 之后调用：探测 Feature Unit 硬件音量范围、静音能力与 wIndex 顺序
bool uac_probe_hardware_volume(libusb_device_handle *handle, UacDeviceInfo *info);

// 设置 DAC 硬件音量与真实 UAC_FU_MUTE_CONTROL 静音状态（单位 dB，8.8 定点）
bool uac_set_hardware_volume_db(libusb_device_handle *handle, UacDeviceInfo *info,
                                double db, bool mute);

void uac_diagnose_clock(libusb_device_handle *handle, const UacDeviceInfo &info);

struct UacDeviceEntry {
    uint16_t vid = 0, pid = 0;
    int      busNumber = 0, deviceAddress = 0;
    std::string productName;
    std::string manufacturerName;
};
std::vector<UacDeviceEntry> uac_enumerate(libusb_context *ctx);
#endif
