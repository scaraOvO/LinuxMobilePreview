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
- 阶段 3 的上游 Denial 补丁已完整 GNU ARM64 交叉链接，HostPresented 首帧
  启动路径已接入 APK。官方 Shell 实际启动尚未验证；云端真实 Unix socket
  bind 测试返回 EPERM。输入、旋转、窗口管理和动态 lifecycle 未接入。官方 ARM64 引擎 ICU manifest checksum discrepancy
  已从同版本官方签名包找到确切匹配 ICU 数据；候选组合仍未经运行验证；只有选择安装官方 Shell 预览并完成固定哈希核验才会使用。
- 触控路线已进入源码实验，真实 host Wayland C/Rust 协议测试与上游完整
  编译检查通过；prebuilt 为 Dev3 不含新触控。官方 Shell/应用窗口/IME
  真机交互尚未验证。

- Dev3 真机启动官方 Shell 曾在 Flutter timed-vsync producer busy 时退出；Dev4 已实现定时背压与 CAS 超时退役规则，交叉构建/专项单测通过，真机修复结果待测。
- Dev4 并行安装使用独立私有目录；旧 APK 的 Debian 环境不会被自动迁移。

### Dev8 GPU 实验
- EGL/GLES 是宿主呈现加速，不是来宾合成加速；真实设备需确认实际 renderer。
- 来宾现有 Mesa 可能不包含 KGSL Turnip，Zink 探测失败时继续软件路径；专用 ICD 尚未捆绑。
- Settings 外部窗口触摸仍待路由；Kitty 闪退仍需查看完整客户端退出日志。Dev7 用户已报告上述现象。

### Dev9 真实设备验收
- KGSL 设备可能被 SELinux/Android 内核限制；即使真实 ICD 编译通过，也必须由实际 Vulkan/EGL 像素回读及 Denial renderer 日志确认。若失败自动软件回退，不能凭 Android Adreno 呈现声称来宾 GPU 成功。
- 外部客户端输入已接入真实 Wayland 触控，尚未实机确认 Settings 点击；系统服务设置（网络、电池等）仍需真实 Android 桥接。Kitty 增补实际依赖，后续可能有 WSI 或协议兼容问题。
- D-Bus daemon 启动和认证可能受 PRoot 内核 UID 与访客虚拟 UID 影响；日志仅在实际 ListNames 成功后宣布验证，失败继续原流程。

- Dev14 真机 GPU 窗口色块仍未通过。Dev15 使用独立 Zink SHM texture readback；即便探测通过也须验证具体应用窗口，不声称 Vulkan 窗口或零拷贝成功。
- SAF 文件交换仅支持普通文件，不自动双向镜像、不递归共享目录；真机上的 PRoot 挂载点与 Android provider 仍需验证。

- 0.4.0 恢复独立 host loop 的官方键盘服务，修复确定的源码遗漏；Android 真机的 Denial 键盘字符、删除、回车与中文 IME 仍需验证。桌面禁用 Android IME，用户终端保留。
- 0.4.0 首次一键安装依赖网络、足够空间以及 Debian/上游签名元数据；失败保留 rootfs，点击重试。尚无完全新设备首次安装实测。
- 0.4.0 默认沉浸式全屏，用户可关闭；系统栏和强制手势不可能完全禁用。旋转中固定 guest 尺寸以避免反复重启，停止后重新启动可适配尺寸。

- 0.4.0 Settings 文档控制链路恢复，但 Android Wi-Fi、蓝牙、电源、KMS 等宿主控制尚未桥接，明确返回 unavailable；壁纸/UI 应用效果仍需真机验证。

### 0.4.1 真机验收
- 内置键盘默认开启窗口避让。现有显式关闭设置保持不变；在 Kitty 或 foot 输入后检查键盘出现/收起的窗口配置是否符合预期。
- 管理页独立用户/管理员终端保留会话，文件选择器和菜单返回不主动停止桌面；Android 如回收整个应用进程会终止会话，不保证系统后台永驻。独立终端不自动绑定桌面的图形环境。
- 文件管理器仅限 `/mnt/denialdroid` 共享目录，SAF provider 及设备文件系统安全句柄支持需要真机检查。
- Android 仍可临时显示系统栏，保留强制手势。屏幕挖孔安全范围受设备窗口策略影响。
