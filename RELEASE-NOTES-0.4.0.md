# LinuxMobilePreview 0.4.0

Android 12+ ARM64，无 Root 的 Debian/真实 Denial Mobile 非官方移植。

- 一键安装：官方校验的 Debian RootFS、基础工具、官方 desktop shell 与 Settings/Kitty，完成直接进入。现有环境检查复用，失败保留环境。
- 修复 Denial 自带键盘：恢复官方键盘队列消费和真实 Wayland seat 路由；取消 Android 桌面键盘入口，避免输入法重启。
- 修复 Settings 修改时报 “Denial does not answer”：接入真实上游私有控制 socket 和设置 revision 文档的读取、应用、订阅与壁纸状态。原生 Android 硬件控制仍有限制，不伪造成功。
- 停止功能改为本会话停止标记、真实 guest runner 和限时进程清理，不影响其他环境。
- Material 3 风格浅色宿主管理界面，设置精简，用户终端深色实际 ANSI 配色。
- 默认沉浸式全屏，保留上下安全边框选项和三档真实渲染分辨率。
- 保留已验证的 GPU 到 SHM 窗口路径和兼容回退。

APK 包名及签名不变；Beta1 或 Dev4+ 可以覆盖安装保留 Debian。
主机测试与实际 ARM64 交叉编译不等于手机验证：自带键盘、停止、首次安装与性能仍需真机回归。
