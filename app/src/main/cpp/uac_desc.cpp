#include "uac_desc.h"

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <queue>
#include <set>

// ---------------------------------------------------------------------------
// 基础二进制读取与字符串工具
// ---------------------------------------------------------------------------

static uint16_t rd16(const uint8_t *p) { return (uint16_t)(p[0] | (p[1] << 8)); }
static uint32_t rd24(const uint8_t *p) {
    return (uint32_t)p[0] | ((uint32_t)p[1] << 8) | ((uint32_t)p[2] << 16);
}
static uint32_t rd32(const uint8_t *p) {
    return (uint32_t)p[0] | ((uint32_t)p[1] << 8) | ((uint32_t)p[2] << 16) | ((uint32_t)p[3] << 24);
}

static std::string json_escape(const std::string &s) {
    std::string o;
    o.reserve(s.size() + 8);
    for (char c : s) {
        switch (c) {
            case '"':  o += "\\\""; break;
            case '\\': o += "\\\\"; break;
            case '\n': o += "\\n";  break;
            case '\r': o += "\\r";  break;
            case '\t': o += "\\t";  break;
            default:
                if ((unsigned char)c < 0x20) {
                    char b[8];
                    snprintf(b, sizeof(b), "\\u%04x", (unsigned char)c);
                    o += b;
                } else {
                    o += c;
                }
        }
    }
    return o;
}

#ifndef UAC_HOST_TEST
static std::string hexdump(const uint8_t *p, int n, int maxBytes = 320) {
    std::string s;
    char b[4];
    int lim = n < maxBytes ? n : maxBytes;
    for (int i = 0; i < lim; i++) {
        snprintf(b, sizeof(b), "%02x", p[i]);
        s += b;
        if (i + 1 < lim) s += ' ';
    }
    if (n > lim) s += " ...";
    return s;
}
#endif

struct CsDesc {
    uint8_t        type;      // 0x24 / 0x25
    uint8_t        subtype;
    const uint8_t *body;      // 指向 bDescriptorSubtype 之后第一个字节
    int            bodyLen;
};

template <typename F>
static void for_each_cs(const uint8_t *extra, int extraLen, F fn) {
    int off = 0;
    while (extra && off + 3 <= extraLen) {
        uint8_t len = extra[off];
        if (len < 3 || off + len > extraLen) break;
        uint8_t type = extra[off + 1];
        if (type == DESCRIPTOR_CS_INTERFACE || type == DESCRIPTOR_CS_ENDPOINT) {
            fn(CsDesc{type, extra[off + 2], extra + off + 3, (int)len - 3});
        }
        off += len;
    }
}

uint16_t uac_make_entity_windex(int entityId, int acInterface, int mode) {
    const uint16_t eid  = (uint16_t)(entityId & 0xFF);
    const uint16_t acif = (uint16_t)(acInterface & 0xFF);
    // mode == 1 (默认标准 UAC2): 高字节 EntityID，低字节 acInterface
    // mode == 0 (非标兼容):     高字节 acInterface，低字节 EntityID
    if (mode == 0) return (uint16_t)((acif << 8) | eid);
    return (uint16_t)((eid << 8) | acif);
}

int uac_interval_us(int speed, int bInterval) {
    if (bInterval < 1) bInterval = 1;
    if (speed == LIBUSB_SPEED_HIGH || speed == LIBUSB_SPEED_SUPER) {
        int shift = bInterval - 1;
        if (shift > 4) shift = 4;      // 上限 16 microframes = 2ms
        return 125 * (1 << shift);
    }
    if (speed == LIBUSB_SPEED_FULL || speed == LIBUSB_SPEED_LOW) {
        return bInterval * 1000;
    }
    return 125;
}

bool AcClockSource::supportsRate(uint32_t rate) const {
    if (continuous && rate >= minRate && rate <= maxRate) return true;
    if (!rateKnown) return true;
    return std::find(sampleRates.begin(), sampleRates.end(), rate) != sampleRates.end();
}

const AcClockSource *UacDeviceInfo::findClockSource(int id) const {
    for (const auto &cs : clockSources) {
        if (cs.id == id) return &cs;
    }
    return nullptr;
}

AcClockSource *UacDeviceInfo::findClockSource(int id) {
    for (auto &cs : clockSources) {
        if (cs.id == id) return &cs;
    }
    return nullptr;
}

const AcClockSelector *UacDeviceInfo::findClockSelector(int id) const {
    for (const auto &cx : clockSelectors) {
        if (cx.id == id) return &cx;
    }
    return nullptr;
}

// ---------------------------------------------------------------------------
// 纯解析：AC 拓扑 / AS 描述符 / 范围解析 / 带宽校验
// ---------------------------------------------------------------------------

