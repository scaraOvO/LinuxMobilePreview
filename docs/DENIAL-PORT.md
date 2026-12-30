# DenialDroid：Denial 原生移植研究（阶段 0）

**结论：应移植真正的 Denial compositor 与其锁定的 Flutter Mobile Shell，而不是用 Android View/Compose 或 Flutter 重新画一套类似界面。** Denial 现有的 ARM64 产物是 GNU/Linux 桌面/手机 Linux 会话，不是 NDK Android 应用。PRoot 可以提供 Linux 用户空间，不能提供缺失的 DRM/KMS master、seat 或驱动 ABI。当前上游没有现成 Android Surface backend。以下是源码审阅与设计，**本阶段尚未编译或运行 Denial、尚未验证 Android 图形/Wayland 兼容性、没有 GPU 加速实测**。

## 1. 固定的研究依据

本地实际检出以下仓库，路径均相对于研究目录；不把仓库 README 中其他机器的测试视为本项目测试。

| 仓库 | 实际 HEAD | 重点 |
|---|---|---|
| [denialwm/denial](https://github.com/denialwm/denial/tree/66938f648fd7c24134a5d5785a2374ff64d99d9f) | `66938f648fd7c24134a5d5785a2374ff64d99d9f` | 真正的 Rust compositor、Linux 后端、Flutter Mobile Shell |
| [tiann/iDroid](https://github.com/tiann/iDroid/tree/a3cceb6e0b761d7899363f46a7b4b23e3116329b) | `a3cceb6e0b761d7899363f46a7b4b23e3116329b` | Android 前端与 GPU host / buffer 交换范例 |
| [termux/termux-x11](https://github.com/termux/termux-x11/tree/13d796df32cb83b35921b6263f724ced82d7a03c) | `13d796df32cb83b35921b6263f724ced82d7a03c` | Android 窗口、NDK EGL、Unix socket 与 PRoot 图形会话范例 |

### Denial 的编译锁

`denial/rust-toolchain.toml`：Rust `1.98.0`，edition 2024；`compositor/Cargo.toml`：Smithay、smithay-drm-extras 来自同一 git rev `24647fc8d00131eb7f388efed26e35ea316b0018`。同时固定 wayland-server `0.31.13`、wayland-scanner `0.31.10`、winit `0.31.0-beta.2`、calloop `0.14`、ash `0.38.0`、gpu-allocator `0.28.0`、zbus `5.18.0`，并本地 patch `drm`、`polling`。完整精确解析版本以 `compositor/Cargo.lock` 为准，不应将依赖整体升级来掩盖移植错误。

`dart_shell/pubspec.yaml`：Flutter `3.50.3`、Dart `^3.13.0`，许多依赖通过工作区相对路径访问 `packages/`、`plugins/`、`protocol/generated/dart`，另有锁定的第三方插件。`prebuilt/flutter-engine/SOURCE_LOCK.json` 指定 Flutter fork `https://github.com/denialwm/flutter.git` 分支 `denial/3.50.3`，commit `d427f684692103d52943240a392c0d009e91987c`（对应上游 `493b58a7f990b9f69491a0116208c713946ece77`），Skia `0e5d8d1be81b22f5529a41cf4810dd89b63527ba`，depot_tools `580b4ff3f5cd0dcaa2eacda28cefe0f45320e8f7`。这些是源码锁，不代表已经获得可运行的 Android engine。`prebuilt/flutter-engine/linux-arm64-release/` 仅见构建记录及哈希，无 `.so` 文件；其他预构建记录主要是 Linux x64。须为目标 libc、CPU 架构以及相同 engine ABI 编译/获取匹配的产物，并使用配套 `gen_snapshot` 产生 ARM64 AOT shell。

## 2. 真 Denial 的执行路径与移植断点

审阅路径以 `denial/` 为根。

| 层级 | 源码位置与观察 | 迁移策略 |
|---|---|---|
| 可执行入口 | `compositor/Cargo.toml` 声明 `deniald` 要求 `flutter` feature，而 `flutter` **强制引用 `kms`**；`kms` 激活 Smithay 的 drm、gbm、libinput、libseat、udev、desktop、renderer_gl、wayland_frontend。 | 拆分 `frontend`/`shell`/`output` feature，新增 Android 或嵌套呈现后端；不能只把 `flutter` feature 打开就期望 Android 编译成功。 |
| Linux 启动与生命周期 | `compositor/src/bin/deniald.rs` 的 `main()` → `denial_main()`（GPU 软件回退、CPU 等环境初始化）→ `deniald/startup.rs:run()`；默认 device 在 `options.rs` 是 `/dev/dri/by-path/pci-0000:0a:00.0-card`。`startup.rs` 在 `LibSeatSession::new()`、`session.open()`、`DrmDevice::new()` 初始化后还强制 atomic modesetting，订阅 DRM vblank/page flips、udev，创建 WaylandFrontend。`kms_session.rs` 处理 libseat pause/resume 和 atomic commit。 | Android app 内不能以这一时序控制 SurfaceFlinger。保留共用事件循环、拓扑、管理逻辑，Android Surface 生命周期替代 seat/VT/KMS/udev。使用 Activity/Service 的确定生命周期，不接管 Android 的实际显示控制器。 |
| Wayland 管理协议 | `compositor/src/bin/deniald/wayland_frontend/startup.rs:WaylandFrontend::new()` 建立 `Display<RuntimeState>`，注册 `wl_compositor v6`、xdg_shell、layer_shell、text-input、wl_shm、dmabuf 等；当前构造函数必须接收 `LibSeatSession`、display/render `DrmDeviceFd`。同目录 `handlers.rs`、`surface_pipeline.rs`、`window_layout.rs`、`window_management.rs`、`mobile_splits.rs`、`focus.rs` 处理应用窗口与输入。 | 将硬件会话参数抽出或分成可选接口；从最低协议子集 `wl_compositor`、`wl_shm`、xdg_wm_base、seat、output 开始；保留原生窗口生命周期与 Denial 布局代码。无 DRM 支持不能注册虚假的 dmabuf feedback 或 drm syncobj。 |
| 缓冲与纹理 | `wayland_frontend/shm_pixel_copy.rs` 已包含 Linux Wayland SHM RGBA 存储及 aarch64 流式拷贝；`surface_pipeline.rs` 探测 `Bind<Dmabuf>`、`DmabufFeedbackBuilder::new(node.dev_id(),formats)`，队列处理真实外部缓冲；`flutter_runtime/renderer/texture.rs`、`native_window.rs`、`native_window_gl.rs` 负责客户窗口树、外部 texture、生命周期、合并。 | 第一阶段保留经真实 wl_shm 输入的 compositor 纹理；第二阶段才导入经实测支持的 GPU buffer。不能把截图/模拟纹理描述为应用窗口。 |
| Flutter engine 宿主 | `compositor/flutter-engine/src/sys.rs` 包含 Flutter Embedder C ABI（Run/Initialize、窗口尺寸、pointer/key/platform message、AOT、任务线程）；`host.rs` 通过运行库加载 embedder，`scene.rs` 是自定义场景 ABI；`compositor/src/bin/deniald/flutter_runtime/engine_session.rs`、`output_pipeline.rs`、`renderer.rs`、`renderer/gl.rs`、`scene_bridge.rs`、`platform_dispatch.rs` 与 Flutter 的真实 shell 互通。 | 移植 fork 的 engine/embedder 和宿主适配层，而非替换为库存 Android Flutter Activity。Native `libflutter.so` 的 Android Java embedder 不等于 Denial 的私有 C ABI；需检查所有导出、AOT 匹配及 layers 的行为。 |
| KMS/Stagecraft | `compositor/kms/src/{kms_render.rs,egl_context.rs,drm_vulkan.rs,gpu_transfer/,client_release.rs}` 表达 GBM/DRM 所有权；`compositor/stagecraft/Cargo.toml` **直接依赖 `denial-kms`**、Smithay DRM/GBM/EGL/desktop。`docs/STAGECRAFT.md` 表明锁定 Flutter fork 的 `DenialCutEntry`、`SubmitDenialLayered`、`DenialStageScene` 配合 Stagecraft Vulkan composer；Vulkan 不可用时同一分层模型经 engine GLES 合成。`docs/GPU_TRANSFER.md` 记载 DMA-BUF modifier/fd/fence 探测，不盲目认定跨 GPU import 成功。 | 抽取 GPU renderer 与 presentation ownership；先验证 Android 原生 GLES + fork engine 场景，然后推进 Android Vulkan/AHB 的 Stagecraft。不能把普通 Flutter widget screenshot 说成 Stagecraft。 |
| 无硬件 `nested` | `compositor/src/main.rs` 的 `denial-nested` 初始化 winit/GlesRenderer，枚举 horizontal/vertical/l-shape/mixed topology，画彩色矩形并 submit；键盘 handler 为空。 | 可作低层输出探针，不是完整 compositor/mobile shell。禁止将运行 `denial-nested` 报为 Denial 已移植。 |
| 外部系统服务 | `compositor/{authentication,system-controls,platform}` 依赖 PAM/fprintd、libloading、zbus 等；`startup.rs` 调用 CPU/RTKit、上一图形会话处理、portal IPC；`compositor/denial-portal`、`flutter_runtime/platform_dispatch.rs` 与 Linux 服务交互。 | Android 主机功能走公开 API/JNI（音量、屏幕尺寸、网络可见性、输入法、权限等），Linux rootfs 会话可拥有自己的 D-Bus；无法提供的功能明确 unavailable，不伪造电量/网络/权限状态。不得模拟通过 Denial 锁屏获得 Android 系统级解锁。 |
| Xwayland | Default feature `xwayland`，`wayland_frontend/xwayland.rs` 与 `xwayland_exec.rs` 是上游 X11 兼容层，并非 Termux:X11。 | 第一阶段只启用 Wayland 原生客户端；之后在 Linux rootfs 检查匹配的 Xwayland、DISPLAY、socket 与 GLX。 |

另见上游 `CROSS_BUILDING.md` 明确 ARM64 构建需要目标 Linux libc 的 sysroot（DRM/EGL/GBM/libinput/libseat/udev/libxkbcommon/Fontconfig/GTK 3 等），Android NDK sysroot 不能直接替代。PRoot 运行 GNU ELF 与 NDK 编译 Bionic `.so` 必须分开；不把 `/usr/lib/libflutter_engine.so`（glibc）直接 dlopen 到 Android app（Bionic），也不把厂商 Android EGL `.so` 直接链入 Linux glibc 进程。

## 3. Mobile Shell 不是一个独立 APK

`dart_shell/lib/main.dart` 调用 `runDenialShell`，组合 `ReferenceDesktop(...).createShell()` 及 Denial Clock、Launcher、Mix、Pets、TopBar 等上游插件。显式环境变量 `DENIAL_SHELL_PROFILE=mobile` 才进入 Mobile 模式：`plugins/denial_desktop/lib/src/state/reference_shell_profile.dart` 默认 desktop；`plugins/denial_desktop/lib/src/core/denial_shell.dart` 根据 `ReferenceShellProfile.mobile` 选择 `_PhoneDeskScene` 与手机布局，包含 `StagecraftCursor`、`ShellTextFieldKeyboard`、遮罩、锁屏与应用场景。真正手机组件位于 `plugins/denial_desktop/lib/src/features/mobile/`（`mobile_application_scene.dart`、`mobile_primary_window_stage.dart`、`mobile_split_window_stage.dart`、`mobile_launcher_layer.dart`、`mobile_system_overlay_layer.dart` 等）。

`packages/denial_flutter_sdk/lib/src/core/denial_shell_bootstrap.dart::runDenialShell()` 读取 `StartupEnvironment`、`RuntimePaths`、壁纸/本地应用配置、加密 home、frame telemetry、touch sampling，然后运行 Riverpod scope。`packages/denial_flutter_sdk/lib/src/platform/` 的 bridge、`denial_wire.dart`、`bridge/{platform_transport,events_client,input_client,windows_client,displays_client,session_client}.dart` 依赖 native channel；客户端窗口通过 `widgets/window_texture_rect.dart` 的真实 texture 及 native scene 驱动。统一保留 `protocol/generated/` 对应 schema，并在 Android wrapper 上为系统服务增加真实实现或 unavailable 返回。仅复制 Flutter shell 但未连接真实 window manager，不算完成移植。

应保存源码版本、engine 库哈希、AOT shell 哈希、进程启动参数、真实 Wayland socket、`wayland-info` 的 globals 协议日志和窗口 client PID；证明用户看到的是上游代码的运行结果，而非 Android 占位布局。

## 4. Android Surface、Wayland 与 PRoot 的接口选择

推荐长期结构（无 root/无需禁用 SELinux，Android 主机始终拥有显示控制权）：

```
Android Activity / Service (Java/Kotlin, Bionic)
     SurfaceView + JNI → ANativeWindow (EGL/Vulkan, Android vendor/可选 Mesa)
                          ↑ 实际 shell/compositor 图像，生命周期有界
                   Denial Android backend / renderer
                ← upstream Flutter embedder + Denial Mobile Shell
                   ↑ real Wayland protocol on owner-only AF_UNIX
Linux ARM64 rootfs (PRoot / glibc) → Wayland clients, session D-Bus, Xwayland(后续)
```

**两种可分阶段实现的方案**：

* 长期原生 Android 后端：NDK/Rust `aarch64-linux-android` + Bionic，通过 JNI 将 `Surface` 转成 `ANativeWindow`；`eglCreateWindowSurface`/`eglSwapBuffers` 或 `VK_KHR_android_surface` 真实呈现，在与 Android Surface 同一进程保有 NDK window 引用。Rust compositor 将磁盘/系统服务/KMS 耦合抽离后使用原生 `wayland-server`；Linux rootfs 客户只需要私有 Unix socket 以及支持的缓冲协议。成本最高，但没有 CPU 传最终画面的必然损耗。Android 上游 NDK `AHardwareBuffer` 可用于图像跨进程，API 26 起；Android native SurfaceControl API 29 起。是否可用、AHB 格式与 GPU import/sync 支持应实测。
* 可选的早期 GNU/Linux 嵌套后端：保留 `aarch64-unknown-linux-gnu` + GNU rootfs 与匹配的 Linux Denial engine，对上游 `deniald` 实现不依赖 DRM/KMS 的嵌套/离屏 output backend，使用真正 wl_shm/CPU buffer transport 或受控的可验证 GPU broker 发送合成帧给 Android Surface。这个路线可能较少修改 Dart/engine ABI，但**仍需要实现真实的 Denial output backend**，且通常只能先作为 CPU/兼容性基线；上游 `denial-nested` 彩色块示例不够。如果借助 Termux:X11 作为初期 X11 output host，则也要将真正 `deniald` 迁移到 Winit/GLES（而非目前只有 topology demo），并解释 X11 host 只是输出载体。

Unix socket 采用应用私有目录下 `XDG_RUNTIME_DIR`（0700、路径长度满足 `sockaddr_un`；PRoot 内以同一文件路径 bind mount 到 runtime 目录），服务器只在受控路径监听且验证连接权限，应用 UID/SELinux policy 保持原样；Linux 客户继承 `WAYLAND_DISPLAY`。PRoot 不是安全隔离沙箱，来宾 pseudo-root 不得作为 Android 权限提升或 Linux 多用户安全边界。协议里的真实 FD/SCM_RIGHTS 在同主机上可以作为探索目标，但须在目标 Android、实际 PRoot 绑定路径和 SELinux 限制下测试 fd 传输、`mmap`、同步及关闭释放；PRoot 不能新增 USB、GPU 节点、DRM master 或 root capabilities。

输入使用 MotionEvent/KeyEvent 的 pointer id、down/move/up/cancel、触点坐标、时钟和旋转比例映射到 Denial 输入队列；IME 用 InputConnection 提交文本与编辑操作；按窗口 generation 处理 `surfaceCreated/Changed/Destroyed`，render thread 在 Surface 失效时停 swap、释放 EGLSurface/VkSurface 和 ANativeWindow；Android back/foreground/background 生命周期与应用 foreground service 只能在 Android 授权范围内运行。合成器不能接管系统导航、锁屏或抢占其他 Android app。

NDK 官方文档：[ANativeWindow](https://developer.android.com/ndk/reference/group/a-native-window)、[AHardwareBuffer](https://developer.android.com/ndk/reference/group/a-hardware-buffer)、[稳定原生 API（SurfaceControl / EGL）](https://developer.android.com/ndk/guides/stable_apis)；这些公开接口不证明某硬件的 AHB 与 Linux DMA-BUF 可互通。

## 5. iDroid 和 Termux:X11：借鉴实际机制而非直接搬用整套

### iDroid

`iDroid/gpu/README.md`、`docs/architecture.md` 指明 Metal guest → `kernel/gpu.cpp`/`gpu_link.h` → Android `gpu/host/gpu-host.cpp` 里的 reims-vgpu + metal2vulkan；这不是 Wayland compositor。可借鉴之处是 Android GUI 如何消费 GPU buffer，而不是移植 Metal 或 iOS 私有 ABI：

* `app/src/dev/idroid/panel/{Gpu.java,DisplayLink.java,PhoneDisplay.java,ScreenActivity.kt}` 管理 host 与 display app；`app/jni/display.c` 的 `apply`、AHB receive、`ANativeWindow_fromSurface` 和 native SurfaceControl layer 消费真实帧；按 buffer ID、acquire/release 生命周期正确回收。
* `gpu/host/display_out.hpp` 持有 AImageReader / ANativeWindow，输出 AHardwareBuffer 给 app；`display_socket.hpp`、`display_events.hpp` 是输出协议与进程协调。观察其 ring、异步 fence、generation/resize 处理；不搬运 iOS guest 或固件。
* `gpu/host/vulkan_shim.c` 支持 libadrenotools 加载自定义驱动，并有 PanVK 验证避免 silently fallback；`scripts/build-gpu.sh` 的 Turnip build 使用 `-Dplatforms=android -Dandroid-stub=true -Dvulkan-drivers=freedreno -Dfreedreno-kmds=kgsl`。其 PanVK 是 kbase 适配 fork：`gpu/sources.lock` 固定 `mesa fe24cbaefe403aad62f8f4705612a68cbf68cc9a`、`libadrenotools 8fae8ce254dfc1344527e05301e43f37dea2df80`、`JimVulkan/mali-panvk f43437501d8cd8c0733327adaf87d818d86ce64b`。这些源码锁及 patches 为参考；尚未获得/构建这套驱动，也不承诺兼容目标设备。
* iDroid 的 Android 11+ GPU、Adreno/Mali 等结果属于 iDroid 上游，不是 DenialDroid 的测试；Android 10 CPU fallback也不能直接迁移成我们的最低系统版本。

### Termux:X11

* `README.md`：它是独立 X server + Android app + companion package，PRoot 使用 `--shared-tmp` 共享图形 socket，Android 7+；**不是 Wayland server**，不能直接替代 Denial 的 `wayland_frontend`。
* `lorie/src/main/java/com/termux/x11/LorieView.java` 的 SurfaceHolder callback 处理尺寸和销毁；`lorie/src/main/cpp/lorie/cmdentrypoint.cpp` 通过 `ANativeWindow_fromSurface`；`renderer.cpp` 调用 `eglCreateWindowSurface` 与 `eglSwapBuffers`。
* `lorie/src/main/cpp/lorie/buffer.c` 的 `LorieBuffer` 可处理 AHardwareBuffer 与文件 FD，按实际探针判定 EGL import/替换 AHB/复制回退；`xserver/InitOutput.c` 的 DRI3 路径处理 `RAW_MMAPPABLE_FD`、`AHARDWAREBUFFER_SOCKET_FD` 与 LINEAR 限制。这些是 X11 特定约定，并非标准 Wayland `zwp_linux_dmabuf_v1` 等价物；不能直接照抄私有 gralloc handle 处理到跨厂商实现。
* `binder-adapter.cpp` 存在 Android 34+ `ANativeWindow_readFromParcel`、早期 JNI/私有 libgui 路径。DenialDroid 第一版优先同进程 JNI 和公开 NDK API，避免 vendor/版本私有 ABI。Termux:X11 文档某些 root/chroot 步骤涉及 SELinux，本项目不采用。

## 6. Mesa/GPU 方案和边界

基于 Mesa 官方文档 [EGL](https://docs.mesa3d.org/egl.html)、[Freedreno](https://docs.mesa3d.org/drivers/freedreno.html)、[Panfrost/PanVK](https://docs.mesa3d.org/drivers/panfrost.html)、[Zink](https://docs.mesa3d.org/drivers/zink.html) 及 iDroid 源码，先使用 Android 系统 GLES/EGL/Vulkan，运行实际 capability probe，再考虑 Mesa。Mesa 主仓库本阶段未克隆，驱动与 Android WSI 源码未构建；不能从文档推断某手机可用。

| 路线 | 用途及代价 | 接受证据 |
|---|---|---|
| Android system EGL/GLES | 优先将 Denial/engine 最终渲染目标移到 ANativeWindow；厂商驱动已接 Android gralloc、BufferQueue、SurfaceFlinger。 | `eglQueryString`、`glGetString(GL_VENDOR/RENDERER/VERSION)`，真实测试纹理 → surface；截图/设备端 timing。没有外部 GPU buffer 不宣称 Linux 客户 GPU 加速。 |
| Android system Vulkan | 后续 Stagecraft native presenter，需 Android surface、外部内存、fence、正确 swapchain + queue ownership。 | `vkGetPhysicalDeviceProperties`、EXT/KHR extension、AHB import/export 特性、实际跨 buffer/fence round trip；实际提交成功；不是只打印 GPU 名称。 |
| Turnip | Mesa Freedreno Vulkan 驱动，用于支持的 Qualcomm Adreno；iDroid 的 `kgsl` 代码路径需要兼容内核/驱动和 loader。 | 真正加载所选 ICD，检查 `driverName/driverInfo`、vk pipeline/WSI，避免系统 driver 静默替代。不能按 Adreno 品牌保证全部型号，更不能给 Mali 用。 |
| Panfrost / PanVK | ARM Mali 的 GL/Vulkan；上游 Mesa mainline DRM 与 Android kbase 不是同一个稳定 ABI。iDroid 使用特定 PanVK fork。 | 设备 GPU/内核接口、确切 Mesa 版本、WSI/AHB/vulkan pipeline 测试。未拿到目标设备之前不写兼容性承诺。 |
| Zink | Mesa Gallium OpenGL→Vulkan；可探索给 Linux GL 客户或 compositor 提供 GL，前提有相应 Vulkan/WSI driver、libc 与外部 buffer 协议。 | 验证 `glxinfo/eglinfo`、renderer 实际为 Zink+实 GPU，而非 Zink+lavapipe；并确认图像送入 Denial / Android 的途径。 |
| virgl/venus 类 GPU broker | 长远可为 glibc Linux 客户将 GPU 命令转入 Bionic host，需对应 guest driver、host renderer/transport、协议和安全验证，PRoot 不自动创建 virtio-gpu/DRM 设备。 | 客户真实 GL/VK 绘图、host GPU timing、输入 buffer 可用；禁止把 `DISPLAY` 设置成功当作 GPU 加速。 |
| llvmpipe/lavapipe / SHM | 明确 CPU 软件基线，便于先验证真实 Wayland 客户/窗口/输入。Android GPU 可以呈现这张 CPU 内容但客户本身仍是 CPU 渲染。 | 输出分别标明 `client: CPU`, `compositor: CPU/GPU`, `presentation: CPU/GPU`；不假报 hardware accelerated。 |

Wayland linux-dmabuf 的格式/plane fd/stride/offset/modifier 和 Android AHB 的 native_handle 不等价。必须查能力并传 FD 进行真实 import；同步采用明确的 acquire fence 和 release fence（EGL_ANDROID_native_fence_sync / Vulkan sync-fd/AHB，实测后启用），保持 owns-fd、close 与 buffer lifetime 语义。不得拿 fd 当像素内存直接读 tiled/compressed buffer，不能猜 stride/modifier，也不能用不存在的 DRM dev_t 向客户端发布 dmabuf-global。最小阶段用 `wl_shm` 将有界损伤区上传到 GLES texture；要申报零拷贝必须确认生产、合成、显示链路没有 CPU readback/copy，而非仅看到 AHardwareBuffer。

## 7. 后续工程里程碑与验收（目前仅研究）

| 阶段 | 必须交付 | 不能宣称的功能 |
|---|---|---|
| 0：固定上游、架构验证（本文件） | 保存精确 HEAD/源码锁、完整移植断点、实际 Android API/GPU 参考；将 JNI Surface 与 Linux ABI 隔离。 | 无可运行 Denial/APK/GPU 性能。 |
| 1：Android 宿主+Linux 用户空间 | 启动/退出真实 PRoot rootfs；用 native probe 证明 `SurfaceView` 生命周期、Unix socket、跨进程 `wl_shm`/FD 或标明不支持；记录 GLES/Vulkan 能力。占位 probe 只用于开发，面向用户页面明确标为 diagnostics。 | 不把 terminal/diagnostics 叫作 Denial Mobile Shell。 |
| 2：真正 Denial 的 Linux/Android output backend | 锁定代码，抽取 renderer/output backend、注册真实 Wayland socket、`wl_shm`/xdg/seat/output；构建与目标 libc 兼容的 `deniald`；`wayland-info`、一个独立 Wayland client（如 `weston-simple-shm`）真实显示、configure/close；键盘/触摸事件送入真实 seat。 | 不拿 `denial-nested` 的彩色 topology demo 代替 compositor。 |
| 3：真实 Mobile Shell | 编译锁定 Flutter engine fork + 对应 ARM64 AOT bundle，启动 `DENIAL_SHELL_PROFILE=mobile`，上游 widget tree 渲染；真实独立 Linux 客户窗口打开、显示、切换、关闭；launcher 读取实际 `.desktop` 应用并启动真实进程。验证屏幕旋转、暂停/恢复、IME/实体键盘、窗口 focus、移动 split/fullscreen 与触摸。 | Linux 功能的 Android 替代部分应明确 unsupported；Android launcher 级接管不是目标，也不仿造 Denial 交互以“通过”测试。 |
| 4：GPU 优化和兼容 | 在真实至少一台 ARM64 Android 设备验证 system EGL/Vulkan；区分 shell/clients/present；后续按实测能力接 AHB/dmabuf、Stagecraft、可选 Turnip 或 PanVK、Zink/代理。测试 resize/rotate/background 100 次，记录内存、fence、GPU 帧时间及复制次数。 | CPU 回退不算 GPU 加速；未测的 GPU/Android 版本不作通用兼容声明。 |
| 5：完整用户产品 | 自包含安装包、版本/许可证/源码锁、可复现 host build、rootfs 验签/可信哈希、权限说明、退出/清理、前台行为、失败诊断、无网冷启动（如果 rootfs/应用已安装）；真实 device 人工及自动测试。 | 构建 APK 不等于运行成功，更不等于完整 Denial。 |

建议验收记录格式：`revision: ...; abi: glibc|bionic; profile: mobile; engine commit/hash: ...; bundle hash: ...; compositor process: ...; wayland socket: ...; client process/window: ...; client/compositor/presenter renderer: ...; verified device: ...; unknown: ...`。在没有真实构建输出与 device trace 的情况下，默认 `not tested`。开发者可把探针和 mock 用于单元测试，但真实交付的“启动 Denial”按钮只应启动/停止真实 Denial 进程并根据进程与协议状态更新界面。

## 8. 发布边界

Denial `LICENSE`、各 crate/package 的 license 字段以及 `TRADEMARKS.md` 是分发条件，不能因改名为 DenialDroid 抹去版权；Denial 主 compositor Cargo manifest 为 GPL-3.0-or-later，Flutter embedder wrapper crate 标 BSD-3-Clause，资产与第三方组件有其他条款。iDroid、Termux:X11 仓库许可证见各自 LICENSE；仅引用研究，不将其整套代码/厂商 GPU blob、Apple 软件或未经许可素材混进项目。移植或动态分发前核对具体文件/依赖的许可证、NOTICE、对应源码提供责任与品牌使用，且在 README 中说明 DenialDroid 是非官方项目。此阶段没有向 GitHub push、没有 APK 或 GPU 驱动产物。
