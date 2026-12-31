# 用户 / 管理员独立终端

`TerminalActivity.intent(context, rootMode)` 打开独立终端页面。普通用户使用来宾 UID/GID 1000；管理员使用来宾虚拟 UID/GID 0。PRoot 的 root 仅用于 Debian 用户空间兼容性，不是 Android root，也不是额外安全边界。

- 两个模式分别拥有自己的 `TerminalSession`、启动 generation、终止状态及退出诊断，均经过原有 LinuxRuntime PRoot 参数和原生 PTY JNI。
- 返回、Android 前后台切换和界面重新创建仅解挂当前 TerminalView；不结束正在运行的 PTY，也不调用桌面的取消逻辑。进程仍存活时重新打开相同模式会连接原有 PTY，保留工作目录、shell 变量及滚动记录。
- 显式「停止」针对当前模式真实的正 PID；绝不向 PID 0（进程组）或负 PID 发送信号。PRoot 使用 `--kill-on-exit` 管理该会话的子进程。
- 普通用户会话和管理员会话共享同一 Debian 根文件系统与文件交换目录；它们不是彼此隔离的虚拟机。切换页面时不会复制来宾数据。
- 仅准备现有根文件系统和所需用户账户，不会重新安装桌面、替换图形资源或取消图形运行时。终端未绑定活动桌面的 Wayland socket；从 terminal 启动图形应用不属于本版功能。
- 保留会话仅保证在 Android 应用主进程存活期间。系统强制终止应用或回收后台进程时，不能保证终端或桌面继续存在。终端退出后，页面提供最后最多 100,000 字符的内存滚动记录与退出码，允许重新启动新 shell。

## 验收

主机单元测试 `TerminalLaunchGateTest` 验证两个模式的异步准备 generation 相互独立，重新启动拒绝旧回调，以及正 PID 信号边界。Android 真机验收需要：

1. 启动桌面并打开图形应用，记录其内容。
2. 打开用户终端，运行 `id -u; echo $$; cd /tmp; export CHECK_TERMINAL=alive`，预期 UID 1000。
3. 返回桌面，确认图形应用仍然运行。进入管理员终端运行 `id -u; echo $$`，预期来宾 UID 0。
4. 返回、重新进入用户终端，运行 `echo "$CHECK_TERMINAL"; pwd; echo $$`，应保留变量、目录和同一 shell PID。
5. 停止管理员终端，应看到其退出码，用户终端 PID 和桌面内容保持不变。终止用户终端，再确认桌面仍然运行。
6. 验证屏幕旋转、IME 打开/关闭、快速取消准备/再次启动、普通用户和管理员的独立输出。

主机策略测试或 APK 编译成功不等价于以上 Android 真机验收完成。