void uac_parse_ac_extra(const uint8_t *extra, int extraLen, UacDeviceInfo *info) {
    if (!extra || extraLen <= 0 || !info) return;

    // 第一遍先读 AC_HEADER 确定 uacVersion（避免部分描述符顺序乱导致解析错版本）
    for_each_cs(extra, extraLen, [&](const CsDesc &cs) {
        if (cs.type == DESCRIPTOR_CS_INTERFACE && cs.subtype == AC_HEADER && cs.bodyLen >= 2) {
            uint16_t bcd = rd16(cs.body);
            info->uacVersion = (bcd >= 0x0200) ? 2 : 1;
            LOGI("AC Header: bcdADC=0x%04x → UAC%d", bcd, info->uacVersion);
        }
    });

    for_each_cs(extra, extraLen, [&](const CsDesc &cs) {
        if (cs.type != DESCRIPTOR_CS_INTERFACE) return;

        if (cs.subtype == AC_INPUT_TERMINAL && cs.bodyLen >= 4) {
            AcInputTerminal it;
            it.id            = cs.body[0];
            it.terminalType  = rd16(cs.body + 1);
            it.assocTerminal = cs.body[3];
            // UAC2 Input Terminal: [0]bTerminalID [1..2]wTerminalType [3]bAssocTerminal [4]bCSourceID
            if (info->uacVersion >= 2 && cs.bodyLen >= 5) {
                it.cSourceId = cs.body[4];
            }
            info->inputTerminals.push_back(it);
            LOGI("Input Terminal: id=%d type=0x%04x cSrc=%d", it.id, it.terminalType, it.cSourceId);
        } else if (cs.subtype == AC_OUTPUT_TERMINAL && cs.bodyLen >= 5) {
            AcOutputTerminal ot;
            ot.id            = cs.body[0];
            ot.terminalType  = rd16(cs.body + 1);
            ot.assocTerminal = cs.body[3];
            ot.sourceId      = cs.body[4];
            if (info->uacVersion >= 2 && cs.bodyLen >= 6) {
                ot.cSourceId = cs.body[5];
            }
            info->outputTerminals.push_back(ot);
            LOGI("Output Terminal: id=%d type=0x%04x src=%d cSrc=%d",
                 ot.id, ot.terminalType, ot.sourceId, ot.cSourceId);
        } else if ((cs.subtype == AC_MIXER_UNIT || cs.subtype == AC_SELECTOR_UNIT) && cs.bodyLen >= 2) {
            AcUnitNode node;
            node.id      = cs.body[0];
            node.subtype = cs.subtype;
            int nPins = cs.body[1];
            for (int p = 0; p < nPins && (2 + p) < cs.bodyLen; p++) {
                node.sourceIds.push_back(cs.body[2 + p]);
            }
            info->unitNodes.push_back(node);
            LOGI("AC Unit(0x%02x): id=%d pins=%zu", cs.subtype, node.id, node.sourceIds.size());
        } else if ((cs.subtype == AC_PROCESSING_UNIT || cs.subtype == AC_EXTENSION_UNIT) && cs.bodyLen >= 4) {
            AcUnitNode node;
            node.id      = cs.body[0];
            node.subtype = cs.subtype;
            // Processing/Extension: [0]bUnitID [1..2]wProcessType/wExtensionCode [3]bNrInPins [4..]baSourceID
            int nPins = cs.body[3];
            if (nPins > 0 && 4 + nPins <= cs.bodyLen) {
                for (int p = 0; p < nPins; p++) node.sourceIds.push_back(cs.body[4 + p]);
            } else if (cs.bodyLen >= 2) {
                // UAC2 Effect Unit: [0]bUnitID [1..2]wEffectType [3]bSourceID
                node.sourceIds.push_back(cs.body[3]);
            }
            info->unitNodes.push_back(node);
        } else if (cs.subtype == AC_FEATURE_UNIT && cs.bodyLen >= 4) {
            HardwareVolumeInfo fu;
            fu.unitId   = cs.body[0];
            fu.sourceId = cs.body[1];

            AcUnitNode node;
            node.id      = fu.unitId;
            node.subtype = AC_FEATURE_UNIT;
            node.sourceIds.push_back(fu.sourceId);
            info->unitNodes.push_back(node);

            if (info->uacVersion >= 2) {
                // UAC2 Feature Unit: bUnitID(1) bSourceID(1) bmaControls[0..N](4 each) iFeature(1)
                int numCh = (cs.bodyLen - 3) / 4;
                for (int ch = 0; ch < numCh; ch++) {
                    uint32_t bm = rd32(cs.body + 2 + ch * 4);
                    // UAC2 每个控制占 2 bit：01=RO, 11=RW；只有 RW (0x03) 或非零有效
                    uint32_t muteBits = (bm & 0x03u);
                    uint32_t volBits  = ((bm >> 2) & 0x03u);
                    if (muteBits == 0x03u || muteBits == 0x01u) {
                        if (ch == 0) {
                            fu.hasMute = true;
                            fu.hasMasterMute = true;
                        } else {
                            fu.hasMute = true;
                            fu.muteChannels.push_back(ch);
                        }
                    }
                    if (volBits == 0x03u || volBits == 0x01u) {
                        if (ch == 0) fu.hasMaster = true;
                        else fu.channels.push_back(ch);
                    }
                }
            } else {
                // UAC1 Feature Unit: bUnitID(1) bSourceID(1) bControlSize(1) bmaControls[0..N] iFeature(1)
                int ctrlSize = cs.body[2];
                if (ctrlSize >= 1 && ctrlSize <= 4 && cs.bodyLen >= 4 + ctrlSize) {
                    int numCh = (cs.bodyLen - 4) / ctrlSize;
                    for (int ch = 0; ch < numCh; ch++) {
                        uint32_t bm = cs.body[3 + ch * ctrlSize];
                        if (ctrlSize >= 2) bm |= ((uint32_t)cs.body[3 + ch * ctrlSize + 1] << 8);
                        if (bm & 0x01u) {
                            fu.hasMute = true;
                            if (ch == 0) fu.hasMasterMute = true;
                            else fu.muteChannels.push_back(ch);
                        }
                        if (bm & 0x02u) {
                            if (ch == 0) fu.hasMaster = true;
                            else fu.channels.push_back(ch);
                        }
                    }
                }
            }
            LOGI("Feature Unit: id=%d src=%d masterVol=%d chVol=%zu mute=%d(master=%d)",
                 fu.unitId, fu.sourceId, fu.hasMaster ? 1 : 0, fu.channels.size(),
                 fu.hasMute ? 1 : 0, fu.hasMasterMute ? 1 : 0);
            if (fu.hasMaster || !fu.channels.empty()) {
                info->candidateFus.push_back(fu);
            }
        } else if (cs.subtype == AC_CLOCK_SOURCE && cs.bodyLen >= 1) {
            AcClockSource csrc;
            csrc.id         = cs.body[0];
            csrc.attributes = (cs.bodyLen >= 2) ? cs.body[1] : 0;
            csrc.controls   = (cs.bodyLen >= 3) ? cs.body[2] : 0;
            info->clockSources.push_back(csrc);
            info->hasClockSource = true;
            LOGI("Clock Source: id=%d bmAttributes=0x%02x bmControls=0x%02x",
                 csrc.id, csrc.attributes, csrc.controls);
        } else if (cs.subtype == AC_CLOCK_SELECTOR && cs.bodyLen >= 2) {
            AcClockSelector cx;
            cx.id = cs.body[0];
            int nPins = cs.body[1];
            for (int p = 0; p < nPins && (2 + p) < cs.bodyLen; p++) {
                cx.pinClockIds.push_back(cs.body[2 + p]);
            }
            info->clockSelectors.push_back(cx);
            LOGI("Clock Selector: id=%d pins=%zu", cx.id, cx.pinClockIds.size());
        }
    });

    if (info->uacVersion == 0) {
        info->uacVersion = info->hasClockSource ? 2 : 1;
    }
}

