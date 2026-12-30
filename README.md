# DenialDroid

**非官方 Denial Mobile Android 移植项目。** 目标是无需 Root、无需刷机、
无需独立 Termux APK，在普通 Android 应用内使用真实 ARM64 Debian 和
Denial 的官方 Mobile Shell，而不是仿制桌面。这是阶段 3 工程预览，APK 当前包含阶段 1 的真实 Linux MVP 和阶段 2 的真实 Wayland SHM 图形后端。
阶段 3 的真实上游 Denial frontend 重构源码已纳入仓库但**未接入 APK**；Denial Mobile 和 GPU 加速尚未实现。

[架构](ARCHITECTURE.md) · [路线图](ROADMAP.md) · [Denial 源码研究](docs/DENIAL-PORT.md) · [构建运行](BUILD.md) · [已知问题](KNOWN-ISSUES.md) · [第三方许可证](THIRD_PARTY.md)

## Linux MVP 设计

- 原生 ARM64 Android APK、Kotlin 管理界面、真实 PTY 和 ANSI 终端。
- 内置 NDK ARM64 PRoot + loader + talloc + Android 共享内存，**不依赖 Termux**。
- 首次启动下载 30.3 MB Debian 13.8 官方 ARM64 根文件系统并核对固定 SHA-256；
  支持通过 Android 文件选择器离线导入完全相同的官方归档。
- 真实 Linux user/管理员终端，尝试 APT 配置 Zsh/Zim、Python3、Git、SSH。
  日志与自检输出只来自实际运行进程，失败显示退出码。
- 使用 Android 宿主内核，无 QEMU 全系统模拟、AVF、KVM；PRoot 是系统调用
  路径/UID 兼容层，不是 CPU 模拟器，也不是额外安全边界。

## 安装

从 Prereleases 下载 ARM64 APK，然后由 Android 系统正常侧载安装。
建议准备 1–2 GiB 以上空间并连接稳定 Wi-Fi。首次启动会尝试下载配置；
如果网络失败，可以取消并导入已校验的 RootFS，再点击「安装 / 修复环境」。
「实际运行自检」调用真实 Debian 的 uname/dpkg/apt/bash/python3/zsh，
不要把主机测试当作手机运行成功。

本版本只允许 Android 12+ ARM64 运行。由于 Android 10+ 的可写目录
执行限制，MVP targetSdk 为 28；仅侧载，不适用于 Play Store，部分厂商会阻止。
详见架构和已知问题。请勿使用此实验环境运行不可信程序；不保证额外沙箱隔离。

## 阶段 2 图形实验

在管理页打开「Wayland 图形测试」，内置 server 通过 Android SurfaceView
消费真实 Linux Wayland 客户端的 wl_shm buffer；按钮从 Debian APT 安装
并启动真正的 weston-simple-shm 客户端。该测试程序不是 Denial Mobile。
参见 [graphics/README.md](graphics/README.md)，真实设备兼容性待确认。

## 阶段 3 工程进度

[真实 Denial 上游补丁](denial-port/README.md) 针对精确提交
66938f648fd7c24134a5d5785a2374ff64d99d9f，拆分 DRM/seat 与 HostPresented
frontend 平台路径，并接入真实上游 HostOutputPlan、topology、Surface generation 与 Flutter Launcher EGL/target pool 边界。四个正版补丁的完整 deniald 编译检查通过，加入真实 host-owned GLES FBO 与实际 RGBA readback、真实 Wayland sink/broker adapter。真实 Mesa 软件 GL 与 C/Rust 协议测试通过。
[Flutter/Rust 工具链核验](denial-port/toolchain/README.md) 提供官方签名包
验证及 Rust/NDK 脚本；上游 GNU/Linux ARM64 引擎/AOT 已验证发布签名，
但 ARM64 引擎包内 ICU 清单与实际数据 hash 不一致。已从官方同版本签名的 x64 引擎包找到 byte-exact ICU 数据，并提供显式、独立候选组合核验脚本；原包仍严格拒绝自动激活。
HostPresented 仍需接入实际启动事件循环和 Flutter Shell，因此此版本
不是已运行的 Denial Mobile。

## 当前项目状态

阶段 0 已完成实际源码研究。阶段 1 的 APK/主机验证状态见对应 Prerelease
与 [BUILD.md](BUILD.md)。没有 Android 真机就不能宣称 PRoot 已在 Android
成功执行，不能宣称具备图形桌面、硬件加速或性能达标。

源码采用 GPL-3.0-only；独立第三方组件保留原许可证。见 [LICENSE](LICENSE)
和 [THIRD_PARTY.md](THIRD_PARTY.md)，本项目与 Denial、Termux、Debian
或其团队不存在官方隶属关系。

Dev2 在 Wayland 图形实验中加入真正 ARM64 GNU/Linux Rust 呈现链路自检（不依赖 APT）。它发送实际共享内存帧并等标准回调；测试色块不是 Denial UI。
