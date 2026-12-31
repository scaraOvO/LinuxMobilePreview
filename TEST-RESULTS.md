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

### Dev2 Android 14 真机回报

- 真机运行了 APK 自带的真实 AArch64 GNU/Linux Rust 客户端：收到 Wayland
  1080×1466 configure、连续两次实际 frame-ready 和 buffer-release。
- 测试者确认 Android Surface 上能实际看到客户端提交的颜色块；因此原生
  GNU 来宾 → Wayland → Android Surface 的像素呈现链路在这台设备已验证。
- 这是测试客户端而非官方 Denial Mobile Shell，尚不证明完整桌面、GPU 硬件
  加速、输入、APT 安装修复或其他设备的兼容性。

## 阶段 3D：原版 Shell 首帧实验

- host-presented patch 0005 完整 `cargo check --locked --features flutter,host-presented --bin deniald --tests` 通过，原生 x86_64 GNU/Linux `deniald` 成功链接（不是模拟或官方未修改 binary）。
- 官方 x86_64 Denial 0.7.14 Shell 包 SHA256 与固定签名指纹核验通过。实际宿主捕获测试尝试创建私有 Wayland socket，当前云端运行环境返回 EPERM；未获得官方 Shell 首帧。真实 Android 设备需验证。
- 设备候选安装脚本在 Debian 内使用 APT 官方 HTTPS 源，按已认证的固定包哈希获取官方 ARM64 AOT+engine；从同版本签名 amd64 包验证并仅提取匹配 manifest 的架构无关 ICU 数据，不运行 amd64 程序、不修改原始 ARM64 bundle。脚本语法及实际 donor 数据提取/hash 检查通过；Android 下载与 APT、Flutter 启动尚未验证。
- Kotlin Release 编译及全部既有 Android unit tests 通过。真实 Shell 预览只在用户选择安装并运行时启动，最长 30 秒；没有交互、GPU 加速、动态重配置、应用窗口管理功能承诺。

- GNU ARM64 完整 deniald 交叉构建首次缺真实 Debian 动态链接库；补齐并
  核验所有提取库的 NEEDED 传递闭包后重新链接成功。strip 后约 50 MiB，
  ELF interpreter /lib/ld-linux-aarch64.so.1、GLIBC 最大 2.39、
  PT_LOAD 64 KiB 对齐。源码含真实 DRM/KMS 分支，HostPresented 入口不调用
  它们；不能把链接 libgbm/libseat/libudev 称为已经使用真实 GPU 或 seat。
- Dev3 Release APK 0.3.0-dev3（versionCode 8）assembleRelease、Kotlin/
  既有 unit tests、lintVital、签名与 zipalign -P16 全部通过。核验 APK
  内真实 ARM64 deniald asset SHA256 与交叉构建结果一致。与 Dev2 同签名，
  保留已有 Debian 数据的覆盖安装设计；不能宣称手机已成功启动 Shell。

## 阶段 3E：真实 Wayland 多点触控桥（源码实验）

- 实际 C nested Wayland sink 可选绑定真实 wl_seat / wl_touch；保持 Dev3
  output-only FFI ABI（额外 opt-in 入口），32 个有界接触槽，真实坐标、
  down/move/up/cancel、geometry epoch 及 seat/capability 生命周期。
- C 主机端通过真实 Wayland Unix socketpair server 测试：双指、精确小数坐标、
  抬起、取消、resize 时 cancel 旧接触、过时代际不会继续发送，原帧/release
  测试均 PASS。
- Rust 1.98 原生 FFI 冒烟真实调用同一 C server/sink，验证两指事件、u32
  Wayland 时间回绕、触点槽、坐标与取消，PASS。
- patch 0006 将真实触点送入 Denial 的既有 Flutter InputQueue；没有伪造
  libinput 事件、没有模拟合成器时钟。Wayland 时间基准未规定，暂使用
  Flutter 实际引擎时钟，未声称低延迟实测。
- 精确上游 66938f64 的六个 patch 全部 apply/check；完整 locked Rust
  deniald flutter,host-presented + tests 编译检查 PASS（2m23s）。
