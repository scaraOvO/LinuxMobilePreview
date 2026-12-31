# LinuxMobilePreview 0.4.0-beta1

非官方 Android 12+ ARM64 移植，运行 Debian ARM64 与真实 Denial Mobile。
包 ID、签名保持不变，现有 Linux Mobile Preview 可覆盖安装。

- 浅色宿主管理界面，精简测试入口；安装过 Shell 后自动启动桌面。
- 可选上下安全边框，缓解系统手势误触，保留 Android 强制手势。
- 清晰 100%、均衡 80%（默认）、省电 65% 实际来宾渲染分辨率。
- 优化 SHM 像素转换、缓冲复用与主线程日志批处理。
- 保留 Dev15 GPU → Wayland 两种真实色块真机验证路径及软件回退。
- 25 项 JVM 测试与真实 Wayland 协议测试通过；Beta1 真机性能和部分应用兼容性仍待验证。

上游项目与本移植无官方隶属或认可关系。Denial 是上游软件名称，不是本项目的品牌。
