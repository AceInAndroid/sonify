cmake_minimum_required(VERSION 3.22.1)
project(hifiaudio C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# ---------------------------------------------------------------------------
# libusb 1.0.27 —— 直接以源码编译（Android 下通过 !defined(__ANDROID__) 跳过 netlink）
# ---------------------------------------------------------------------------
set(LIBUSB_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/libusb)

add_library(usb STATIC
        ${LIBUSB_DIR}/libusb/core.c
        ${LIBUSB_DIR}/libusb/descriptor.c
        ${LIBUSB_DIR}/libusb/hotplug.c
        ${LIBUSB_DIR}/libusb/io.c
        ${LIBUSB_DIR}/libusb/sync.c
        ${LIBUSB_DIR}/libusb/strerror.c
        ${LIBUSB_DIR}/libusb/os/linux_usbfs.c
        ${LIBUSB_DIR}/libusb/os/events_posix.c
        ${LIBUSB_DIR}/libusb/os/threads_posix.c
)

target_include_directories(usb PRIVATE
        ${LIBUSB_DIR}/android
        ${LIBUSB_DIR}
        ${LIBUSB_DIR}/libusb
        ${LIBUSB_DIR}/libusb/os
)
target_compile_options(usb PRIVATE
        -fvisibility=hidden
        -pthread
        -Wno-unused-parameter
        $<$<NOT:$<CONFIG:Debug>>:-O3>
)
target_link_libraries(usb PUBLIC log)

# ---------------------------------------------------------------------------
# Sonify Bit-Perfect USB Audio (UAC1/UAC2) 原生引擎
# ---------------------------------------------------------------------------
add_library(hifiaudio SHARED
        uac_desc.cpp
        uac_stream.cpp
        test_tone.cpp
        pcm_resampler.cpp
        pcm_ring_buffer.cpp
        jni_bridge.cpp
)

target_include_directories(hifiaudio PRIVATE
        ${LIBUSB_DIR}/libusb
)

target_compile_options(hifiaudio PRIVATE
        -Wall
        -Wextra
        -Wno-unused-parameter
        -fno-exceptions
        -fno-rtti
        -fvisibility=hidden
        $<$<NOT:$<CONFIG:Debug>>:-O3>
        $<$<CONFIG:Debug>:-O2>
)
target_link_libraries(hifiaudio PRIVATE usb android log)