- **源代码开发检查点**：仓库内旧 prebuilt 仍为 Dev3（不含新增触控）。
  需重新构建 ARM64 GNU sink、deniald-preview 及 Android APK 才能在
  手机上测试。官方 Shell 首帧、实际交互和 Linux App 路由未验证。
- 真实上游 deniald 原生测试可执行文件成功链接（3m23s）。执行
  `genuine_host_touch_lifecycles_do_not_invent_sample_time_or_spurious_contact`
  PASS；同模块 3 项输入测试（含既有 stylus）以及 HostPresenter 代际校验
  1 项均实际 PASS，共 4 项；不是 Android 设备测试。
- patch 0007 进一步接上真正的初始 scene/window metadata、window commands
  与 input layout 同步，KMS 默认路径继续传真实 output-control publisher，
  hosted preview 不伪造物理状态。七个补丁严格 apply-check 通过。
- 既有 scene revision 增量同步单测 2/2 实际执行通过（patch 0006 原生
  测试可执行文件）；这验证原版 revision/metadata 逻辑，不证明新 host
  scene 路径已经真实运行。
- patch 0007 完整 `cargo check --offline --locked --features flutter,host-presented --bin deniald --tests`
  PASS（2m41s），只有既有 dead-code warning。源码完整；尚未实际运行
  官方 Shell 或重新生成 ARM64/Android 触控预览 APK。

## 2026-12-31 Dev4：真机反馈与 timed-vsync 修复

- 用户 Android 14 安装官方 Shell 时，ARM64 Flutter engine 包下载成功，SHA-256 检查因内置字符串少 5 字符失败。修正为 release-lock.json 中完整 64 字符值；重新下载真实 ARM64 包并验证固定上游 GPG 主密钥签名。ARM64 AOT 包和 amd64 ICU-only donor 也重新验证签名。
- 在隔离临时目录运行修正安装脚本：使用真实已签名包字节完成三包 SHA-256、dpkg-deb 解包、ICU 数据复制、bundle 内容校验、再次 --verify 与重复安装。宿主测试只代替了架构判定、APT 和网络传输；未声称执行 ARM 客户端。
- 用户执行 Dev3 热修复后，真机日志来自真实 Flutter Dart VM：`Flutter requested a timed vsync while its producer was busy`，退出码 1。暂未证实官方 Shell 首帧。
- 新增上游补丁 0008：仅 HostPresented 使用定时调度；忙碌时保留已注册的、限量的 AwaitVSync baton，真实 producer 完成后再尝试；仅 CAS 退役未消费的 Requested 状态，不抢占 Rasterizing/Preparing，也不伪造 KMS pageflip。第一轮定时帧要求不得短于实际 nominal interval。原 KMS 路径不变。
- test-host-clock.py 对上游实际 clock、producer 和 pending queue 实现进行了 2 个独立 Rust 可执行测试，均通过；覆盖忙碌保留 baton、顺序、一次答复、队列容量、超时不抢占正在 raster/present。未模拟 Flutter 即声称真机渲染。
- 完整 ARM64 GNU deniald 已使用 Rust 1.98.0、原始 Cargo.lock、真实 Debian ARM64 库交叉编译通过。新 presentation 库静态链接真实 Wayland 1.23.1 与 Debian libffi PIC；ELF 64KiB LOAD 对齐，最大 GLIBC_2.39（deniald）、GLIBC_2.38（present），预编译资产包含触控 ABI。真实原生 C/Wayland C 测试三组（共享内存、帧与释放、多点触控、resize stale epoch）通过。
- APK 的应用 ID 将独立于 Dev3 为 `org.linuxmobile.preview`（Linux Mobile Preview），避免卸载旧环境。完整预览仍限制 60 秒；官方 Shell 的首帧、触控、应用窗口及 GPU 性能待真机。

