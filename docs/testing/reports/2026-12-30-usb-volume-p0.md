# USB 音量 P0 — 部分验证，未通过发布门禁

- 强制重跑 testDebugUnitTest、assembleDebug：106/106，失败、错误、跳过均 0。git diff --check 通过。
- 临时主机 C++ 测试提取 JNI 音量函数并模拟 USB 返回：失败保持衰减、成功恢复、重锁失败回退、写入中静音、旧会话拒绝均通过。不是 DAC 实测。
- 3917JR / API 29，arm64 Debug 安装、冷启动及首页截图检查正常。当前进程识别 MOONRIVER 3，27% / 上限 60%，两次硬件设置日志 -58.50 dB。日志未见 FATAL EXCEPTION 或该应用 ANR。
- USB-SAFE-P0-01/02 未完成：需要测量负载验证瞬态、故障注入、播放中模式及采样率切换、同一及不同设备物理热插拔。未提交或推送。