bool uac_parse_as_extra(const uint8_t *extra, int extraLen, int uacVersion, StreamAlt *alt) {
    if (!extra || extraLen <= 0 || !alt) return false;
    bool sawFormat = false;
    bool sawGeneral = false;

    for_each_cs(extra, extraLen, [&](const CsDesc &cs) {
        if (cs.type != DESCRIPTOR_CS_INTERFACE) return;

        if (cs.subtype == AS_GENERAL && cs.bodyLen >= 1) {
            sawGeneral = true;
            alt->terminalLink = cs.body[0];
            if (uacVersion >= 2) {
                // UAC2 AS_GENERAL:
                // [0]bTerminalLink [1]bmControls [2]bFormatType [3..6]bmFormats [7]bNrChannels
                if (cs.bodyLen >= 7) {
                    uint32_t bmFormats = rd32(cs.body + 3);
                    uint8_t  fmtType   = cs.body[2];
                    alt->fmt.isPcm     = (fmtType == FORMAT_TYPE_I) && ((bmFormats & UAC2_FORMAT_PCM_BIT) != 0);
                    alt->fmt.isRawData = (bmFormats & UAC2_FORMAT_RAW_BIT) != 0;
                    if (!alt->fmt.isPcm) {
                        LOGI("UAC2 AS_GENERAL 非 PCM 格式: fmtType=%u bmFormats=0x%08x (rawData=%d)",
                             fmtType, bmFormats, alt->fmt.isRawData ? 1 : 0);
                    }
                }
                if (cs.bodyLen >= 8) {
                    alt->fmt.channels = cs.body[7];
                }
            } else {
                // UAC1 AS_GENERAL: [0]bTerminalLink [1]bDelay [2..3]wFormatTag
                if (cs.bodyLen >= 4) {
                    uint16_t tag = rd16(cs.body + 2);
                    alt->fmt.isPcm = (tag == UAC1_FORMAT_PCM);
                    if (!alt->fmt.isPcm) {
                        LOGI("UAC1 AS_GENERAL 非 PCM 格式: wFormatTag=0x%04x", tag);
                    }
                }
            }
        } else if (cs.subtype == AS_FORMAT_TYPE && cs.bodyLen >= 1) {
            if (cs.body[0] != FORMAT_TYPE_I) {
                LOGW("跳过非 Format Type I (bFormatType=%u)", cs.body[0]);
                return;
            }
            if (uacVersion >= 2) {
                // UAC2 Format Type I: [0]bFormatType [1]bSubslotSize [2]bBitResolution
                if (cs.bodyLen >= 3) {
                    alt->fmt.subslotSize   = cs.body[1];
                    alt->fmt.bitResolution = cs.body[2];
                    sawFormat = true;
                }
            } else {
                // UAC1 Format Type I:
                // [0]bFormatType [1]bNrChannels [2]bSubframeSize [3]bBitResolution [4]bSamFreqType
                if (cs.bodyLen >= 5) {
                    alt->fmt.channels      = cs.body[1];
                    alt->fmt.subslotSize   = cs.body[2];
                    alt->fmt.bitResolution = cs.body[3];
                    uint8_t nFreq          = cs.body[4];
                    if (nFreq == 0) {
                        // 连续区间: tLowerSamFreq(3B) + tUpperSamFreq(3B)
                        if (cs.bodyLen >= 5 + 6) {
                            uint32_t lo = rd24(cs.body + 5);
                            uint32_t hi = rd24(cs.body + 8);
                            if (lo > 0 && hi >= lo) {
                                alt->fmt.continuous = true;
                                alt->fmt.minRate    = lo;
                                alt->fmt.maxRate    = hi;
                                alt->fmt.rateKnown  = true;
                            }
                        }
                    } else if (cs.bodyLen >= 5 + nFreq * 3) {
                        for (int k = 0; k < nFreq; k++) {
                            uint32_t f = rd24(cs.body + 5 + k * 3);
                            if (f > 0) alt->fmt.sampleRates.push_back(f);
                        }
                        std::sort(alt->fmt.sampleRates.begin(), alt->fmt.sampleRates.end());
                        alt->fmt.sampleRates.erase(
                                std::unique(alt->fmt.sampleRates.begin(), alt->fmt.sampleRates.end()),
                                alt->fmt.sampleRates.end());
                        alt->fmt.rateKnown = !alt->fmt.sampleRates.empty();
                    }
                    sawFormat = true;
                }
            }
        }
    });

    (void)sawGeneral;
    return sawFormat;
}

void uac_parse_ep_extra(const uint8_t *extra, int extraLen, StreamAlt *alt) {
    if (!extra || extraLen <= 0 || !alt) return;
    for_each_cs(extra, extraLen, [&](const CsDesc &cs) {
        if (cs.type == DESCRIPTOR_CS_ENDPOINT && cs.subtype == EP_GENERAL && cs.bodyLen >= 1) {
            alt->fmt.supportsSamplingFreqControl = (cs.body[0] & 0x01u) != 0;
        }
    });
}

void uac_resolve_topology(UacDeviceInfo *info) {
    if (!info) return;

    // 1. 多跳 BFS 回溯：从播放 Output Terminal (0x0300..0x03FF) 向上查找播放通路 Feature Unit
    if (!info->candidateFus.empty()) {
        const HardwareVolumeInfo *chosen = nullptr;
        for (const auto &ot : info->outputTerminals) {
            if ((ot.terminalType & 0xFF00) != 0x0300) continue;
            std::queue<int> q;
            std::set<int> visited;
            if (ot.sourceId >= 0) {
                q.push(ot.sourceId);
                visited.insert(ot.sourceId);
            }
            while (!q.empty() && !chosen) {
                int cur = q.front();
                q.pop();
                for (const auto &fu : info->candidateFus) {
                    if (fu.unitId == cur) {
                        chosen = &fu;
                        break;
                    }
                }
                if (chosen) break;
                for (const auto &node : info->unitNodes) {
                    if (node.id == cur) {
                        for (int src : node.sourceIds) {
                            if (src >= 0 && visited.insert(src).second) {
                                q.push(src);
                            }
                        }
                    }
                }
            }
            if (chosen) break;
        }
        // 兜底：选连向 USB Streaming (0x0101) Input Terminal 的 Feature Unit
        if (!chosen) {
            for (const auto &fu : info->candidateFus) {
                for (const auto &it : info->inputTerminals) {
                    if (it.terminalType == 0x0101 && fu.sourceId == it.id) {
                        chosen = &fu;
                        break;
                    }
                }
                if (chosen) break;
            }
        }
        if (!chosen) chosen = &info->candidateFus.front();
        info->hwVol = *chosen;
    }

    // 2. 为每个 StreamAlt 关联精准时钟实体（ClockSource 或 ClockSelector）
    auto resolveClockEntity = [&](int entityId, int *outClockSrcId, int *outSelectorId) {
        *outClockSrcId = -1;
        *outSelectorId = -1;
        if (entityId < 0) return;
        if (const auto *cx = info->findClockSelector(entityId)) {
            *outSelectorId = cx->id;
            if (!cx->pinClockIds.empty()) *outClockSrcId = cx->pinClockIds.front();
        } else if (const auto *cs = info->findClockSource(entityId)) {
            *outClockSrcId = cs->id;
        }
    };

    int primaryClockSrc = -1;
    int primaryClockSel = -1;

    for (auto &alt : info->alts) {
        int clockEnt = -1;
        if (alt.terminalLink >= 0) {
            for (const auto &it : info->inputTerminals) {
                if (it.id == alt.terminalLink && it.cSourceId >= 0) {
                    clockEnt = it.cSourceId;
                    break;
                }
            }
        }
        if (clockEnt < 0) {
            // 尝试 USB Streaming (0x0101) Input Terminal
            for (const auto &it : info->inputTerminals) {
                if (it.terminalType == 0x0101 && it.cSourceId >= 0) {
                    clockEnt = it.cSourceId;
                    break;
                }
            }
        }
        if (clockEnt < 0 && !info->clockSelectors.empty()) {
            clockEnt = info->clockSelectors.front().id;
        }
        if (clockEnt < 0 && !info->clockSources.empty()) {
            clockEnt = info->clockSources.front().id;
        }

        alt.clockEntityId = clockEnt;
        resolveClockEntity(clockEnt, &alt.clockSourceId, &alt.clockSelectorId);

        if (alt.fmt.isPcm && primaryClockSrc < 0 && alt.clockSourceId >= 0) {
            primaryClockSrc = alt.clockSourceId;
            primaryClockSel = alt.clockSelectorId;
        }
    }

    if (primaryClockSrc < 0 && !info->clockSources.empty()) {
        primaryClockSrc = info->clockSources.front().id;
    }
    if (primaryClockSel < 0 && !info->clockSelectors.empty()) {
        primaryClockSel = info->clockSelectors.front().id;
    }

    info->clockSourceId   = primaryClockSrc;
    info->clockSelectorId = primaryClockSel;
    if (const auto *cs = info->findClockSource(primaryClockSrc)) {
        info->clockSourceControls = cs->controls;
    }
}