- **Dev4 热修复 APK 已构建并签名。** 由于 Java 不能直接连接当前环境 Maven 代理，完整 Gradle 构建仍在准备依赖。先使用已验证的 Dev3 宿主 classes.dex 和 JNI（逐字节相同），以 Android 官方 AAPT2 重新编译真实资源和 manifest（所有资源 ID 相同），替换新编译的 ARM64 GNU deniald/presentation 和安装脚本。独立包名 `org.linuxmobile.preview`，版本 `0.3.0-dev4-hotfix`，versionCode 9。zipalign -P16、apksigner v2/v3 验证通过，APK SHA-256 `313945a5326a9ea748814e4158f2ca98b2c1da494ecd1b76c1b0a2ad19afbd99`。保留 Dev3 Kotlin 的 30 秒限制与旧 UI 文本；尚未真机验证。
- 后续补跑真实上游 ARM64 `cargo check --locked --offline --features flutter,host-presented --bin deniald --tests --target aarch64-unknown-linux-gnu` 完成（1m43s）；此项仅验证完整测试目标编译，不声称 ARM64 单测实际执行。紧急 APK 再由交付的脚本重建，未签名、已对齐 APK SHA-256 与初次构建逐字节一致：`7a0df947166ea445fdeb4100c90ce52ff11902f46910e4d5e22470bea3a44e36`。
- Android 14 用户反馈 Dev4 Hotfix 已进入新应用独立 Debian 下载流程，明确接受重新下载，不需要旧数据迁移。此反馈确认并行 APK 能启动至下载流程；实际 Debian 初始化及官方 Shell 首帧仍未确认。

## 2026-12-31 Dev5：真实输出授权
- Dev4 Hotfix 在用户 Android 14 真机成功进入新 Debian 环境，官方 Flutter shell 启动后持续运行至原定 30 秒，未重复之前的 producer busy 错误。屏幕仍黑，退出日志为 `no genuine Flutter output was acknowledged before timeout`（退出码1）。缺少 systemd-logind 的周期性警告是 PRoot 环境限制，不能由此推断黑屏原因。
- 阅读真实上游 OutputBufferBroker::acquire 发现明确缺失的授权合同：无 authorized_request 会拒绝 backing store。旧 HostPresented 只调用 timed `OnVsync`，未通过真实 `render_authorized_outputs` 提交授权。Dev5 0009 补丁为真实宿主 Surface 的单输出提供 nominal FrameTick、非零 dirty_serial，等待真实待处理 baton 和空闲 target，复用上游的 `render_outputs_with_completion` / `OnVsync` 以及实际完成回调，保持 KMS 路径不变。没有伪造物理 vblank/pageflip。新增前几个授权的实际日志，清理 no-op render 元数据、flush 真实 Wayland 客户端。
- 实际生产时钟、待处理 baton 队列与 producer CAS 的 3 项独立执行测试通过。完整 0001–0009 补丁序列严格应用通过；真实 ARM64 GNU deniald 交叉编译通过（1m56s），ELF 64KiB LOAD、GLIBC_2.39、实际 touch ABI，与新库匹配。未宣称官方 UI 已有首帧。
- Android 工程重新完整编译，11 项主机单测及 Lint 无错误；保留 23 项特定警告（无应用图标、UI 国际化、native assets 性质等）。minSdk 31 与 Android 12+ 需求一致；targetSdk 28 是显式 sideload MVP 兼容性选项，不是现代商店发布版本。Dev4 完整版也在此轮真实 Gradle assemble/test/lint 通过，未另行要求用户安装。
- Dev5（versionCode 10）继续使用相同预览 package ID 和签名，可覆盖 Dev4 Hotfix、保留新下载的 Debian 数据。预览 60 秒，提供复制完整日志。首帧及触控真实 UI 仍待真机验证。
- Dev5 最终签名 APK Android Studio/Gradle 8.10.2、AGP 8.7.3、完整 JDK21/NDK r28c 构建成功（43s 增量），11 项 JVM 单测无失败，Lint 0 错误/23 警告。实际 APK 校验：`org.linuxmobile.preview`、versionCode 10、Android 12/API31+、ARM64 only；SHA-256 `5b76fc7947a33ce99a1380c8911043cb2ed95c97fef6d12d145885d6a27a0005`，APK Signature v3 验证通过，签名证书 SHA-256 与 Dev4 Hotfix 完全相同；zipalign -P16 检查通过；所有真实 GNU 资产逐字节验证，确认包含新输出授权诊断；无物理真机绘制结果声明。

