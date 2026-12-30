# 主机测试记录：0.1.0-alpha（2026-12-31）

本地 Linux x86_64 构建；未连接 Android 真机。

## 已验证

- 官方 Debian 13.8 ARM64 (trixie slim) 镜像层：30,284,291 字节，SHA-256
  9ecb652be573c707bd41b8b97f2597c2edd52a5ca421b966f5c8fc8a118ba6ed。
  审核实际 tar：3269 条记录，100,980,530 字节逻辑文件内容，无重复、特殊设备条目。
- RootfsArchiveTest：5 个测试、0 失败、0 跳过。实际使用 Kotlin 解包器
  解压固定官方 RootFS；验证 Debian 13 版本、bin symlink、bash/apt/uname/dpkg
  均为可执行的 ELF64 AArch64；另外验证安全路径、symlink 不逃逸、
  hardlink 与正常解包。
- 上游 Termux terminal-emulator 主机回归：18 suites、147 个测试、
  0 失败、0 跳过。实际终端渲染/转义序列逻辑，不含物理 Android PTY。
- 内置本地运行库：外部 loader、libproot、libtalloc、
  libandroid-shmem 的独立 NDK 重建及 SHA-256 一致验证通过。
- Android 原生 PTY：Termux 原实现与 app Kotlin 代码成功编译；
  APK 中 arm64-v8a 的 libproot、loader、talloc、android-shmem、
  libtermux 5 个 ELF 全部为 AArch64，LOAD 段 align = 0x4000。
- Gradle :app:assembleRelease、:app:testDebugUnitTest、
  :terminal-emulator:testDebugUnitTest 全部成功（只显式豁免 sideload-only
  旧 targetSdk 的 Play Store lint，其他 release lint 检查保留）。
- APK manifest: org.denialdroid.app、versionName 0.1.0-alpha、targetSdk 28、
  minSdk 24（运行时仅允许 Android 12+），extractNativeLibs=true。
  权限仅 INTERNET、ACCESS_NETWORK_STATE。
- Alpha 签名 APK 使用 RSA 3072 位自签名，APK v2/v3 签名验证通过；
  16 KB zipalign 校验通过。签名私钥不在 Git 仓库。

## 已实现但未经真机验证

自动下载、SAF 导入、RootFS 解包、PRoot session、APT/Zsh/Python/Git/SSH/Zim、
PTY/键盘/停止/自检和错误提示。主机测试核验的是实现与编译，并非手机端成功运行。
Android device/ADB 未连接/沙箱禁止本地 ADB server 监听。没有实机输出的 uname、
APT 安装、Python、Zsh 或启动时间，不能宣称在 Android 实际运行。

## 尚未实现

Denial Mobile、真实 Wayland server、Android Surface/GPU 后端、
XWayland、音频、Android 深度集成、性能优化与指标。

## 0.1.1 启动修复

用户在 Android 14 真机反馈 0.1.0 在下载界面之前立即闪退。源码定位到
TerminalView.setTypeface 在 mRenderer 未初始化时访问 mTextSize，而原
Activity 先调用 setTypeface 后调用 setTextSize，必然存在 NPE。
0.1.1 调换顺序，并加入启动异常日志显示。通过全量 Release 构建、
5 项 RootFS 测试、相同签名证书与 zipalign 检查。修复后的真机启动
是否成功，仍待用户反馈。

## 0.1.2 Android 14 RootFS 解包修复

用户确认 0.1.1 已越过启动闪退并进入实际 RootFS 下载/解包，但 Android
创建 usr/bin/perl5.40.1 -> usr/bin/perl 硬链接失败。0.1.2 在 Android
始终将归档硬链接复制为相同内容和权限的独立普通文件，不触发 link(2)。
持久化文件系统仍用 PRoot link2symlink 兼容 apt 需要的来宾硬链接。
主机以 copyHardlinks=true 解包完整官方 tar，并断言两个 perl 文件可执行、
内容相同且 inode 独立；5 项测试及 Release 编译通过。待真机继续验证。
