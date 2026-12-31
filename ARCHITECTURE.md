# DenialDroid 架构与可行性

DenialDroid 是非官方 Android 移植。目标是在普通应用 UID 下，直接使用
ARM64 CPU 和 Android Linux 内核运行 Debian GNU/Linux 与真正的 Denial
Mobile，不使用全系统模拟器、AVF、KVM 或额外 APK。阶段 1 仅交付 Linux
运行环境和原生终端，不冒充 Denial 桌面。

## 上游源码研究（阶段 0）

| 参考 | 实际研究版本和结论 |
| --- | --- |
| [iDroid](https://github.com/tiann/iDroid) | a3cceb6e0b761d7899363f46a7b4b23e3116329b。Android GUI、guest 进程、ikernel syscall/IPC、GPU host/Surface。其替代 XNU 的 seccomp 服务不适用于原生 Linux glibc；借鉴宿主/来宾边界、生命周期与图形桥。 |
| [Denial](https://github.com/denialwm/denial) | 66938f648fd7c24134a5d5785a2374ff64d99d9f，Rust/Smithay、Flutter fork、Stagecraft 私有 ABI；完整报告见 [DENIAL-PORT.md](docs/DENIAL-PORT.md)。 |
| [Termux App](https://github.com/termux/termux-app) | e61a5bec9cb0a4b69476c35d08381a3ab94c6c4d。terminal-emulator/terminal-view 提供真实 PTY、ANSI、输入、滚动和剪贴板；使用其库而不是伪造终端。 |
| [Termux:X11](https://github.com/termux/termux-x11) | 13d796df32cb83b35921b6263f724ced82d7a03c。Lorie Android 窗口和 X11/DRI3 传输，是后续兼容层参考，不是 Wayland compositor。 |
| [PRoot Distro](https://github.com/termux/proot-distro) | 源码归档 master，版本 5.12.0（git clone 代理超时后使用 GitHub codeload）。审阅 `proot_distro/session_command.py`、`session_env.py`、`session_bindings.py`、`guestfile.py`：构造 rootfs、伪 UID、bind、sysvipc、link2symlink、guest env；本项目不依赖 Python 版 proot-distro 自身。 |
| [Termux PRoot](https://github.com/termux/proot) | 38186ea7fbdd3b2dafdac8c60d441b4933694109，独立 NDK 构建，可复现源包及补丁。 |
| [Mesa](https://archive.mesa3d.org/) | 官方源码归档 26.3.3，SHA-256 `36d5dd6f96244ceb3ab27e93cd20da63c8c57800151d032955d4d7adc81df025`。GitLab 页面防机器人限制；从官方归档取得源码。审阅 `src/freedreno/vulkan/tu_knl_kgsl.cc`、`tu_wsi.cc`、`src/egl/drivers/dri2/platform_android.c`（ANativeWindow 取/还 buffer 和 fence）、`src/vulkan/wsi/wsi_common_wayland.c`、`src/gallium/drivers/{zink,virgl,llvmpipe,panfrost}`。Turnip 需要匹配 GPU/KGSL，Zink 是 GL→Vulkan 不是任意 GPU 驱动，VirGL 需要真实 host renderer，llvmpipe CPU 渲染可备选但不是已集成能力。 |

### Denial 的移植断点

现有 `deniald` 的 `flutter` Cargo feature 强制 `kms`；启动路径必建 LibSeat、
DrmDevice 原子 KMS，WaylandFrontend 也接收 DRM 和 LibSeat。Android 普通
应用无 DRM master 和 VT 控制，不能只改一个环境变量来运行。上游
`denial-nested` 是拓扑绘制探针，不是完整 compositor。Flutter Mobile Shell
需要锁定 fork 3.50.3 / commit d427f684… 的 Stagecraft ABI 与匹配 AOT/engine。
禁止把 glibc .so 装入 Android Bionic 进程，禁止用静态图片代替桌面。

长期路径：Rust 拆分纯 Wayland frontend/window state 与 KMS presentation，
JNI/NDK 获取 ANativeWindow，真实 wl_shm + Surface 后端作为 CPU baseline，
再探测 Vulkan/EGL、AHardwareBuffer 与 fence。图形 Linux 应用经私有
XDG_RUNTIME_DIR/socket 与 compositor 通信；独立测试 SCM_RIGHTS 和真实
frame callback/input。保留 Denial 原组件而非仿制 UI。

## 阶段 1 数据路径

```text
Kotlin host activity (permissions: INTERNET + ACCESS_NETWORK_STATE)
  ├─ pinned HTTPS RootFS installer or SAF import
  │   └─ private files/linux/debian (glibc ELF, dpkg, apt)
  ├─ native terminal-view / terminal-emulator + NDK PTY
  │   └─ exec nativeLibraryDir/libproot.so (AArch64 Android PIE)
  │       ├─ libproot_loader.so, libtalloc.so, libandroid-shmem.so
  │       └─ PRoot syscall/path translation (ptrace)
  │           └─ /usr/bin/env -i -> Debian bash/zsh, glibc programs
  └─ install/provision/self-test worker with actual process logs
Android Linux kernel on ARM64 (no root, no QEMU, no VM in APK)
```

- Debian 13.8 slim 官方 aarch64 OCI rootfs layer，来自 docker-debian-artifacts 的
  固定提交 c6456e3451089a15330de6fa33c75d47fa1ef247。首次启动下载约 30.3 MB；
  比对 **完整 SHA-256 和字节数** 后才解压，原子提交到私有目录。
- 解压器在空暂存目录中处理普通文件、目录、硬链及符号链接；禁止路径穿越，
  延后创建符号链接，避免归档写出私有目录，不恢复真实 setuid 或特殊设备。Android 14 真机拒绝硬链接，应用改用核对普通目标内容与权限后的复制方式；来宾 APT 硬链接由 PRoot link2symlink 兼容。
- PRoot 以 Android 应用 UID 执行，模拟来宾 UID 0 或 1000；app 内管理员
  终端不是 Android root。PRoot 不是额外权限隔离，访客本身与应用同 UID。
- `PROOT_NO_SECCOMP=1` 只关闭 PRoot 的 seccomp 加速路径，不关闭 Android
  自己的 SELinux/seccomp/沙箱。组合 `--kill-on-exit`、`--link2symlink`、
  `--sysvipc`。不伪造 uname kernel release。带最小 guest HOME/PATH/LANG；
  不传宿主的 LD_PRELOAD 到 glibc guest。避免默认绑定共享外置存储。
- 首次运行真实 `useradd` 和 `apt-get`，安装 zsh/python3/git/SSH/ca-certs，
  使用固定版本 Zim 官方脚本并尝试下载其模块。失败显示实际退出码，保留已校验的
  基础 Debian rootfs。管理员和普通 user 终端区分为虚拟 UID。
- Android 10 起 targetSdk>=29 的应用受到从可写私有目录 exec 的 W^X 限制：
  [Android 10 behavior changes](https://developer.android.com/about/versions/10/behavior-changes-10#execute-permission)。
  原生入口存放在由系统解包的 nativeLibraryDir。这个实验用 APK 特意
  targetSdk 28、minSdk 24，并在运行时只允许 API31+ ARM64。仅用于侧载；
  不满足当前 Play targetSDK 要求，厂商 ptrace/SELinux 或未来系统不能保证兼容。
  不请求 root、安装其他 APK、特殊权限，也不关闭 SELinux。若限制不允许执行，
  显示明确失败；不能把低 targetSdk 当作长期稳定解决方案。
- API 31+ 设备存在 phantom-process/后台资源限制。当前单 Activity 实现
  终端及单次 apt/self-test；切换应用可能被系统杀进程，不保证常驻。
- 16KB page size：NDK r28c；PRoot、loader、shmem、talloc 预检查 LOAD 0x4000；
  还要验证 libtermux 和实际 guest ELF、内核 mmap 行为。16KB 原生库对齐
  不等价于 PRoot + glibc 在 16KB 内核上已运行。

## 测试标准

Linux MVP 必须在目标 Android 12+ ARM64 真实运行 uname、APT、Python，
证明 /proc 信息来自 Android 宿主内核，确认 Debian glibc executable、
user 伪 UID、PTY 输入和重启保存数据。主机编译、解析实际 Debian archive
及 ELF 检查仅验证构建与安装逻辑，不能代替真机执行。

图形 MVP 独立要求 Surface resize、真实 Wayland client commit、帧显示、
触摸/输入法、外接和方向切换；GPU 必须实际查询 Vulkan physical device
和 renderer strings、跑增量渲染和软回退，不能依赖变量猜测。

## 阶段 2 实验实现

参见 [graphics/README.md](graphics/README.md)。真实 Wayland client/server
通过标准 wl_shm/xdg-shell/seat 协议；Android NDK 通过 ANativeWindow 呈现
实际缓冲区。该小型 server 是图形兼容性验证用，尚未连接上游 Denial 的
Rust 窗口管理或 Flutter engine。没有硬件加速实测。

## 阶段 3 开发预览

真实 Denial 上游 patch 和 toolchain 核验见 denial-port。FrontendPlatform 的
Drm/HostPresented 分离从真实 upstream Wayland frontend 源码改起；完整
locked flutter deniald Cargo check 验证编译类型正确，但不代表链接成功或
运行。第二补丁建立真实上游拓扑输出计划、surface generation/epoch 生命周期、HostPresented constructor 与 FlutterLauncher 的 EGL/target pool 边界。8 项聚焦实际 Rust 测试通过。官方 ARM64 engine/AOT 是 GNU/Linux glibc ABI；签名验证成功但包内
ICU 清单哈希不一致，当前严格校验拒绝激活，不篡改校验或使用不匹配的引擎。

## Android 14 APT 兼容修正

用户真机已执行 Debian apt-get 并取得源索引；HTTP 的 InRelease 缓存过期。
下次更新将仅重写原始官方源 URI 到 HTTPS，使用 Android 系统 CA 作为初次
安装 Debian ca-certificates 的信任来源，保留 archive Signed-By、TLS 与
Valid-Until/日期检查。清理旧签名索引，禁止缓存更新，必要时尝试备用官方
ftp.debian.org / security.debian.org，不自动覆盖自定义源。

### Dev8 双层 GPU 路径

Android Surface 的输出线程独立使用 EGL/GLES2，将现有真实 RGBA SHM 缓冲上传至纹理并绘制到 Android Window Surface。线程持有 ANativeWindow 引用、按 Surface epoch 释放旧 EGL context/Surface，保留原始 CPU SHM 复制回退。实际 glGetString(GL_RENDERER) 与成功 eglSwapBuffers 是宿主证据；SHM 跨进程拷贝与 Linux 端 GPU 渲染是两件事。仍非 DMA-BUF/零复制。

Debian 端使用独立进程的 ctypes EGL/GLES 检测脚本进行 4×4 pbuffer clear/readback，拒绝已知软件渲染器和无法识别的驱动。实验 Zink 路径只有检查成功才尝试启动真实 deniald；非零退出自动软件回退，用户主动停止不重启。该路径不夹带其他应用的驱动、不跨 Bionic/glibc 加载库、不改变 SELinux、不给 guest Root。Android 设备实际 /dev/kgsl-3d0 访问与 ioctl、Mesa ICD/WSI 兼容性仍需真机验证。下一步针对 Adreno 650 交叉编译原生 glibc Mesa Turnip/KGSL + Zink，保持独立目录及精确版本，不覆盖 Debian 系统库。参考 Mesa 官方 [Turnip 文档](https://docs.mesa3d.org/drivers/freedreno.html) 和 [Android 构建文档](https://docs.mesa3d.org/android)；Android NDK 二进制不能直接作为 glibc 来宾 ICD。
