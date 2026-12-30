# 阶段 3B：真正 Denial 的 host output 几何/代际与 Flutter 启动边界

此补丁接续 `0001-frontend-host-presented-platform.patch`，仍然直接修改真实 `denialwm/denial` 基线 `66938f648fd7c24134a5d5785a2374ff64d99d9f`，**不是独立仿制界面或伪造图形运行结果**。第二个补丁是 `0002-host-output-plan-flutter-launch-boundary.patch`；必须先应用 0001，再应用 0002。没有新 CLI、没有声称运行 Denial Mobile、没有修改 Android 应用/JNI 或发布 APK。

## 已实现的实际源码接口

1. `compositor/core/src/host_output.rs` 新增 `HostOutput`，用现有 `TopologyManager`、`OutputSpec`、`AtlasPlan`、`RenderOutputPlan` 形成真正 Denial 单输出拓扑，输入是宿主真实 Surface 像素尺寸、density/scale_120、宿主提供的名义 refresh 与 native surface generation。output ID 是逻辑本地 ID，不是 DRM dev_t；Android Surface 自身已旋转，故输出 transform=Normal，不双重旋转。保护边长、scale 与 refresh；空/非法几何不改变已有布局。
2. 区分 native surface generation 与 Denial topology epoch：同窗口 resize 更新实际 render-plan 代际、旧完成事件被拒；同尺寸的 Surface 重建保持拓扑 epoch 但必须更换真实 backing storage，旧 native generation 回包被拒。这解决的是 SurfaceView 重建时图像/缓冲生命周期边界。host pause/detach 禁止 accept present，并保留最后逻辑布局；真实 adapter 仍需停止 presenter、释放/保活正确缓冲，且通过可靠有序事件送入同 generation 的 resize。
3. `compositor/src/bin/deniald/wayland_frontend/startup.rs::new_host_presented()` 直接调用 **原 Denial 的 WaylandFrontend::new** 和第一补丁的 HostPresented 模式，使用真实 `HostOutput::snapshot()`，返回 `WaylandFrontend` 和 `HostOutput` 所有权；没有加入独立模拟 compositor。初期 SHM-only 路径明确拒绝 Xwayland 配置，不伪装为已支持。
4. `apply_host_geometry()` 先在独立候选 topology 上验证，再调用原 Denial `update_topology` 更新真实窗口/输出逻辑，成功才接受新几何；禁止对 DRM frontend 错误调用。若真正 `update_topology` 中途失败，外层 host runtime 必须停止/重建，不能假称全量回滚。如果尺寸未变但 Surface generation 换了，返回 `surface_replaced` 让 presenter 单独重建存储与生命周期（当前没有实际 presenter）。
5. `compositor/src/bin/deniald/flutter_launcher.rs` 新增 `FlutterPresentationTargets` 和 `start_with_presentation_targets`。真正 Flutter runtime 的引擎启动/恢复只需要真实 EGLContext、实际借用的 renderer target pools、拓扑/Atlas、名义 refresh；不再由内部持有 `Scanout`、`OutputSwapchains` 或依赖 CRTC 属性来开始 engine。既有 KMS `start_with_targets` 是适配器：每次启动/回退仍验证 primary plane `IN_FENCE_FD`，仍使用原实际 swapchain buffers 和最高刷新率，并调用对应 renderer/engine。不会把没有实际 storage 的 pool 当成可呈现输出；空 pool 集合及零 refresh 被拒。既有 Flutter runtime factory、AOT/JIT、recovery、prepared target 生命周期逻辑保持原路径。**这里仅挪开启动的 KMS 型依赖；当前 `OutputRenderTargetPool` 仍是 DMA-BUF 型真实存储，尚不能接受 Android AHB 或纯软件 FBO。**

## 验证与复现

```
# 只校验补丁系列，对 research/denial 不做修改
./verify-series.sh /path/to/clean/Denial
# 应用补丁（确认基线为上面的 commit）
git -C /path/to/Denial apply /absolute/path/to/0001-frontend-host-presented-platform.patch
git -C /path/to/Denial apply /absolute/path/to/0002-host-output-plan-flutter-launch-boundary.patch
./test-host-output.sh /path/to/Denial
# 完整真实 Denial compositor + test targets 模块编译（环境见 BUILD-RESULTS.md）
cd /path/to/Denial/compositor
cargo +1.98.0 check --locked --features flutter --bin deniald --tests
```

真实 `denial-core` 上的测试已运行 PASS 4/4（Rust 1.98.0）：1080x2400、scale=2、120 Hz → 实际 Denial atlas/负数 Flutter view ID/目标尺寸；同 Surface 横竖 resize 递增 topology epoch；detach→同尺寸 Surface 重建拒旧回包；错误/过期参数不改变现有 state。补丁系列在干净基线上独立临时 clone 逐个 `git apply --check`、`git apply` 均通过。完整真实 `deniald` ＋ tests type-check **通过（1m09s）**，仅未修改的 `wire/encode.rs` 中已有 unused method 警告；测试目标编译通过，但未执行完整测试套件，实际执行的仅 4 个 denial-core 聚焦测试。详见 `BUILD-RESULTS.md`。

## 阻塞真实可运行 HostPresented 的精确位置

- 外层 `compositor/src/bin/deniald/startup.rs::run` 仍进入 libseat, DRM master, GBM allocator, KMS atomic test/commit、OutputControlServer、完整 `FlutterEventLoopContext`；尚没有真实 host event loop 入口。`new_host_presented` 和 `apply_host_geometry` 是待 host 入口调用的完整 frontend 接口，不是已启动的 session。
- `flutter_runtime.rs::OutputRenderTargetPool` 目前每槽都是 `Dmabuf` + optional transfer/overlay。`flutter_runtime/renderer/handler.rs::FlutterGlHandler::new` 初始化原 Vulkan Stagecraft target 或 EGL import/FBO。下一步必须抽取 **实际 host-backed render target**（例如 Linux surfaceless EGL + owned GLES FBO pool/readback），不能传假 DMA-BUF、假 FBO 或空槽骗过 engine。官方 Linux ARM64 engine 是 GNU libc ABI，仅能在匹配 Linux guest 里使用；NDK/Bionic host 不能 `dlopen` 它。
- `flutter_event_loop.rs` / `output_scheduler.rs` 依赖 KMS page flip/CRTC、fence、buffer retirement、output power。必须实现新的 presenter completion/clock source，把实际 compositor frame ready/host acknowledged/released 映射到既有 frame-demand/buffer broker 状态，并保持 Surface generation+topology epoch 检查。Stage2 的独立 Wayland app host 只能成为该 transport 的一端，不是 Denial 输出本身。
- 继续打通实际 host image sink 与原 Flutter `DENIAL_SHELL_PROFILE=mobile`，然后才在手机上真实验证 compositor PID、socket、窗口/触摸/IME、画面、暂停/恢复、退出清理。任何实际性能与 GPU 支持只能来自真实设备测试。

本阶段没有链接完整 Denial executable，也没有运行、替换或公开发布 Flutter Mobile Shell；它是源码工程预览中的可编译真实迁移步骤。
