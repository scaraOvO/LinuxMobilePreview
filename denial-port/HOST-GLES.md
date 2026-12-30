# 阶段 3C：真正 Denial 的 host-owned GLES FBO 与 RGBA 输出接口

补丁 `0003-host-owned-gles-rgba-readback.patch` 顺序叠加在 0001/0002 后。源基线仍然是上游 `66938f648fd7c24134a5d5785a2374ff64d99d9f`；开发工作区本地冻结提交 `0ca80dd7c4aff435d5cd9b3a89b1a905cfef6e56`，不上传上游或将其他设备数据混入。此阶段不修改 Android 安装包，也**没有推出已运行的 Denial Mobile Shell**。

## 真正的数据路径（已写入源码，非 UI 模拟）

```
HostOutput (实际 topology / generation)
  → FlutterPresentationTargets::for_host
  → OutputRenderStorage::HostOwnedGles (没有假 DMA-BUF)
  → FlutterGlHandler::new
  → GLES texture + RGBA8 + depth/stencil FBO (完整性校验)
  → 真正 Flutter embedder present_view / present
  → glReadPixels 完成真实 FBO 读取，翻转至 top-left RGBA8
  → ReadyOutputFrame.host_rgba (CPU-owned array + surface generation + topology epoch)
  → [下一阶段 owner event loop 调用 dwp_submit，按回调处理 frame/release]
```

### 实际上游源码变更

- `compositor/src/bin/deniald/flutter_runtime.rs`：`OutputRenderTargetPool` 的 backing storage 从仅 DMA-BUF 列表改为 `OutputRenderStorage::{NativeDmaBuf,HostOwnedGles}`。原 KMS `ScanoutBuffer` 仍构造真正 `NativeDmaBuf`；没有假 `/dev/dri` 节点、假 FD、假 framebuffer。host descriptor 采用真实 Denial render plan、三个待分配 FBO 槽与非零 Surface generation（资源仍由渲染器实际创建）。
- `flutter_runtime/engine_session.rs`：真实 `PreparedRendererConfiguration` 记录 backing type，native 仍比较原 DMA-BUF、overlay、transfer 身份；host 比较 Surface generation、slot count。同尺寸 Surface 重建使旧 prepared renderer 无法被当作同一 backing。新增完整 crate test（已 type-check，尚未实际运行整个 `deniald` 测试程序）。
- `compositor/kms/src/egl_context.rs::create_host_render_context()`：真正 Smithay `EGLNativeDisplay` 的 surfaceless Mesa 平台、pbuffer-capable config 与 GLES 3.2→3.0 fallback、允许软件 EGL。不会以 `hardware_accelerated=true` 伪造 GPU 能力。原 `create_render_context` KMS 路线不变；共享 context 日志不再声称它必然为硬件加速。独立 probe 使用真实 Mesa EGL context 验证 helper；该新 Smithay factory 本身仍需要随后完整运行测试。
- `renderer/host_gles.rs::create_host_gles_target`：在真实 Flutter raster EGL context 分配 `glGenTextures`/`glTexImage2D(GL_RGBA8)`、`glGenFramebuffers`、color/depth/stencil attachments；要求非零真实 GL IDs、`GL_FRAMEBUFFER_COMPLETE`、无 GL 错误、单采样及有效 stencil。host 不导入 EGLImage，不以零/虚构 FBO 当结果，失败按原 GL cleanup 回收。`handler.rs` 只允许单 SDR host output 与 3–4 槽，限缓存帧分配预算，不混用 native 与 host backing；绕开 DRM-only Vulkan Stagecraft/GBM native-client 合并 probe。原 shell 的 GLES 及真正 SHM 客户纹理 fallback 保留。host 初始不存在真实扫描缓冲，初始化后释放 broker 的 initial scanout reference。
- `renderer/handler/open_gl.rs` 在**真实 Flutter present 回调**里取实际 backing store，host path 不走 KMS native fence；`HostReadbackApi` 在当前 raster context 绑定真实 READ_FRAMEBUFFER，清除 pixel pack buffer，校验/保存/还原 pack state，`glReadPixels` 同步完成后提供独立 CPU 内存。失败不发布伪 frame，并发出 FatalRender；KMS 分支原 fence/transfer 逻辑保持。`HostRgbaFrame::from_gl_rgba` 校验尺寸/长度，原地翻转 OpenGL bottom-start 行，保留 RGBA/alpha、stride 与两个 generation。Debug 只记录元数据和长度，不输出私人像素。
- `ReadyOutputFrame.host_rgba` 是向宿主移交的真实数据（若 native KMS，则为 `None`），在既有 broker 的 `finish_framebuffer` 返回真正 Pending frame 后添加，并保留原 request/slot/feedback。KMS scheduler 显式拒绝 host CPU frame，不能当作 DRM framebuffer 消费。host 模式不启动只懂 DMA-BUF 的 screencopy worker（该服务功能仍未实现）。