bool uac_parse_clock_range_buf(const uint8_t *buf, int len,
                               std::vector<uint32_t> *rates,
                               bool *continuous, uint32_t *minRate, uint32_t *maxRate) {
    if (!buf || len < 2 || !rates || !continuous || !minRate || !maxRate) return false;

    uint16_t n = rd16(buf);
    if (n == 0) return false;
    const int maxFit = (len - 2) / 12;
    if ((int)n > maxFit) n = (uint16_t)maxFit;
    if (n == 0) return false;

    rates->clear();
    *continuous = false;
    *minRate = 0;
    *maxRate = 0;

    for (int i = 0; i < n; i++) {
        const uint8_t *p = buf + 2 + i * 12;
        uint32_t dmin = rd32(p);
        uint32_t dmax = rd32(p + 4);
        uint32_t dres = rd32(p + 8);
        if (dmin == 0 || dmax < dmin) continue;
        if (dmin == dmax) {
            rates->push_back(dmin);
        } else if (dres == 0) {
            *continuous = true;
            if (*minRate == 0 || dmin < *minRate) *minRate = dmin;
            if (dmax > *maxRate) *maxRate = dmax;
        } else {
            for (uint32_t f = dmin; f <= dmax && rates->size() < 64; f += dres) {
                rates->push_back(f);
            }
        }
    }
    std::sort(rates->begin(), rates->end());
    rates->erase(std::unique(rates->begin(), rates->end()), rates->end());
    return !rates->empty() || *continuous;
}

bool uac_parse_volume_range_buf(const uint8_t *buf, int len,
                                int16_t *outMin, int16_t *outMax, uint16_t *outRes) {
    if (!buf || len < 8 || !outMin || !outMax || !outRes) return false;
    uint16_t n = rd16(buf);
    int maxFit = (len - 2) / 6;
    if ((int)n > maxFit) n = (uint16_t)maxFit;
    if (n == 0) return false;

    bool found = false;
    int16_t minV = 0;
    int16_t maxV = 0;
    uint16_t resV = 256;

    for (int i = 0; i < n; i++) {
        const uint8_t *p = buf + 2 + i * 6;
        int16_t lo = (int16_t)rd16(p);
        int16_t hi = (int16_t)rd16(p + 2);
        uint16_t r = rd16(p + 4);
        // 跳过 UAC 规范静音占位单点区间 0x8000 (-128dB)，避免拉偏有效步进对齐
        if (lo == (int16_t)0x8000 && hi == (int16_t)0x8000 && n > 1) continue;
        if (lo == (int16_t)0x8000 && hi > lo) {
            // 部分固件把静音下限合并在单区间内，如果跨度正常则收窄到合理下限 -96dB
            lo = (int16_t)(-96 * 256);
        }
        if (!found) {
            minV = lo;
            maxV = hi;
            resV = (r > 0) ? r : 256;
            found = true;
        } else {
            if (lo < minV) minV = lo;
            if (hi > maxV) maxV = hi;
            if (r > 0 && r < resV) resV = r;
        }
    }

    if (!found || maxV <= minV) return false;
    *outMin = minV;
    *outMax = maxV;
    *outRes = resV;
    return true;
}

bool uac_alt_fits_bandwidth(const StreamAlt &alt, int speed, uint32_t rate) {
    if (alt.dataEpMaxPacket <= 0 || alt.fmt.channels == 0 || alt.fmt.subslotSize == 0) {
        return false;
    }
    const int intervalUs = uac_interval_us(speed, alt.dataEpInterval);
    const double exactFrames = (double)rate * (double)intervalUs / 1000000.0;
    // 异步反馈可能上浮 +1 帧（约 +1~2%），须预留至少 ceil(exactFrames) + 1 帧空间
    const int neededFrames = (int)std::ceil(exactFrames) + 1;
    const int neededBytes  = neededFrames * (int)alt.fmt.channels * (int)alt.fmt.subslotSize;
    return neededBytes <= alt.dataEpMaxPacket;
}

bool uac_pick_clock_for_rate(const UacDeviceInfo &info, const StreamAlt &alt, uint32_t rate,
                             int *outClockSourceId, int *outSelectorId, int *outSelectorPin) {
    if (outClockSourceId) *outClockSourceId = -1;
    if (outSelectorId)    *outSelectorId    = -1;
    if (outSelectorPin)   *outSelectorPin   = -1;

    if (alt.clockSelectorId >= 0) {
        if (const auto *cx = info.findClockSelector(alt.clockSelectorId)) {
            for (size_t i = 0; i < cx->pinClockIds.size(); i++) {
                int cid = cx->pinClockIds[i];
                const auto *cs = info.findClockSource(cid);
                if (cs && cs->supportsRate(rate)) {
                    if (outClockSourceId) *outClockSourceId = cid;
                    if (outSelectorId)    *outSelectorId    = cx->id;
                    if (outSelectorPin)   *outSelectorPin   = (int)(i + 1); // 1-based pin
                    return true;
                }
            }
            if (!cx->pinClockIds.empty()) {
                if (outClockSourceId) *outClockSourceId = cx->pinClockIds.front();
                if (outSelectorId)    *outSelectorId    = cx->id;
                if (outSelectorPin)   *outSelectorPin   = 1;
                return true;
            }
        }
    }

    int cid = (alt.clockSourceId >= 0) ? alt.clockSourceId : info.clockSourceId;
    if (cid >= 0) {
        if (outClockSourceId) *outClockSourceId = cid;
        return true;
    }
    return false;
}

std::vector<uint32_t> UacDeviceInfo::allSampleRates() const {
    std::vector<uint32_t> v;
    for (const auto &a : alts) {
        if (!a.fmt.isPcm) continue;
        for (uint32_t r : a.fmt.sampleRates) {
            if (uac_alt_fits_bandwidth(a, speed, r)) v.push_back(r);
        }
        if (a.fmt.continuous) {
            for (uint32_t r : {44100u, 48000u, 88200u, 96000u, 176400u, 192000u,
                               352800u, 384000u}) {
                if (r >= a.fmt.minRate && r <= a.fmt.maxRate && uac_alt_fits_bandwidth(a, speed, r)) {
                    v.push_back(r);
                }
            }
        }
    }
    std::sort(v.begin(), v.end());
    v.erase(std::unique(v.begin(), v.end()), v.end());

    if (v.empty()) {
        // 兜底：若时钟不可读或带宽字段偏紧，保留全部上报列表或标准列表
        for (const auto &a : alts) {
            if (!a.fmt.isPcm) continue;
            for (uint32_t r : a.fmt.sampleRates) v.push_back(r);
        }
        std::sort(v.begin(), v.end());
        v.erase(std::unique(v.begin(), v.end()), v.end());
    }
    if (v.empty()) {
        v = {44100, 48000, 88200, 96000, 176400, 192000, 352800, 384000};
    }
    return v;
}