## 2026-12-31 Dev6：官方 Shell 真机首帧成功
- **Dev5 官方 Denial Mobile Shell 真机画面已由用户照片确认**：Android 顶栏显示 11:40，预览宿主计数已提交帧 32，实际显示官方蓝色壁纸、时钟、日期、状态栏、手势区。不是此前的测试色块，且没有伪造 UI。方向为上下镜像；用户请求扩大实际预览区、实时日志独立显示、移除会话时限。
- 0010 修复：上游 Denial per-output GLES FBO 本身应用 Y inversion，用于物理 scanout。旧 HostRgbaFrame 又做通用 GL 行逆序，导致画面二次翻转。真实 Denial 输出改为校验后原样保留扫描行；通用 GL 转换保留独立接口。实际 Mesa EGL 1.5 / llvmpipe 2x2 FBO 像素测试通过，真实 Denial core 的 6 项 host_output 单测全部执行通过。实际纠正方向待用户再测。
- Guest 使用 Android IANA timezone（若 Debian 有 zoneinfo），否则 POSIX 当前 offset；单测覆盖 +08:00、负偏移、+05:45 与 UTC。
- Android 预览只保留固定 44dp 工具栏，客户端操作和实时日志使用独立对话框，不再挤占 Surface；独立复制日志与手动停止。真实 Surface 动态 resize 尚未接入，会话运行中避免改变几何尺寸。
- 0011 明确交互 opt-in 取消固定运行时限，只有首次出帧 60 秒 watchdog；原有帧数/限时诊断仍保持。宿主生命周期实际函数独立测试通过（已出帧可持续 24h 的时间条件，不是实际 24h 运行测试）。停止按钮/宿主关闭终止进程。
- Dev6 最终完整 Gradle build 59 秒成功，12 项 JVM 单测无错误，Lint 0 错误/24 警告。真实 Denial core 6 项单测、EGL 实际像素、独立 host lifetime 测试均通过。最终 11 补丁严格 apply 验证、实际 ARM64 GNU 交叉链接完成；APK versionCode 11、minSdk31、targetSdk28、arm64-v8a，仅实际新原生资产，签名 v3 与 Dev4/5 相同，16KiB APK 对齐校验，APK 包含明确 interactive flag（Dex 与 deniald 分别检查）。SHA-256 `ba09932e9189547ac88d7f13e33e941aa5bfff4aa66877b1b6ea3d8486651d2f`。用户实际 Dev5 运行已确认，Dev6 方向、扩大显示区和无固定时限的真机结果尚待验证。

## 2026-12-31 Dev7：窄屏适配与实际应用启动预览
- Dev6 Android 真机照片显示官方控制中心方向正确、时区 11:52 与 Android 一致、状态栏计数 57 帧。用户确认点击/滑动应正常，持续运行仍在测试；照片同时说明大时钟与设置按钮重叠、窄卡片文字截断。
- 通过源码确认官方 shade 以 406.67dp 参考短边布局，文本和图标保持原始逻辑尺寸。Dev7 默认根据实际 Surface 物理短边把逻辑短边保证在 480dp（正常手机分辨率条件下，且不放大到高于原系统 DPI）；控制菜单可选择原 DPI 或 520dp 更紧凑。实际 Denial output scale 和输入坐标同步协商，不做 Android Bitmap 缩放回避。13 项 Android JVM 单测通过（含比例、横竖面和原 DPI override）。
- 0012 真实上游 shell application dispatcher、window commands、Settings 文档交互接入 host interactive 模式，禁用自动 startup-apps；仅响应官方 Shell 发出的实际启动、管理请求，按 upstream session lock 决策。应用子进程去除仅 compositor 需要的 EGL surfaceless 与 host bootstrap env，沿用真正 guest Wayland endpoint，私有运行日志接收真实子进程 stderr/stdout。启动路径及窗口帧未在 Android 上验证。
- 复用真实 output broker/renderer：收集上游 client texture 更新，空闲 target 时提交真实 render request；新提交不会丢失旧纹理更新，只有相应 serial 的完成或 no-op 才清除在飞集合，无完成的工作重试；nominal host FrameTick 供真实 Wayland 客户端回调，不宣称 KMS 页翻转或硬件实际显示时间。4 项生产逻辑独立单测通过（包含 stale ack 与重试队列）。
- 「安装窗口测试应用」按需安装 Debian 官方 kitty、mesa-vulkan-drivers；真实 Settings 二进制、desktop entry 与 icon 来自用户现有已验证、精确锁定的 Denial 0.7.14 ARM64 发布包解压副本。独立宿主目录确实安装/核对原始二进制、桌面项与图标；只模拟不可用的 apt/架构，不执行 ARM64 应用；重复安装通过、冲突文件拒绝覆盖通过。Settings 是实际 GPUI 外部应用，而非 Flutter 仿制页面；实际连接 Denial control socket 与设置功能仍未完成，Linux 窗口内部触控、键盘和 IME 仍待路由。
- Dev7 最终实际 ARM64 GNU 交叉编译成功（1m08s），12 个补丁严格 apply 通过；完整 Android Gradle 构建 37 秒、13 个 JVM 单测全部通过、Lint 0 错误/26 警告。APK versionCode 12，既有预览签名证书相同、APK v3 官方签名验证和 16KiB 对齐检查通过。SHA-256 `b02f08d31094a1826ccffdd713c283f9a6ce7a98ee4254573ca58992072080b4`。APK 内核对真实 GNU 资产、实际 host app launch flag 与两个安装脚本。真机实际 Dev7 尚待验证。

