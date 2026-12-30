# 开发路线图

每一阶段独立 Prerelease，并标明测试级别、校验和、平台限制。不给尚未运行的功能标绿。

| 阶段 | 目标 | 验收与状态 |
| --- | --- | --- |
| 0 | 可行性及源代码 | 已完成六个参考项目源码/文档审阅，固定版本，ARCHITECTURE.md 与 DENIAL-PORT.md。确认 KMS 与 Flutter fork 移植断点。 |
| 1 | Debian Linux MVP | ARM64 PRoot / 外部 loader / 真 PTY，Kotlin app，固定 Debian RootFS，安装/配置/日志/自检。主机测试及 APK 编译为本次交付目标；真实 Android 执行待设备验证。 |
| 2 | 图形 MVP | 引入真正 Wayland server 和 Android ANativeWindow CPU SHM backend；至少运行一个真实 Linux Wayland 客户端，触摸/输入法桥。真实 Wayland SHM 核心和 Surface JNI 已开发，主机协议测试；Android 实机、完整 IME/多窗口待验证。 |
| 3 | 真 Denial Mobile | 拆分上游 DRM/KMS、libseat 与 renderer、Flutter fork Stagecraft AOT/engine；真实 Mobile Shell、窗口管理、Kitty、Settings。已完成四个正版上游 frontend/output/FBO/HostPresenter 补丁及完整 Cargo checks；Mesa 实际 RGBA 读回、真实 GNU ARM64 Rust/Wayland sink/Buffer 回调测试通过。实际 HostPresented 启动事件循环和 Shell 待接入，不是阶段完成。 |
| 4 | 加速与性能 | EGL/Vulkan、Turnip 或 vendor GPU、Zink/host renderer 评估，实测 fallback；内存/启动/刷新率/温度/功耗。未实现。 |
| 5 | 深度集成 | AAudio、双向剪贴板桥、SAF 共享目录、通知、电池亮度、原生应用 launcher、外屏/默认桌面及环境备份。未实现。 |

### 下一步工程门槛（阶段 2）

1. Android 12–16 ARM64 至少一台实际设备运行 0.1 alpha，收集自检退出码。
2. 单独构建小型真实 Wayland server，Android app 内 JNI 与 ANativeWindow，
   将 guest Linux 客户端的真实 wl_shm buffer 送往 Surface；不画模拟窗口。
3. 处理私有 socket、fd 交换、frame callback、窗口 resize/旋转与输入设备。
4. CPU baseline 验证后再增加 EGL/Vulkan transport，把 Denial 原 frontend
   与 output backend 接起来；仅在真实官方 Mobile Shell 启动时宣布阶段 3。

### 性能测量（未测，不是承诺）

空闲 RAM <1GB、冷/热启动 <5s、60FPS 是优化目标。需要设备型号、Android
版本、分辨率、实际 GPU renderer、进程 RSS/PSS、帧时序及反复测量。