std::string uac_info_to_json(const UacDeviceInfo &info) {
    char head[1024];
    snprintf(head, sizeof(head),
             "{\"uacVersion\":%d,\"vid\":\"0x%04X\",\"pid\":\"0x%04X\","
             "\"product\":\"%s\",\"manufacturer\":\"%s\",\"serial\":\"%s\","
             "\"acInterface\":%d,\"clockSourceId\":%d,\"clockSelectorId\":%d,\"hasClockSource\":%s,"
             "\"hasHwVol\":%s,\"hasHwMute\":%s,\"hwVolUnitId\":%d,\"hwVolMinDb\":%.2f,\"hwVolMaxDb\":%.2f,"
             "\"speed\":%d,\"alts\":[",
             info.uacVersion, info.vid, info.pid,
             json_escape(info.productName).c_str(),
             json_escape(info.manufacturerName).c_str(),
             json_escape(info.serialNumber).c_str(),
             info.acInterface, info.clockSourceId, info.clockSelectorId,
             info.hasClockSource ? "true" : "false",
             info.hwVol.supported ? "true" : "false",
             info.hwVol.hasMute ? "true" : "false",
             info.hwVol.unitId,
             info.hwVol.minDb(),
             info.hwVol.maxDb(),
             info.speed);

    std::string s = head;
    for (size_t i = 0; i < info.alts.size(); i++) {
        const auto &a = info.alts[i];
        char b[768];
        snprintf(b, sizeof(b),
                 "%s{\"iface\":%d,\"alt\":%d,\"ep\":\"0x%02X\",\"maxPacket\":%d,"
                 "\"interval\":%d,\"intervalUs\":%d,"
                 "\"feedbackEp\":\"0x%02X\",\"feedbackMaxPacket\":%d,"
                 "\"syncType\":%d,\"bits\":%u,\"subslot\":%u,\"channels\":%u,"
                 "\"isPcm\":%s,\"isRawData\":%s,\"clockSourceId\":%d,\"clockSelectorId\":%d,"
                 "\"continuous\":%s,\"minRate\":%u,\"maxRate\":%u,\"rates\":[",
                 i ? "," : "", a.interfaceNumber, a.altSetting, a.dataEpAddr,
                 a.dataEpMaxPacket, a.dataEpInterval,
                 uac_interval_us(info.speed, a.dataEpInterval),
                 a.feedbackEpAddr, a.feedbackMaxPacket,
                 a.syncType, a.fmt.bitResolution, a.fmt.subslotSize, a.fmt.channels,
                 a.fmt.isPcm ? "true" : "false", a.fmt.isRawData ? "true" : "false",
                 a.clockSourceId, a.clockSelectorId,
                 a.fmt.continuous ? "true" : "false", a.fmt.minRate, a.fmt.maxRate);
        s += b;
        for (size_t k = 0; k < a.fmt.sampleRates.size(); k++) {
            s += (k ? "," : "");
            s += std::to_string(a.fmt.sampleRates[k]);
        }
        s += "]}";
    }
    s += "]}";
    return s;
}

#ifndef UAC_HOST_TEST
// ---------------------------------------------------------------------------
// libusb 设备读取、时钟控制与硬件音量
// ---------------------------------------------------------------------------

static std::string read_string(libusb_device_handle *h, uint8_t idx) {
    if (idx == 0) return {};
    unsigned char buf[256] = {0};
    int n = libusb_get_string_descriptor_ascii(h, idx, buf, sizeof(buf) - 1);
    if (n <= 0) return {};
    return std::string((char *)buf, (size_t)n);
}

// 优先探测 UAC2 标准顺序 (EntityID<<8)|acIf (mode=1)，失败再回退反序 (acIf<<8)|EntityID (mode=0)
static int detect_clock_index_mode(libusb_device_handle *h, UacDeviceInfo *info, int clockId) {
    if (clockId < 0) return -1;
    uint8_t buf[8] = {0};

    uint16_t stdIdx = uac_make_entity_windex(clockId, info->acInterface, 1);
    int r = libusb_control_transfer(h, 0xA1, UAC2_CS_CUR,
                                    (uint16_t)(UAC2_SAM_FREQ_CONTROL << 8),
                                    stdIdx, buf, 4, 800);
    if (r >= 4) {
        info->clockIndexMode = 1;
        LOGI("时钟 wIndex 命中 UAC2 标准序 0x%04x (eid=%d<<8|acIf=%d)，当前 %u Hz",
             stdIdx, clockId, info->acInterface, rd32(buf));
        return 1;
    }

    uint16_t revIdx = uac_make_entity_windex(clockId, info->acInterface, 0);
    if (revIdx != stdIdx) {
        r = libusb_control_transfer(h, 0xA1, UAC2_CS_CUR,
                                    (uint16_t)(UAC2_SAM_FREQ_CONTROL << 8),
                                    revIdx, buf, 4, 800);
        if (r >= 4) {
            info->clockIndexMode = 0;
            LOGI("时钟 wIndex 命中兼容反序 0x%04x (acIf=%d<<8|eid=%d)，当前 %u Hz",
                 revIdx, info->acInterface, clockId, rd32(buf));
            return 0;
        }
    }

    info->clockIndexMode = -1;
    LOGW("Clock[%d] 两种 wIndex 顺序均无法 GET_CUR", clockId);
    return -1;
}

static bool uac2_query_clock_source(libusb_device_handle *h, const UacDeviceInfo &info,
                                    AcClockSource *csrc) {
    if (!csrc || csrc->id < 0) return false;
    const uint16_t wValue = (uint16_t)(UAC2_SAM_FREQ_CONTROL << 8);
    const int mode = (info.clockIndexMode >= 0) ? info.clockIndexMode : 1;
    const uint16_t wIndex = uac_make_entity_windex(csrc->id, info.acInterface, mode);

    uint32_t curRate = 0;
    {
        uint8_t cur[4] = {0};
        int rc = libusb_control_transfer(h, 0xA1, UAC2_CS_CUR, wValue, wIndex,
                                         cur, sizeof(cur), 800);
        if (rc >= 4) {
            curRate = rd32(cur);
            LOGI("Clock[%d] GET_CUR = %u Hz", csrc->id, curRate);
        } else {
            LOGW("Clock[%d] GET_CUR 失败 r=%d (%s), wIndex=0x%04x",
                 csrc->id, rc, libusb_strerror((libusb_error)rc), wIndex);
        }
    }

    uint8_t buf[2 + 12 * 32] = {0};
    int r = libusb_control_transfer(h, 0xA1, UAC2_CS_RANGE, wValue, wIndex,
                                    buf, sizeof(buf), 1000);
    if (r < 2) {
        LOGW("Clock[%d] GET_RANGE 失败 r=%d (%s), wIndex=0x%04x",
             csrc->id, r, libusb_strerror((libusb_error)r), wIndex);
        if (curRate > 0) {
            csrc->sampleRates = {curRate};
            csrc->rateKnown = true;
            return true;
        }
        return false;
    }

    LOGI("Clock[%d] GET_RANGE r=%d raw=%s", csrc->id, r, hexdump(buf, r, 60).c_str());
    bool ok = uac_parse_clock_range_buf(buf, r, &csrc->sampleRates,
                                        &csrc->continuous, &csrc->minRate, &csrc->maxRate);
    if (!ok && curRate > 0) {
        csrc->sampleRates = {curRate};
        ok = true;
    }
    csrc->rateKnown = ok;
    if (ok) {
        LOGI("Clock[%d] 支持 %zu 个采样率 (%u..%u, cont=%d)",
             csrc->id, csrc->sampleRates.size(),
             csrc->sampleRates.empty() ? csrc->minRate : csrc->sampleRates.front(),
             csrc->sampleRates.empty() ? csrc->maxRate : csrc->sampleRates.back(),
             csrc->continuous ? 1 : 0);
    }
    return ok;
}

