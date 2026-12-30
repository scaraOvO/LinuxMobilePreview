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

## 0.2.0-alpha 图形 MVP（主机与交叉构建）

- Wayland 1.23.1、libffi 3.4.8 与上游 xdg-shell / text-input-v3 协议
  成功构建 Android AArch64 PIC 静态库；独立重建官方源码通过。主机实际
  protocol smoke 验证 registry、sync、wl_shm ARGB 公告和 SCM_RIGHTS 传递。
- graphics/server/test-host.sh 使用真正独立 libwayland client/server
  socketpair：普通版和 text-input-v3 版均通过，实际 xdg-shell config/ack、
  SHM FD、32x24 XRGB buffer 与两种像素颜色 mapping、frame/release、
  40x30 输出尺寸、touch 和 pointer fallback、unmap。
- 可选 text-input-v3 的真实协议测试通过：有效 XKB 密封 keymap FD、
  keyboard focus enter/leave、已提交 enable/disable、精确 Unicode 中文
  标点与 emoji commit_string/done、正确 serial、未启用/无焦点拒绝。
  未实现 preedit、delete-surrounding 与物理键盘按键转发。
- vendor/source 的 Android 交叉链接和 NDK 16 KiB 段对齐验证通过；
  Android Surface 真机未验证。SO 无 GPU driver 或 Denial Flutter engine。
- Android 14 真机反馈：0.1.0 首启闪退，0.1.1 已进入真实下载与解包，
  但 Android 硬链接创建失败。0.1.2 改用内容与权限相同的安全复制，
  主机完整官方 tar 已按该模式验证。APK 0.2.0 包含两次修复。
- Stage 2 Release Gradle 构建、同样 5 项 rootfs 单测全部通过；
  6 个 APK arm64-v8a ELF（新增 libddwayland.so）LOAD align = 0x4000，
  实际 JNI text 方法已链接。APK v2/v3 签名与 zipalign 校验通过，签名与
  0.1.x 相同。真实 Android 画面和 Android IME 仍未经验证。

## 0.2.1-alpha：Android 14 实机运行到 useradd

用户反馈 0.1.2 已完成官方 RootFS 解包，真实 Debian useradd 在 PRoot 中执行，
但 shadow 的 /etc/passwd.PID 硬链接/锁文件 stat 失败。这个日志是设备上实际
执行 ARM64 Linux 程序的证据，**尚不代表 apt/Python 或完整终端通过**。
0.2.1 先以私有目录内的原子 guest passwd/group/shadow/gshadow 更新初始化
默认 user，不调用 useradd/usermod 的硬链接锁。只操作 guest、拒绝 symlink
和 UID/GID 冲突；使用上游 proot-distro 的 -L，link2symlink 按默认路径策略。
3 项账户测试 + 原 5 项 RootFS 测试通过，真实官方 RootFS 包含账户初始化测试。
0.2.1 Release 构建、同证书 APK 签名及 16KB zipalign 验证通过。

## 0.3.0-dev1：阶段 3 源码工程预览及 APT 修正

- Android 14 真机报告 APT 已获取 InRelease/读取包列表，但 HTTP trixie-updates
  和 trixie-security 元数据过期。真实 Debian 程序已运行。
- 云端于 2026-12-30 22:12 UTC 直接读取官方 HTTPS InRelease，updates/security
  发布日期为当天；Valid-Until 分别为 2027-01-06 20:32:51/22:03:16 UTC。
  不能把用户端旧缓存当作官方源长期过期。Dev1 仅修改原官方 URI 为 HTTPS，
  以 Android 系统 CA 建立初始信任、刷新旧签名索引、备用官方镜像，并保留
  签名、TLS、日期和有效期验证。未在 Android 真机验证修复。
- 新增 3 项 APT 源安全策略测试，共 11 项 rootfs/账户/APT 主机单测通过；
  源切换保留 Signed-By、不覆盖未知源、不关闭 Valid-Until。
- 真实上游 Denial patch 0001 对精确 upstream HEAD 通过严格 apply-check；
  Rust 1.98.0 的 4 项实际平台策略测试、4 项真实 host_output 测试通过。两补丁顺序 apply-check 通过，两次完整上游
  cargo check --locked --features flutter --bin deniald 通过（含 tests 类型检查）。
  GNU/Linux 原生 dev 依赖是实际 Debian 包，未捏造设备/驱动。
- 官方 ARM64 engine/deniald/AOT 发布签名与包 SHA256 通过，但 engine 内
  ICU 数据 manifest/hash 不一致，严格核验不自动激活；另从官方签名同版本 x64 包找到了 byte-exact 的架构无关 ICU 数据，候选独立副本的静态校验通过。Rust 1.98.0/NDK arm64
  独立 native cdylib 工具链 link 与 16KB ELF 检查通过，不是 Denial 本身。
- 当前 APK 仍是真实 Linux/Wayland MVP；Denial 的 HostPresented 构造器
  尚未接入完整 output/event loop/render/Flutter Shell，不是阶段 3 完成。

## 0.3.0-dev2 工程预览

- 真实 upstream patch 0003：host-owned GLES FBO storage 与实际 Flutter
  completed RGBA readback；完整 deniald/tests 类型检查通过。真实 Mesa EGL
  1.5 llvmpipe (LLVM 19.1.7) 分配 FBO、绘制并读取精确 2x2 RGBA，正向行
  转换测试 PASS。软件渲染实测不是硬件加速。
- patch 0004：实际 Denial HostPresenter 与真实 Wayland guest sink 分离
  拓扑 epoch、帧 serial、buffer retirement；完整 locked Cargo check
  flutter,host-presented + tests PASS (2m25s)。未实际启动 Denial。
- 真正 Linux guest Wayland sink 与 Rust FFI wrapper 主机协议测试通过，
  实际 RGBA 转换、xdg configure/ack、frame/release、resize、
  stale epoch 拒绝。GNU ARM64 sink 和 Rust 客户端原生交叉编译，64KiB
  ELF 对齐，glibc ABI。客户端作为开发自检资产而非 Android JNI 库。
- APK Dev2 Release 构建、11 项 RootFS/账户/APT 测试、签名与 zipalign
  通过。设备可在「Wayland 图形测试」中选择无需 APT 的 Stage3 原生 Rust
  呈现自检。自检的实际色块是 Wayland 客户端测试数据，不是 Denial 桌面。
- 当前 Denial HostPresented startup/event-loop、输入桥完整连接及官方 Flutter
  Shell 仍未在 Android 运行，阶段 3 尚未完成。
