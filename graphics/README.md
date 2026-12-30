# 阶段 2：真实 Wayland 与 Android Surface

这是一套真正的最小 Wayland server（仍**不等于 Denial Mobile**）。它用于先验证
Android 无 Root 场景下真实 Linux 客户端的 socket/SCM_RIGHTS、wl_shm、xdg-shell、
输出和触摸闭环。CPU 渲染为测量基线，不声称 GPU 加速。详细编译、测试和
已知限制依赖 graphics/server 与 graphics/vendor/source 的实际实现。

## 架构

- Debian ARM64 PRoot 客户端连接应用 UID 私有 runtime dir 的 Wayland socket，
  该目录以 bind 映射到 Debian /run/user/1000。
- 官方 libwayland + libffi：NDK arm64 Android 26+ 静态库；不引入 Termux:X11、
  VNC、XWayland、WebView 或模拟器。
- dd_wayland C server 实现 minimal xdg-shell、wl_compositor/wl_surface、
  wl_shm 与输出/seat。真实客户端提交共享内存 fd 后转成 RGBA。
- JNI 接收实际 compositor 帧，将最新一帧送到独立工作线程，经
  ANativeWindow_lock / unlockAndPost 呈现真实像素。动态 Surface 尺寸传给
  server；触摸坐标转成 guest 输出并通过标准 Wayland seat 分发。
- Android 输入法需要客户端支持 text-input-v3 并在焦点下启用该协议；
  没有客户端主动支持时不伪造文本输入。输入法预编辑、光标周围文本和删除操作
  不属于 MVP 完整实现。
- server 只接受自己 UID 的 0700 socket 目录，不覆盖已存在 socket 路径。
  这仍是共享 Android app UID，不是独立可信隔离。

## 在应用中实验

1. 先在 Linux MVP 内完成 Debian 安装并退出终端。
2. 打开 Wayland 图形测试；如果未安装 weston，点击「安装真实客户端」，
   由 Debian apt 安装官方 weston 与 wayland-utils。
3. 点击「运行 simple-shm」，调用 Debian 自带 weston-simple-shm 程序。
   画面及帧数必须来自真实 compositor client commit，空白时检查日志。
4. 旋转屏幕、点击触摸、观察连接/退出。该示例只画自己的真实测试图案，
   并不是移动桌面或图形应用商店；不要把颜色块称为 Denial。另可运行真实 weston-eventdemo 输入测试及实验性 GTK4-demo（不保证兼容）。
5. 具有 text-input-v3 支持的其他 Linux 应用才可接收 Android IME 的提交文本。

## 构建

官方依赖源包、生成协议、构建脚本、许可证见 vendor/source。先执行
vendor/source/build-wayland.sh（指定 NDK r28c 与新的构建目录），复制生成的库/协议文件，再执行 graphics/build-android.sh。完整命令见根目录 BUILD.md。
已生成的 ABI 库保存在 app/src/main/jniLibs/arm64-v8a 目录。

主机测试通过真实 libwayland client/server，而非静态截图。设备层须单独实测
Android Surface、触摸和输入法，Host PASS 不代表设备支持。