bool uac_parse_device(libusb_device_handle *handle, UacDeviceInfo *info, std::string *err) {
    libusb_device *dev = libusb_get_device(handle);
    if (!dev) { if (err) *err = "libusb_get_device 返回空"; return false; }

    info->speed = libusb_get_device_speed(dev);
    {
        const char *sp = "unknown";
        switch (info->speed) {
            case LIBUSB_SPEED_LOW:   sp = "low";   break;
            case LIBUSB_SPEED_FULL:  sp = "full";  break;
            case LIBUSB_SPEED_HIGH:  sp = "high";  break;
            case LIBUSB_SPEED_SUPER: sp = "super"; break;
            default: break;
        }
        LOGI("总线速度: %s (%d)", sp, info->speed);
    }

    libusb_device_descriptor dd{};
    if (libusb_get_device_descriptor(dev, &dd) != 0) {
        if (err) *err = "读取 device descriptor 失败";
        return false;
    }
    info->vid = dd.idVendor;
    info->pid = dd.idProduct;
    info->productName      = read_string(handle, dd.iProduct);
    info->manufacturerName = read_string(handle, dd.iManufacturer);
    info->serialNumber     = read_string(handle, dd.iSerialNumber);

    libusb_config_descriptor *cfg = nullptr;
    int r = libusb_get_active_config_descriptor(dev, &cfg);
    if (r != 0 || !cfg) {
        if (err) *err = std::string("读取 config descriptor 失败: ") + libusb_strerror((libusb_error)r);
        return false;
    }

    bool foundAc = false;
    // ---------- 第一遍：音频控制接口 ----------
    for (int i = 0; i < cfg->bNumInterfaces; i++) {
        const libusb_interface &itf = cfg->interface[i];
        for (int j = 0; j < itf.num_altsetting; j++) {
            const libusb_interface_descriptor &d = itf.altsetting[j];
            if (d.bInterfaceClass != LIBUSB_CLASS_AUDIO) continue;
            if (d.bInterfaceSubClass != SUBCLASS_AUDIOCONTROL) continue;
            if (foundAc) continue;

            info->acInterface = d.bInterfaceNumber;
            foundAc = true;

            LOGI("AC 接口 %d class-specific 描述符 (%d 字节): %s",
                 d.bInterfaceNumber, d.extra_length,
                 hexdump(d.extra, d.extra_length).c_str());
            uac_parse_ac_extra(d.extra, d.extra_length, info);
        }
    }

    if (!foundAc) {
        libusb_free_config_descriptor(cfg);
        if (err) *err = "不是 UAC 设备（没找到 Audio Control 接口）";
        return false;
    }

    // ---------- 第二遍：音频流接口 ----------
    for (int i = 0; i < cfg->bNumInterfaces; i++) {
        const libusb_interface &itf = cfg->interface[i];
        for (int j = 0; j < itf.num_altsetting; j++) {
            const libusb_interface_descriptor &d = itf.altsetting[j];
            if (d.bInterfaceClass != LIBUSB_CLASS_AUDIO) continue;
            if (d.bInterfaceSubClass != SUBCLASS_AUDIOSTREAMING) continue;
            if (d.bAlternateSetting == 0 || d.bNumEndpoints == 0) continue;

            StreamAlt alt;
            alt.interfaceNumber = d.bInterfaceNumber;
            alt.altSetting      = d.bAlternateSetting;

            if (!uac_parse_as_extra(d.extra, d.extra_length, info->uacVersion, &alt)) {
                continue;
            }

            // 端点：数据端点 + feedback 端点
            for (int k = 0; k < d.bNumEndpoints; k++) {
                const libusb_endpoint_descriptor &ep = d.endpoint[k];
                bool isIso = (ep.bmAttributes & EP_XFER_MASK) == EP_XFER_ISO;
                if (!isIso) continue;

                uint8_t usage = (ep.bmAttributes & EP_USAGE_MASK);
                bool isFeedback = (usage == EP_USAGE_FEEDBACK);
                int  maxPacket  = ep.wMaxPacketSize & 0x7FF;
                int  extraTrans = (ep.wMaxPacketSize >> 11) & 0x03;
                if (extraTrans) maxPacket *= (extraTrans + 1);

                if (isFeedback) {
                    alt.feedbackEpAddr    = ep.bEndpointAddress;
                    alt.feedbackMaxPacket = maxPacket;
                    alt.feedbackInterval  = ep.bInterval;
                } else if ((ep.bEndpointAddress & 0x80) == 0) {
                    alt.dataEpAddr      = ep.bEndpointAddress;
                    alt.dataEpMaxPacket = maxPacket;
                    alt.dataEpInterval  = ep.bInterval;

                    switch (ep.bmAttributes & EP_SYNC_MASK) {
                        case EP_SYNC_ADAPTIVE: alt.syncType = 2; break;
                        case EP_SYNC_SYNC:     alt.syncType = 3; break;
                        default:               alt.syncType = 1; break;  // asynchronous
                    }
                    uac_parse_ep_extra(ep.extra, ep.extra_length, &alt);
                }
            }

            if (alt.dataEpAddr < 0) continue;

            LOGI("ALT if=%d alt=%d link=%d ep=0x%02x pkt=%d bInt=%d(%dus) fb=0x%02x sync=%d "
                 "bits=%u/%u ch=%u pcm=%d raw=%d rates=%zu",
                 alt.interfaceNumber, alt.altSetting, alt.terminalLink,
                 alt.dataEpAddr, alt.dataEpMaxPacket,
                 alt.dataEpInterval, uac_interval_us(info->speed, alt.dataEpInterval),
                 alt.feedbackEpAddr, alt.syncType,
                 alt.fmt.bitResolution, alt.fmt.subslotSize, alt.fmt.channels,
                 alt.fmt.isPcm ? 1 : 0, alt.fmt.isRawData ? 1 : 0,
                 alt.fmt.sampleRates.size());

            info->alts.push_back(alt);
        }
    }

    libusb_free_config_descriptor(cfg);

    if (info->alts.empty()) {
        if (err) *err = "没找到可用的音频流 alt setting（设备可能只支持 USB Audio 之外的模式）";
        return false;
    }

    uac_resolve_topology(info);
    LOGI("拓扑解析完成: primaryClock=%d selector=%d hwVolFu=%d",
         info->clockSourceId, info->clockSelectorId, info->hwVol.unitId);
    return true;
}

std::vector<UacDeviceEntry> uac_enumerate(libusb_context *ctx) {
    std::vector<UacDeviceEntry> out;
    libusb_device **list = nullptr;
    ssize_t n = libusb_get_device_list(ctx, &list);
    if (n < 0) return out;

    for (ssize_t i = 0; i < n; i++) {
        libusb_device *d = list[i];
        libusb_device_descriptor dd{};
        if (libusb_get_device_descriptor(d, &dd) != 0) continue;

        libusb_config_descriptor *cfg = nullptr;
        if (libusb_get_active_config_descriptor(d, &cfg) != 0 || !cfg) continue;

        bool isAudio = false;
        for (int a = 0; a < cfg->bNumInterfaces && !isAudio; a++) {
            const libusb_interface &itf = cfg->interface[a];
            for (int b = 0; b < itf.num_altsetting; b++) {
                const auto &idesc = itf.altsetting[b];
                if (idesc.bInterfaceClass == LIBUSB_CLASS_AUDIO &&
                    idesc.bInterfaceSubClass == SUBCLASS_AUDIOSTREAMING) {
                    isAudio = true;
                    break;
                }
            }
        }
        libusb_free_config_descriptor(cfg);
        if (!isAudio) continue;

        UacDeviceEntry e;
        e.vid = dd.idVendor;
        e.pid = dd.idProduct;
        e.busNumber     = libusb_get_bus_number(d);
        e.deviceAddress = libusb_get_device_address(d);

        libusb_device_handle *h = nullptr;
        if (libusb_open(d, &h) == 0 && h) {
            e.productName      = read_string(h, dd.iProduct);
            e.manufacturerName = read_string(h, dd.iManufacturer);
            libusb_close(h);
        }
        out.push_back(e);
    }
    libusb_free_device_list(list, 1);
    return out;
}