### Dev8
- NDK r28c 交叉编译真实 Android Wayland + EGL/GLES2 JNI 成功，AArch64，LOAD p_align 0x4000；真实链接 libEGL.so / libGLESv2.so。
- 来宾 EGL 真实像素读取主机测试：Mesa llvmpipe，像素 [255,64,0,255]，明确拒绝软件作为硬件（退出码 1）。主机 Zink 缺 Vulkan 兼容设备，未证明硬件。
- 用 JDK21 javac、Kotlin 2.0.21、AAPT2 和 D8 35.0.0、NDK r28c 全量直接构建，不复用旧 DEX；13 项 JVM 测试通过。官方包哈希 pins 检查通过。完整 Gradle 依赖缓存恢复中，本次不声明 Gradle lint 测试通过。
- Dev8 当前没有实机 GPU 测试结果。Android GPU Surface 成功与否、Linux Zink 探测、Denial GPU 渲染均由真机输出确认；未编译/内置专用 KGSL Turnip。

### Dev9
- Mesa 26.1.0 official SHA matched. Signed Debian 13.8 package indexes and dependency hashes verified. Real cross-configuration and **1288/1288 Ninja targets built**, including `tu_knl_kgsl.cc`, Vulkan freedreno/Turnip, Gallium Zink, EGL and GLES2. Actual AArch64 GNU ELF LOAD alignment 16 KiB; Vulkan ICD exports `vk_icdGetInstanceProcAddr`, `vk_icdNegotiateLoaderICDInterfaceVersion` and contains `/dev/kgsl-3d0`. All declared dynamic dependencies resolve within the target sysroot or Mesa's own prefix. No device GPU result inferred.
- Actual compiled private Mesa bundle SHA256: `265a9c9394f15678bfc7fc9e4fa4da17335b5d9d8dd037593e22b8b152b5566c`. Real archive installer fixture checked initial install, existing checked bundle reuse, tampered symlink refusal. No existing guest system libraries overwritten.
- Full 14-patch Denial chain applied strictly and checked. Rust 1.98.0 locked/offline ARM64 GNU cross build succeeded; actual combined `deniald-preview` SHA256 `970929b4a5e0923b32edce98bd34d7d7e1dca1e14ecdb2fe0b3e03a65a3ce066`. Three production host touch geometry tests passed. Details in `denial-port/INPUT-TEST-RESULTS.md`.
- Guest D-Bus wrapper failure-path fixture ran genuine daemon processes; this cloud host disallows Unix socket creation. Both real daemon failures were logged; actual client still ran and retained exit code 17. Android D-Bus connection / service availability requires device confirmation.
- Dev9 Kotlin source and JVM tests: 13 passed in first compile check; final build uses current full source and compiled driver assets. No physical GPU, Settings touch, or Kitty execution claim before device test.
- Final APK full direct AAPT2/Javac/Kotlin/D8/NDK current-source assembly passed all 13 JVM tests and exact APK asset comparison. 16 KiB zipalign and same existing Preview signing certificate verified. VersionCode 14 (0.3.0-dev9), ARM64, SDK31 minimum. APK SHA256 `514d4d00bb3382218b19318d6e37adf9691b9eb916d289f038d1ce14e9794160`. Full Gradle lint not run due fresh cloud toolchain; direct SDK toolchain compile and JVM tests are real.

