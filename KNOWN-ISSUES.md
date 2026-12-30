# 已知限制

- 0.1 alpha 有 Android 14 首启闪退反馈，0.1.1 修复确定源码错误但尚未收到完整运行验收，无法保证首次启动、APT、PTY、
  SELinux/ptrace/seccomp 或所有不同 OEM 的兼容性。
- Denial 官方 Mobile Shell、完整手势、XWayland、GPU 加速、音频、通知、
  Android 应用启动尚未实现。阶段 2 最小 Wayland SHM server 与 Android
  Surface JNI 仅为图形实验：主机协议测试通过、实际 Android Surface 未验证。
- 此阶段只是用户空间 runtime 和 terminal，不是 Android 系统替换或启动器。
- targetSdk 28 的兼容策略不符合 Play 当前分发标准；未来系统或厂商可禁止
  安装/执行，PRoot 层无法获取真实 root 或 kernel capability。
- PRoot 通过 ptrace 翻译 syscalls，性能低于无翻译的原生宿主进程；程序必须可信，
  PRoot 的 fake root 不是 Android root 或新的安全边界。
- Python、Zim 等需要首次 APT/GitHub 下载，网络、证书、地区镜像可能导致失败，
  会显示真实状态；离线 RootFS 导入只包括 base Debian。
- 没有 systemd PID1、root scope、硬件设备直接控制、可信来宾多用户隔离。
- 进程长期后台保活、外接显示、电子显示帧率和性能未测。
- 尚无通用备份恢复或 Linux–Android 文件共享；Android SAF 仅用于导入官方 rootfs。

- Android 14 设备已实际执行 Debian apt-get，但原 HTTP 索引报告过期。
  0.3.0-dev1 改官方 HTTPS、系统 CA、清理旧 InRelease 与备用官方镜像，
  未关闭签名、TLS 或过期验证。真机修复结果仍需用户反馈。
- 阶段 3 的上游 Denial 补丁仅编译检查；HostPresented 运行路径和
  Flutter Shell 未接入。官方 ARM64 引擎 ICU manifest checksum discrepancy
  已从同版本官方签名包找到确切匹配 ICU 数据；候选组合仍未经运行验证、不自动启用。