bool uac_claim_interfaces(libusb_device_handle *handle, const UacDeviceInfo &info,
                          std::string *err) {
    if (info.acInterface >= 0) {
        int r = libusb_claim_interface(handle, info.acInterface);
        if (r != 0) {
            std::string msg = std::string("claim AC 接口 ") + std::to_string(info.acInterface) +
                              " 失败: " + libusb_strerror((libusb_error)r);
            LOGW("%s", msg.c_str());
            if (err) *err = msg;
            return false;
        }
        LOGI("已 claim AC 接口 %d", info.acInterface);
    }

    std::set<int> done;
    for (const auto &a : info.alts) {
        if (a.interfaceNumber < 0) continue;
        if (!done.insert(a.interfaceNumber).second) continue;

        int r = libusb_claim_interface(handle, a.interfaceNumber);
        if (r != 0) {
            std::string msg = std::string("claim 流接口 ") + std::to_string(a.interfaceNumber) +
                              " 失败: " + libusb_strerror((libusb_error)r);
            LOGW("%s", msg.c_str());
            if (err) *err = msg;
            return false;
        }
        LOGI("已 claim 流接口 %d", a.interfaceNumber);
    }
    return true;
}

void uac_release_interfaces(libusb_device_handle *handle, const UacDeviceInfo &info) {
    std::set<int> released;
    for (const auto &a : info.alts) {
        if (a.interfaceNumber >= 0 && released.insert(a.interfaceNumber).second) {
            libusb_release_interface(handle, a.interfaceNumber);
        }
    }
    if (info.acInterface >= 0 && released.insert(info.acInterface).second) {
        libusb_release_interface(handle, info.acInterface);
    }
}

void uac_refresh_rates(libusb_device_handle *handle, UacDeviceInfo *info) {
    if (!info || info->uacVersion < 2 || !info->hasClockSource) return;

    int probeCid = (info->clockSourceId >= 0) ? info->clockSourceId
                   : (!info->clockSources.empty() ? info->clockSources.front().id : -1);
    if (probeCid < 0) return;

    if (info->clockIndexMode < 0) {
        detect_clock_index_mode(handle, info, probeCid);
    }

    // 1. 查询每个关联 ClockSource 的支持采样率（同 ID 只查一次，避免重复控制传输）
    for (auto &csrc : info->clockSources) {
        if (!csrc.rateKnown) {
            uac2_query_clock_source(handle, *info, &csrc);
        }
    }

    // 2. 把每个 alt 可达的所有 ClockSource 采样率合并到 alt.fmt
    for (auto &a : info->alts) {
        if (a.fmt.rateKnown) continue;
        std::vector<int> cids;
        if (a.clockSelectorId >= 0) {
            if (const auto *cx = info->findClockSelector(a.clockSelectorId)) {
                cids = cx->pinClockIds;
            }
        }
        if (cids.empty() && a.clockSourceId >= 0) {
            cids.push_back(a.clockSourceId);
        }

        for (int cid : cids) {
            const auto *cs = info->findClockSource(cid);
            if (!cs || !cs->rateKnown) continue;
            for (uint32_t f : cs->sampleRates) a.fmt.sampleRates.push_back(f);
            if (cs->continuous) {
                a.fmt.continuous = true;
                if (a.fmt.minRate == 0 || cs->minRate < a.fmt.minRate) a.fmt.minRate = cs->minRate;
                if (cs->maxRate > a.fmt.maxRate) a.fmt.maxRate = cs->maxRate;
            }
        }
        std::sort(a.fmt.sampleRates.begin(), a.fmt.sampleRates.end());
        a.fmt.sampleRates.erase(std::unique(a.fmt.sampleRates.begin(), a.fmt.sampleRates.end()),
                                a.fmt.sampleRates.end());
        a.fmt.rateKnown = !a.fmt.sampleRates.empty() || a.fmt.continuous;
    }
}

void uac_diagnose_clock(libusb_device_handle *h, const UacDeviceInfo &info) {
    if (info.uacVersion < 2 || info.clockSourceId < 0) {
        LOGI("诊断跳过：不是 UAC2 或没有 Clock Source");
        return;
    }
    const int eid  = info.clockSourceId;
    const int acif = info.acInterface;

    struct T { uint8_t rt; uint8_t req; uint16_t val; uint16_t idx; const char *name; };
    const T tries[] = {
        {0xA1, 0x01, 0x0100, (uint16_t)((eid << 8) | acif), "GET_CUR  eid<<8|acIf"},
        {0xA1, 0x01, 0x0100, (uint16_t)((acif << 8) | eid), "GET_CUR  acIf<<8|eid"},
        {0xA1, 0x01, 0x0100, (uint16_t)eid,                 "GET_CUR  eid"},
        {0xA1, 0x02, 0x0100, (uint16_t)((eid << 8) | acif), "GET_RANGE eid<<8|acIf"},
        {0xA1, 0x02, 0x0100, (uint16_t)((acif << 8) | eid), "GET_RANGE acIf<<8|eid"},
    };

    uint8_t buf[64];
    for (const auto &t : tries) {
        memset(buf, 0, sizeof(buf));
        int r = libusb_control_transfer(h, t.rt, t.req, t.val, t.idx, buf, 16, 500);
        if (r >= 0) {
            LOGI("诊断 %-22s → r=%d  data=%02x %02x %02x %02x",
                 t.name, r, buf[0], buf[1], buf[2], buf[3]);
        } else {
            LOGW("诊断 %-22s → r=%d %s", t.name, r, libusb_strerror((libusb_error)r));
        }
    }
}

