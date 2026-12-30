# 已知限制

- 0.1 alpha 没有真实 Android 设备验收，无法保证首次启动、APT、PTY、
  SELinux/ptrace/seccomp 或所有不同 OEM 的兼容性。
- Denial 官方 Mobile Shell、Wayland server、Surface、完整手势、XWayland、
  GPU 加速/软渲染、音频、通知、Android 应用启动尚未实现。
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