## 真正的测试和限制

1. 实际 `denial-core` Rust `1.98.0` 聚焦单元测试 5/5 执行通过：原四项真实 host topology/generation + 新增 RGBA 行翻转、alpha/stride/generation、拒绝错误长度与溢出尺寸测试。
2. 完整真实 `cargo +1.98.0 check --locked --features flutter --bin deniald --tests` 通过（1m19s），原 pinned Smithay/Cargo.lock 与实际宿主 Debian 开发库不变；仅原 `wire/encode.rs` 已有未使用方法 warning。未启动 Flutter engine 或真机 Android。
3. **真实软件 Mesa EGL/GLES probe 实际运行通过**：`probe-host-gles.sh /path/to/three-patches-applied/Denial` 直接编译补丁中的 `renderer/host_gles.rs`、上游 `stagecraft/src/gl_api.rs` 和实际 `denial_core::host_output.rs`，在独立的轻量 test descriptor/cleanup shim 内通过真实系统 `libEGL` 创建 EGL1.5 surfaceless/pbuffer GLES context、加载实际 GL procedures、分配真实 RGBA8 texture+depth/stencil FBO、在真实 FBO 画两行蓝/红像素并 `glReadPixels`。验证精确 2x2 RGBA bytes、top-left row 顺序、stride、generation。实际 renderer 为 **llvmpipe (LLVM 19.1.7, 256 bits)**，是 CPU 软件渲染，不称硬件加速。这一探针测试生产 helper 的真实 GL 操作，但没有链接/运行真实 Flutter engine 或完整 compositor，也不包含新的 Smithay factory 的启动路径。
4. 完整 `deniald` 测试二进制内还包含 `#[ignore] host_gles_actual_fbo_readback`（显式 EGL 环境下运行时用实际 Smithay factory、实际 Denial types/cleanup），尝试完整链接，但在独立 Mesa probe 已通过、需要释放资源给下一阶段时中止编译；**未实际运行该 ignored 测试**。不可将独立探针结果夸大成完整 Denial engine 实测。
5. 0001→0002→0003 补丁在原始干净基线的临时 clone 顺次 `git apply --check` + `git apply` 均通过。冻结补丁哈希见 `BUILD-RESULTS.md`。

```sh
./verify-series.sh /path/to/clean/Denial
# 依次应用 0001、0002、0003 后
./test-host-output.sh /path/to/patched/Denial
# 官方 Rust 1.98.0 + Linux libEGL dev linker，软件 Mesa，不依赖 Flutter engine
./probe-host-gles.sh /path/to/patched/Denial
# 完整真实源码编译检查；环境配置见 BUILD-RESULTS.md
cd /path/to/patched/Denial/compositor
cargo +1.98.0 check --locked --features flutter --bin deniald --tests
# 可选、需要实际 EGL 实现及完整 native Rust test link 的原生测试
LIBGL_ALWAYS_SOFTWARE=1 EGL_PLATFORM=surfaceless \
  cargo +1.98.0 test --locked --features flutter --bin deniald \
  host_gles_actual_fbo_readback -- --ignored --nocapture
```

## 下一步：真实 host Presenter，不伪造完成回调

Host output event loop 按当前真实 geometry 更新上游 `HostOutput` / WaylandFrontend，并通过 `FlutterLauncher::start_with_presentation_targets` 选上述真实 GLES allocation。真实 `FlutterRuntime::take_ready_frame()` 返回 `ReadyOutputFrame` 后，owner thread 验证 `HostOutput.accepts_present(surface_generation, topology_epoch)`；对接 `presentation/denial_present.h` 的 C Wayland client sink（`dwp_submit`）。必须单独维护 sink 的实际 configure epoch ↔ Denial topology epoch 的映射（Surface recreation 或只改密度/clock 时并不保证相等），frame serial 由 host presenter 单调生成。Sink 在提交成功前复制 CPU RGBA bytes；按真实 `wl_surface.frame` 及 `wl_buffer.release` 分别处理 ready/retired，正确 publish/release 既有 broker slot。不得将 frame callback 当作精确物理 scanout 时刻、不得伪造 completion。Surface 销毁/重建时拒绝旧 generation，处理 stale/discard 与 Pending slot 回收。

这个新 renderer storage/readback 是真正 Denial 上游代码，但尚未有外层 HostPresented event loop 把它与实际 Flutter Mobile AOT bundle/Wayland client/client input/output sink 连成可运行 session。即使 patch3 的真实 EGL 单元 probe 通过，也**不等于** Denial Flutter Engine/Bionic/GNU ARM64 guest 或 Android 手机上已经启动。后续还有真实 host event scheduling、input、服务 unavailable、生命周期、设备端日志与独立 Linux app 的真实显示测试。
