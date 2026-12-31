# 开发路线图

各阶段计划公开 prerelease，附校验和、源码与实测级别；独立项目名称/上游商标政策仍待处理。

| 阶段 | 目标 | 验收与现状 |
| --- | --- | --- |
| 0 | 可行性与源码研究 | 已完成参考源码和文档审阅，固定版本，ARCHITECTURE.md 与 DENIAL-PORT.md。 |
| 1 | Debian Linux MVP | ARM64 PRoot、真 PTY、固定官方 Debian 根文件系统，Android 14 用户实际执行 Linux 并初始化独立环境。完整 APT/工具链实测仍逐项完善。 |
| 2 | 图形 MVP | 真 Wayland server/ANativeWindow SHM；Android 14 用户实际看到 ARM64 Rust 测试色块和帧回调。真实多点触控协议主机测试通过；GTK/IME/旋转待验。 |
| 3 | 真 Denial Mobile | **Dev5 Android 14 真实官方 Flutter Shell 32 帧有图像，里程碑已达。** Dev6 修正上下镜像、持续会话和独立日志；Shell 手势、实际应用启动、Kitty、Settings、窗口路由及旋转尚待验证与完善。 |
| 4 | GPU 与性能 | EGL/Vulkan、Turnip/Zink/vendor GPU 与真实渲染器/回退测量。尚未实现硬件加速。 |
| 5 | 深度 Android 集成 | 双向剪贴板、音频、SAF、通知、电池亮度、系统原生应用、外屏/默认桌面、多窗口、环境备份。尚未完成。 |

## 当前下一步

1. 确认 Dev6 正常方向、正确时间、可连续运行及实际触控。
2. 按需开放真实 Shell 应用启动请求、guest Wayland frame tick 与窗口纹理更新；验证 Kitty 和 Settings。
3. 建立触摸到真正 Linux 窗口、中文输入法及旋转/生命周期。
4. 再探索真实 GPU 加速；基础 SHM 软件渲染保留为回退。

## 性能目标（尚未实测）
空闲 RAM <1GB、热启动 <5s、60 FPS 是优化目标。最终需真实设备的 PSS/RSS、帧时间、温度、功耗和渲染器报告。

### GPU 提前测试（Dev8）
- [x] Android GLES2 真实 Wayland SHM 纹理呈现、CPU fallback。
- [x] 来宾实际 EGL 像素回读与 Zink 自动探测，软件拒绝/回退。
- [ ] Adreno 650 真机确认 GLES renderer 及来宾 KGSL 状态。
- [ ] 自建 ARM64 glibc Turnip/KGSL + Zink ICD、真实 Linux 应用渲染验证。
- [ ] 外部应用触控路由、Kitty 修复、降低 SHM 拷贝开销。

### Dev9
- [x] 真机证实 Dev8 宿主 Adreno 650 实际呈现；不等同 Linux GPU。
- [x] 独立真实 ARM64 GNU Mesa 26.1.0 KGSL Turnip/Zink 构建方案及来宾启动路径。
- [x] 原生 Wayland 客户端输入路由与真实 compositor GL_RENDERER 日志。
- [ ] 真机验证来宾 GPU、Settings 实际触控、Kitty 启动、D-Bus。
- [ ] 后续减少 SHM 拷贝与 Android 原生服务集成。

- Dev15：保留默认混合渲染；最后一次 GPU EGL 窗口试验改为真实纹理读回 SHM，硬件色块测试失败自动回退。
- 阶段 5 首项：SAF 文件导入 / 导出及 Debian 共享路径；其余优先剪贴板、中文 IME、音频，然后 Android 状态和启动器。
