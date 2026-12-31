# 阶段 3A：真正 Denial 上游前端硬件边界重构

> 本目录不是新的 compositor，也不是 Denial Mobile 仿制 UI。补丁直接修改 [denialwm/denial](https://github.com/denialwm/denial/tree/66938f648fd7c24134a5d5785a2374ff64d99d9f) 的实际 `deniald` Wayland frontend。**当前只有可供下一阶段使用的前端平台抽象，尚未接入可运行的 Android / GNU 嵌套输出后端，更未运行 Flutter Mobile Shell。** 不把此补丁、阶段 2 C compositor 或 `denial-nested` 彩色拓扑示例说成完整 Denial。

## 1. 补丁与使用方法

- 固定上游基线 `66938f648fd7c24134a5d5785a2374ff64d99d9f`（完整源码工作区外独立检出，原 research checkout 保持干净）。
- `0001-frontend-host-presented-platform.patch`：仅真实 Denial 上游 Rust 源文件，不改 Flutter/Dart Mobile UI、Android app、运行时或发布逻辑。不改依赖锁、Rust 版本、Cargo feature 或 DRM 默认入口。
- `verify-patch.sh`：仅检查对精确、干净基线可应用，不修改上游；`test-policy.sh`：编译补丁中的实际 Rust capability policy，无需 DRM/Smithay/图形环境。

```sh
git clone https://github.com/denialwm/denial.git Denial
git -C Denial checkout 66938f648fd7c24134a5d5785a2374ff64d99d9f
./verify-patch.sh Denial
git -C Denial apply 0001-frontend-host-presented-platform.patch
./test-policy.sh Denial
# 真正 deniald 的编译检查，需上游文档列出的 Linux dev libraries：
cd Denial/compositor
cargo +1.98.0 check --locked --features flutter --bin deniald
```

注：patch 文件路径按实际工作目录调整。`RUSTC=...` 可给独立测试脚本显式指定 pinned rustc。上游 `rust-toolchain.toml` 固定 Rust `1.98.0`，Smithay git rev `24647fc8d00131eb7f388efed26e35ea316b0018`，实际 `Cargo.lock` 不变。

## 2. 为什么从这一处做移植

上游 `compositor/src/bin/deniald/startup.rs::run()` 先建立 DRM master/LibSeat/GBM，然后 `wayland_frontend/startup.rs::WaylandFrontend::new()` 又强制接收 LibSeat 和两个 `DrmDeviceFd`：读取 EDID/连接器、DRM syncobj、VR DRM lease、映射 GBM SHM、注册 libinput/udev gamepad rescan。Android Surface 或 GNU/Linux 嵌套窗口不具备这些硬件所有权。即使已经存在阶段 2 的 Android Surface/Wayland transport，原样调用完整 Denial frontend 也无法摆脱硬件参数。直接捏造 `/dev/dri`、seat、DMA-BUF device ID 不可接受。

### 本次真实源码变更

| 路径 | 具体修改 |
|---|---|
| `compositor/src/bin/deniald/startup.rs` | 唯一现有生产入口仍明确构造 `FrontendPlatform::Drm`，传原 `session/seat/device`，**没有新增 CLI 开关或默认走 HostPresented**。 |
| `wayland_frontend/startup.rs` | 构造参数改为 `FrontendPlatform::{Drm { session, seat_name, display_device, render_device }, HostPresented}`。逻辑 Wayland display、xdg/layer-shell、输入 seat、拓扑、应用管理、上游设置与桥接代码保留。HostPresented 没有 DRM device、不访问 EDID、使用现有 CPU `ShmSnapshotPool::new()`，不初始化 libinput/udev。 |
| `wayland_frontend.rs`、`input.rs` | Linux native capture 资源成组保存在 `Option<NativeSeat>`。现有 DRM pause/resume 保持；没有 native seat 时不调用 libinput/udev，也不假称 VT switch 成功（明确返回 unsupported 错误）。逻辑 Wayland seat 仍由 Smithay 初始化；**host 触摸事件注入下一阶段才接入**。 |
| `wayland_frontend/platform_policy.rs` | 抽出真实 constructor 调用的 syncobj probe policy。DRM render 优先、fallback display、same-device/implicit fallback 保持；缺设备时完全不 probe。 |
| `wayland_frontend/headset_lease.rs` | 无 DRM display device 时不创建 `wp_drm_lease_device_v1` global，保留既有 DRM 节点 probe/security filter。 |
| `wayland_frontend/topology.rs` | 初始化和热插拔更新统一允许无 EDID 设备，用已有 `output_metadata::resolve`/unknown fallback；不凭空制造显示器物理参数。 |
| `wayland_frontend/surface_pipeline.rs` | HostPresented 初期 SHM-only，初始化 EGL renderer 时不建立 linux-dmabuf global、screencopy 不宣告 GPU buffer format；拒绝意外 DMA-BUF 导入。既有 DRM v3/v4 feedback 流程保持。renderer 初始化有独立幂等状态，避免无 DMA-BUF global 时重复初始化。 |

这是一条明确的 compile-time 迁移缝：代码仍保留完整 `flutter` feature 所依赖的 KMS crates。**不能因此声称已生成不依赖 KMS 的 Android Bionic `deniald`。** 外层 `startup::run()` 还会打开真实 libseat/DRM；HostPresented 构造当前不被任何已发布的执行路径选择。原 DRM 分支行为设计不变，但未在真实显卡上做回归运行测试。

## 3. 下一步落地，不做假 UI

优先 GNU/Linux ARM64 guest 路线以利用经过锁定的真实 Denial shell/engine ABI，而不是把 glibc engine 装进 Bionic app。已独立核验上游 ARM64 engine 和 AOT release 的源版本对应本基线，但那个 Linux engine 不可在 Android Bionic 上直接加载。真正移植还需要：

1. 在 `deniald/startup.rs` 外抽出真实 host-presented 入口：由宿主尺寸/刷新率构造上游 `OutputSpec`/`TopologySnapshot`，使用 `FrontendPlatform::HostPresented`，并将 Android Surface 生命周期/resize/touch 输入的实际事件送入 Smithay `RuntimeState` 的既有路由；不再进入 DRM/libseat/udev 初始化。调整输入/输出控制接口明确拒绝没有 host 支持的 DPMS/gamma、屏幕捕获/锁屏、系统级快捷键、登录管理功能；本补丁只处理了 DRM 专属全局与 native seat，不处理全部系统功能。
2. `flutter_runtime/engine_session.rs`、`flutter_runtime/output_pipeline.rs` 和 `flutter_event_loop` 当前需要 EGL/GBM/DRM scanout/render slot 与 page flip；将真正 Flutter/Denial scene 的 EGL FBO 输出抽出，交给可测试的 sink。首个 sink 可以是离屏 RGBA SHM/Unix FD（明确 CPU readback 与同步所有权），然后在用户 Android 上通过现有 Surface host 消费真实帧。后续再改为 Android system EGL/Vulkan、AHardwareBuffer。不能用阶段 2 的独立 C server 代替真正 `deniald` 对客户端的 scene 管理。
3. 启动锁定 engine + 匹配真实 ARM64 AOT bundle，显式 `DENIAL_SHELL_PROFILE=mobile`。保留 `dart_shell/lib/main.dart`、`plugins/denial_desktop` mobile layers 和 `packages/denial_flutter_sdk` wire bridge。任何不可用平台服务通过真实 unavailable 状态明确标注。
4. 在实际手机证明 `deniald` 进程、真实 Wayland socket、一个独立 Linux Wayland 客户窗口、真实上游 Flutter Mobile Shell 画面与窗口管理，并测试输入、前后台、旋转、退出回收。GNU ELF 与 Android NDK ELF 不能互载，须分别记录 ABI 和库版本；GPU 加速需另有实际硬件证据。

## 4. 已做的验证与边界

- 精确基线 `git apply --check --whitespace=error-all` 通过；补丁不应用到原 research clone。
- 固定 Rust `1.98.0` 安装到单独工作区，`test-policy.sh` 真实编译 `platform_policy.rs`，4/4 单测通过，包括无硬件不做 probe、DRM render 优先、display fallback 与同设备行为。有上游完整 crate 内的 HostPresented device 空值单测，完整 crate 的 `cargo check --tests --bin deniald` 已通过编译检查，尚未实际执行该项。
- 完整 `cargo +1.98.0 check --locked --features flutter --bin deniald` 初次失败在宿主缺 `libudev.pc`，不是补丁源码编译失败。随后使用 Debian 13 trixie snapshot 的真实开发/运行时包，在工作区内仅解包（未安装到系统）供 pkg-config/链接搜索路径；重试 **完整真实 `deniald` cargo check 通过（2m10s）**，仅未修改 `wire/encode.rs` 中现有 dead-code warning；详细见 `BUILD-RESULTS.md`。这不是 executable link 或运行测试。
- 没有构建 Flutter engine fork、没有修改 UI、没有 run Denial 或用 Android APK 验证此补丁、未 push GitHub。阶段 2 的真实 Wayland server 测试与此 stage3A 上游 refactor 是两个独立结果，不混淆。

## 阶段 3B 后续补丁

参见 [HOST-OUTPUT.md](HOST-OUTPUT.md)：`0002-host-output-plan-flutter-launch-boundary.patch` 依次叠加在 0001 上，提供真正的 host-output topology / Surface generation 与真实 Denial Wayland frontend 和 Flutter engine launch 的接口边界。`verify-series.sh` 可在不修改 research checkout 的前提下验证整个系列；`test-host-output.sh` 运行实际 denial-core 的 host output 单测。仍不是已运行的 Android Denial Mobile。

## 阶段 3C 后续补丁

参见 [HOST-GLES.md](HOST-GLES.md)：`0003-host-owned-gles-rgba-readback.patch` 接上真实 Denial 的 framebuffer storage 与 present callback、将真正的 RGBA8 含代际数据交付 `ReadyOutputFrame.host_rgba`，不借用 dummy DMA-BUF。`probe-host-gles.sh` 已真实通过 Mesa llvmpipe EGL/GLES FBO 分配和像素读回验证，完整 deniald type-check 通过。不声称 HostPresented event loop 或 Denial Mobile Shell 已在 Android 上运行。

## 阶段 3D 首帧启动实验（开发中）

`0005-host-presented-shell-startup.patch` 增加显式、限时的真正 `deniald` 启动路径：
连接宿主 Wayland socket，协商 output geometry，构造实际 upstream
WaylandFrontend、surfaceless EGL、官方 FlutterLauncher 和 host-presenter。
它通过原本的 Flutter Engine 事件与输出队列提交真实帧，不进入 DRM/libseat
会话初始化。原生 KMS 默认入口保持不变。

`build-host-session.sh` 可使用 GNU/Linux 原生或 ARM64 交叉工具链、真实 Debian
开发库和匹配架构的 `libdenialdroid_present.so` 构建该可执行文件。
首次仅使用实际官方 AOT bundle，明确指定真实宿主 socket，例如：

```sh
DENIAL_SHELL_PROFILE=mobile LIBGL_ALWAYS_SOFTWARE=1 \
DENIALDROID_HOST_DISPLAY=wayland-host \
deniald --wayland --no-xwayland --no-polkit-agent \
  --flutter-bundle /path/to/official/flutter --commit-seconds 30
```

此预览要求明确限时（最多 60 秒）或帧数，不提供可用的日常交互桌面。
当前尚未接上完整的输入、旋转、应用窗口 scene/service 与宿主生命周期；
遇到 resize 会明确退出。完整 Cargo 编译检查通过；链接/官方 Shell 实际运行
和 Android 真机启动结果仍需后续验证。

Android 管理界面的「官方 Denial Mobile Shell 首帧预览」需要先安装：
真实 Debian Mesa 软件渲染及依赖、固定官方 ARM64 engine/AOT 软件包，和
只用于提取正确 ICU 数据的同版本官方 amd64 包。需要网络与几百 MB 可用存储；
下载包与关键候选文件 hash 均严格验证。安装不执行官方包的 maintainer scripts，
保持原始 ARM bundle，不安装 x86 代码。之后可尝试真实 JNI/Wayland 之外的
GNU/Linux `deniald` 进程；APK 不是仅靠静态截图的桌面。

ARM64 构建依赖固定 Debian 13 trixie 20261221T000000Z 官方签名 snapshot 的
ARM64 .deb（hash 清单 `arm64-debian-build-libs.sha256`）；使用实际 GNU
GCC 14 sysroot、Rust 1.98.0 的 aarch64-unknown-linux-gnu std，链接全部
真实系统库。补齐 transitive DT_NEEDED 依赖，不使用 stub。
`prepare-preview-asset.sh` 将实际链接的 ELF strip 并验证 AArch64、GNU
interpreter、64 KiB PT_LOAD、真实 presentation 库依赖，再复制成 APK asset。
`deniald-preview` 不是 JNI 库，也不依赖 Android Bionic。

## 阶段 3E：真实多点触控源码（未打包）

`0006-host-wayland-touch-input.patch` 和 `presentation/denial_present.c`
新增实际 wl_seat/wl_touch 客户端订阅、按代际验证的触控传输、原版
FlutterRuntime InputQueue 及 engine process_input_batch。真实 C/Rust
socketpair 协议测试已通过双指、时间回绕、resize/cancel 等场景。
仅供当前官方 Shell 实验；尚未将触控分发给内部 Linux 应用窗口，
不宣称真机输入已验证。不使用假 libinput 事件，且不将 Wayland
的 wrapping 毫秒误作 Flutter 引擎单调时钟。

本检查点保留已验证的 Dev3 预编译资产，不是 Dev4 APK。构建新预览时
必须重新编译同一版本 GNU ARM64 presentation library、真实 deniald
以及 APK，不能把旧 prebuilt 包装后宣称含触控功能。

`0007-host-real-scene-publication.patch` 将真实上游 Wayland scene
同步、现有窗口命令处理与 input layout 安装接入 host preview 的实际
事件循环。官方 Shell 启动时即使没有客户窗口，也需要实际发布初始空
窗口列表；不能依赖伪造窗口状态。输出控制发布器改为可选，KMS 入口
保留原始行为，host 不伪造物理输出控制服务。该源码路径仍未证明内部
Linux 窗口真正可用：应用启动调度、客户端输入路由、持续 frame tick
及正确呈现反馈需继续实现；不将 host frame callback 冒称 KMS page flip。

## 内置键盘（0016）

HostPresented 入口现已接入真实上游 Shell 键盘服务，消费官方
Flutter wire KeyboardCommand 并沿既有 Smithay/XKB/Wayland text-input
及 Flutter editor 事务路由；不借用 Android 系统键盘，不放宽认证边界。
回归检查和验证边界见 [INPUT-TEST-RESULTS.md](INPUT-TEST-RESULTS.md)。

## 官方 Settings 设置服务（0017）

使用同一上游真实私有 control socket 与 SettingsManager revision/commit。
官方壁纸和外观设置的文档读写/订阅已接入 host session，输出尺寸仅报告真实
Surface，尚不支持的系统控制不会冒充成功。验证边界见
[INPUT-TEST-RESULTS.md](INPUT-TEST-RESULTS.md)。

## 内置键盘避让（0018）

仅 Android HostPresented 使用官方可配置 `osk.resizeApps=true` 默认值，
保留旧用户的明确选择。官方 Flutter PanelMotion 驱动真实 Smithay
xdg_toplevel 的窗口高度，关闭键盘时恢复；无 Android IME 或静态 UI
模拟。窗口原有 fullscreen / keyboard-insets 协议行为保留。