bool uac_probe_hardware_volume(libusb_device_handle *handle, UacDeviceInfo *info) {
    if (!handle || !info) return false;
    auto &fv = info->hwVol;
    fv.supported = false;
    if (fv.unitId < 0 || (!fv.hasMaster && fv.channels.empty())) {
        LOGI("设备无可用 Feature Unit 硬件音量，将使用软件对数音量");
        return false;
    }

    const int probeCh = fv.hasMaster ? 0 : fv.channels.front();
    const uint16_t wValue = (uint16_t)((UAC_FU_VOLUME_CONTROL << 8) | (probeCh & 0xFF));
    const uint8_t getCurReq = (info->uacVersion >= 2) ? UAC2_CS_CUR : UAC1_GET_CUR;

    // 优先标准序 mode=1 (uid<<8|acIf)，若时钟已探测出 mode=0 则顺应时钟
    int order[2] = {1, 0};
    if (info->clockIndexMode == 0) {
        order[0] = 0;
        order[1] = 1;
    }

    uint8_t curBuf[2] = {0, 0};
    int matchedMode = -1;
    for (int m : order) {
        uint16_t wIdx = uac_make_entity_windex(fv.unitId, info->acInterface, m);
        int r = libusb_control_transfer(handle, 0xA1, getCurReq, wValue, wIdx, curBuf, 2, 800);
        if (r >= 2) {
            matchedMode = m;
            fv.curRaw = (int16_t)rd16(curBuf);
            break;
        }
    }

    if (matchedMode < 0) {
        LOGW("Feature Unit[%d] 两种 wIndex 均无法 GET_CUR，回退软件音量", fv.unitId);
        return false;
    }

    fv.wIndexMode = matchedMode;
    const uint16_t wIdx = uac_make_entity_windex(fv.unitId, info->acInterface, matchedMode);

    if (info->uacVersion >= 2) {
        uint8_t rbuf[2 + 6 * 16] = {0};
        int r = libusb_control_transfer(handle, 0xA1, UAC2_CS_RANGE, wValue, wIdx,
                                        rbuf, sizeof(rbuf), 1000);
        int16_t minV = fv.minRaw, maxV = fv.maxRaw;
        uint16_t resV = fv.resRaw;
        if (r >= 8 && uac_parse_volume_range_buf(rbuf, r, &minV, &maxV, &resV)) {
            fv.minRaw = minV;
            fv.maxRaw = maxV;
            fv.resRaw = resV;
        } else {
            LOGW("FU[%d] UAC2 GET_RANGE 失败或异常 (r=%d)，使用默认 -60..0 dB", fv.unitId, r);
        }
    } else {
        uint8_t b[2];
        if (libusb_control_transfer(handle, 0xA1, UAC1_GET_MIN, wValue, wIdx, b, 2, 800) >= 2) {
            int16_t v = (int16_t)rd16(b);
            fv.minRaw = (v == (int16_t)0x8000) ? (int16_t)(-96 * 256) : v;
        }
        if (libusb_control_transfer(handle, 0xA1, UAC1_GET_MAX, wValue, wIdx, b, 2, 800) >= 2) {
            fv.maxRaw = (int16_t)rd16(b);
        }
        if (libusb_control_transfer(handle, 0xA1, UAC1_GET_RES, wValue, wIdx, b, 2, 800) >= 2) {
            uint16_t rv = rd16(b);
            if (rv > 0) fv.resRaw = rv;
        }
    }

    if (fv.maxRaw <= fv.minRaw) {
        LOGW("FU[%d] 音量范围异常 (min=%d, max=%d)，禁用硬件音量", fv.unitId, fv.minRaw, fv.maxRaw);
        return false;
    }

    fv.supported = true;
    LOGI("硬件音量已就绪: FU[%d] wIndex=0x%04x (%s), master=%d ch=%zu mute=%d, "
         "范围 %.2f..%.2f dB (step %.2f dB), 当前 %.2f dB",
         fv.unitId, wIdx, matchedMode == 1 ? "uid<<8|acIf" : "acIf<<8|uid",
         fv.hasMaster ? 1 : 0, fv.channels.size(), fv.hasMute ? 1 : 0,
         fv.minDb(), fv.maxDb(), (double)fv.resRaw / 256.0, fv.curDb());
    return true;
}

static void send_hardware_mute(libusb_device_handle *handle, const UacDeviceInfo &info,
                               uint16_t wIdx, uint8_t setCurReq, bool mute) {
    const auto &fv = info.hwVol;
    if (!fv.hasMute) return;
    uint8_t val = mute ? 1 : 0;
    if (fv.hasMasterMute) {
        uint16_t wVal = (uint16_t)((UAC_FU_MUTE_CONTROL << 8) | 0);
        int r = libusb_control_transfer(handle, 0x21, setCurReq, wVal, wIdx, &val, 1, 500);
        if (r < 0) {
            LOGW("硬件 Mute(master=%d) 失败: %s", mute ? 1 : 0, libusb_strerror((libusb_error)r));
        }
    } else {
        for (int ch : fv.muteChannels) {
            uint16_t wVal = (uint16_t)((UAC_FU_MUTE_CONTROL << 8) | (ch & 0xFF));
            int r = libusb_control_transfer(handle, 0x21, setCurReq, wVal, wIdx, &val, 1, 500);
            if (r < 0) {
                LOGW("硬件 Mute(ch=%d, mute=%d) 失败: %s", ch, mute ? 1 : 0, libusb_strerror((libusb_error)r));
            }
        }
    }
}

bool uac_set_hardware_volume_db(libusb_device_handle *handle, UacDeviceInfo *info,
                                double db, bool mute) {
    if (!handle || !info || !info->hwVol.supported) return false;
    auto &fv = info->hwVol;
    const uint16_t wIdx = uac_make_entity_windex(fv.unitId, info->acInterface, fv.wIndexMode);
    const uint8_t setCurReq = (info->uacVersion >= 2) ? UAC2_CS_CUR : UAC1_SET_CUR;

    int16_t targetRaw = fv.minRaw;
    if (!mute) {
        double minD = fv.minDb();
        double maxD = fv.maxDb();
        if (db < minD) db = minD;
        if (db > maxD) db = maxD;
        int32_t raw32 = (int32_t)std::lround(db * 256.0);
        // 向下按步进对齐，保证实际响度绝不超过请求值（护耳安全优先）
        if (fv.resRaw > 1) {
            int32_t steps = (raw32 - (int32_t)fv.minRaw) / (int32_t)fv.resRaw;
            raw32 = (int32_t)fv.minRaw + steps * (int32_t)fv.resRaw;
        }
        if (raw32 < fv.minRaw) raw32 = fv.minRaw;
        if (raw32 > fv.maxRaw) raw32 = fv.maxRaw;
        targetRaw = (int16_t)raw32;
    }

    // 若要静音，先拉硬件静音开关防漏音再降到最低音量
    if (mute) {
        send_hardware_mute(handle, *info, wIdx, setCurReq, true);
    }

    uint8_t data[2] = {
        (uint8_t)(targetRaw & 0xFF),
        (uint8_t)((targetRaw >> 8) & 0xFF),
    };

    bool allOk = true;
    if (fv.hasMaster) {
        uint16_t wVal = (uint16_t)((UAC_FU_VOLUME_CONTROL << 8) | 0);
        int r = libusb_control_transfer(handle, 0x21, setCurReq, wVal, wIdx, data, 2, 800);
        if (r != 2) {
            LOGW("硬件音量 SET_CUR(master) 失败: %s", libusb_strerror((libusb_error)r));
            allOk = false;
        }
    } else {
        for (int ch : fv.channels) {
            uint16_t wVal = (uint16_t)((UAC_FU_VOLUME_CONTROL << 8) | (ch & 0xFF));
            int r = libusb_control_transfer(handle, 0x21, setCurReq, wVal, wIdx, data, 2, 800);
            if (r != 2) {
                LOGW("硬件音量 SET_CUR(ch=%d) 失败: %s", ch, libusb_strerror((libusb_error)r));
                allOk = false;
            }
        }
    }

    // 若要取消静音，务必先写好安全音量再解除硬件静音（防瞬间满幅爆音）
    if (!mute && allOk) {
        send_hardware_mute(handle, *info, wIdx, setCurReq, false);
    }

    if (allOk) {
        fv.curRaw = targetRaw;
        fv.muted  = mute;
        LOGI("硬件音量已设为 %.2f dB (raw=0x%04x, mute=%d)",
             fv.curDb(), (uint16_t)targetRaw, mute ? 1 : 0);
    }
    return allOk;
}
#endif