### Dev15 本机构建验证
- ARM64 GNU Mesa 26.1.0 完整重建：1288 Ninja 目标；真实 EGL/GLES/Zink/Turnip 库。
- 独立 GPU SHM 驱动安装、重复安装校验和被篡改拒绝测试通过；原有兼容 GPU 驱动未覆盖。
- 23 项 Android JVM 测试全部通过（含 SAF 文件普通文件导入/导出、同名保护和符号链接拒绝），5 项应用渲染策略测试通过。
- 没有连接 Android 真机：新的 GPU SHM 窗口路径、SAF provider 和 PRoot 共享目录仍待设备验证。

### 0.4.0-beta1
- Android NDK ARM64 JNI 编译、25 项 JVM 测试通过。
- SHM 快速路径和尾部像素颜色/透明度的本机精确比较通过；真实 Wayland 共享内存及输入回调测试通过。
- Beta1 真实手机 UI、边框手势、性能和 GPU 应用仍待实测；未虚构 FPS、温度或内存结果。

### 0.4.0
- 27 项 JVM 测试全部通过：含真实子进程取消、启动竞争防护，以及此前 RootFS、日志、像素几何、文件交换测试。
- 私有 stop marker 实际启动并终止故意忽略 TERM 的 host guest-runner 子进程；提前停止不启动子进程。
- 真正上游 Denial ARM64 交叉编译、真实 wire keyboard Text/BackSpace/Return/Shift 按下/释放 FIFO 测试通过。设备上的官方键盘、Settings 实际效果、首次一键安装和停止未作真机确认。
- 0017 私有设置控制服务的实际 host integration 结构回归通过；全 17 个补丁 strict apply、最终真实 ARM64 GNU deniald 构建与 stripped ELF 检查通过。最终 deniald SHA256 9e8e40267bda10e07237798e988cdf24206ef2f69e1efdd9fec1fa9db334395a；独立 socket 运行单测仍未计为通过。
- APK 最终真实 ELF 与全部资产逐字节匹配，签名与前版相同，16KiB zipalign 通过。

### 0.4.1
- 33 项 JVM 单测全部通过，包括独立终端会话启动竞争、禁止对未启动 PID 0 发送信号，以及共享目录的多级浏览、导入导出、冲突、Unicode 文件名、符号链接/路径穿越拒绝和失败源清理。
- 主机真实 Wayland server/client 协议测试通过：SHM FD、像素、frame/release、resize、触控与 pointer fallback，实际 UTF-8/emoji text-input-v3 commit/done。这不是 Android 真机键盘避让或 Surface 生命周期测试。
- 18 个真实上游补丁 strict apply 通过，ARM64 GNU Denial 键盘避让实现完整交叉构建通过，新的来宾二进制 SHA256 `7cf8f0839bc11d6787599d70086713154cc4af2faeda1b23523ef9ad18458ae6`；详见 denial-port/INPUT-TEST-RESULTS.md。
- Android 真实 JNI Wayland/GLES 桥重新交叉编译；保留真实最新帧用于 Surface 返回，完整 Android AAPT2/Javac/Kotlin/D8/NDK 打包。尚无可连接的真机，不能宣称实际设备视觉、窗口避让、文件选择器、两种 PTY 与并行桌面已获得物理设备验证。
- 来宾 ARM64 GNU 实际单测 3/3 通过（开发机 test-only QEMU user runner，APK 无模拟器）：真实 SettingsManager 默认迁移/持久化、真实窗口避让几何、Smithay Wayland socketpair 的 XDG configure 序列 480×1000→480×650→480×1000。签名 v3 与前版证书相同，16KiB zipalign 和 APK 内全部资产/本地库逐字节比对通过。APK SHA256 `d5825aa84181ed49bffbb8dd20118f916957b38888c397a231aa40d0039ea6ad`。
