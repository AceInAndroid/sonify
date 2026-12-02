// 通用音频源抽象与跨平台日志宏（同时支持 Android NDK 与宿主 C++ 单元测试）
#pragma once

#include <cstddef>
#include <cstdint>

#ifdef __ANDROID__
#include <android/log.h>
#define LOG_TAG "HiFiAudio"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#else
#include <cstdio>
#define LOGI(...) do { } while (0)
#define LOGW(...) do { } while (0)
#define LOGE(...) do { fprintf(stderr, "[HiFiAudio][E] "); fprintf(stderr, __VA_ARGS__); fprintf(stderr, "\n"); } while (0)
#endif

// 数据源抽象：测试音、解码器环形缓冲、DSP 输出均实现此接口
class AudioSource {
public:
    virtual ~AudioSource() = default;
    // 填充 dst 最多 bytes 字节，返回实际写入的字节数。
    // 返回 0 表示流结束（调用方会用静音补齐）。
    virtual size_t read(uint8_t *dst, size_t bytes) = 0;
    // 目标 DAC 协商格式确定时回调
    virtual void onFormat(uint32_t sampleRate, int channels, int subslotBytes) {}
};
