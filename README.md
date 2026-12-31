# LinuxMobilePreview

**非官方 Denial Mobile Android 移植。** 无需 Root、刷机、AVF/KVM 或独立 Termux APK，
在普通 Android 应用内原生执行 ARM64 Debian 与真实 Denial compositor、官方 Mobile Flutter AOT Shell。
这里没有仿制 UI。当前为 0.4.1 发行版，仍有应用兼容性和 Android 集成限制。

**真机里程碑：** Android 14 / Snapdragon 870 的 Dev15 真实 Adreno 650 GPU 到 Wayland SHM 两种像素均完整到达（mask=3）。Firefox 内容进程仍存在崩溃；不代表全部应用 GPU 可用。Beta1 优先日常 UI 和性能。

[架构](ARCHITECTURE.md) · [路线图](ROADMAP.md) · [Denial 源码研究](docs/DENIAL-PORT.md) · [构建运行](BUILD.md) · [已知问题](KNOWN-ISSUES.md) · [第三方许可证](THIRD_PARTY.md) · [验证记录](TEST-RESULTS.md)

## 使用

[下载 APK 与完整构建源码包](https://github.com/scaraOvO/LinuxMobilePreview/releases/tag/v0.4.1)。完整 `LinuxMobilePreview-0.4.1-source.zip` 包含用于直接构建的已编译来宾 ELF 与 Mesa 工件；GitHub 自动生成的 Source code 归档不包含这些大文件。

- APK 仅适配 Android 12+ ARM64。正常安装，无需 Root。现有 Linux Mobile Preview（Dev4+）使用相同包 ID 和签名，可直接覆盖、保留新 Debian；旧 DenialDroid 安装是独立应用。
- 首启下载官方固定版本 Debian 13.8 ARM64 根文件系统 30.3 MB，校验 SHA-256，支持导入同一份本地归档。建议准备 1–2 GiB 以上空间。
- 新安装会自动准备已校验 Debian、基础工具、官方 Denial Mobile Shell、Settings 和 Kitty；完成后直接进入桌面。「一键安装并启动」用于重试。已有完整环境直接「启动桌面」，不重新解包或删除 Debian。高级修复和 RootFS 导入位于环境设置；用户/管理员终端为独立工作区。
- 桌面工具栏缩小为 40dp，只保留菜单、停止和日志；默认沉浸式全屏，系统栏临时覆盖，不占第二行显示空间。官方 Denial 自带键盘处理应用输入；不再提供 Android 桌面键盘入口，宿主用户终端仍可正常使用 Android 输入法。
- 均衡模式默认 80% 实际来宾 framebuffer 尺寸，原分辨率和 65% 档位可选；可选上下安全边框。Android 强制系统手势不能完全封锁。
- 独立的 Weston、GTK4、Rust 图形测试入口已从日常 UI 移除，自动 GPU 像素验证和开发测试保留。
- 文件管理器浏览 Debian `/mnt/denialdroid` 共享目录，使用 Android SAF 多文件导入、单个文件导出、新建目录、重命名和确认删除。

## Linux MVP

- Kotlin 管理界面、真实 PTY 与 ANSI 终端；内置 NDK ARM64 PRoot、loader、talloc、共享内存。
- Android 宿主 Linux 内核，ARM64 原生 GNU 用户空间，不是全系统虚拟化或 CPU 模拟。
- 真实用户/管理员 shell；尝试 APT 安装 Zsh/Zim、Python3、Git、SSH。失败显示实际退出码。
  APT 完整修复和全部应用的真机兼容性尚待逐项验证。
- 试验版本采用 targetSdk 28 以兼容可写应用目录执行限制，minSdk 31 以符合 Android 12 需求；仅用于侧载，不适用于 Play Store。PRoot 不是新的安全边界，不应执行不可信程序。

## 实现与验证

- 精确基线 Denial commit `66938f648fd7c24134a5d5785a2374ff64d99d9f`；11 个实际补丁拆分 DRM/seat、实现 HostPresented frontend、真实上游输出计划、host GLES FBO、Flutter Launcher、Wayland sink/SHM、触控队列、scene metadata、输出授权与完成回调。
- 官方发行版 v0.7.14 ARM64 AOT 与 engine 的 GPG 签名、文件哈希验证；官方 ARM64 ICU 数据与上游 manifest 不符，从同版已签名 x64 发行包提取唯一的架构无关 ICU 数据（不执行 x86 程序）。
- 真机已验证 Linux 真实 ARM64 Rust 测试、Wayland 实际共享内存像素和回调，以及 Dev5 官方 Shell 的真实可见画面。Dev3 曾遇下载哈希格式和 timed vsync 崩溃，Dev4 能运行至超时，Dev5 实际首帧成功。
- 真机软件渲染路径；宿主真实 EGL/Mesa llvmpipe 测试已验证精确 RGBA8 FBO 读回。Dev15 真机验证 Adreno 650 真实渲染器和 GPU 到 Wayland SHM 色块；具体应用、性能和 Vulkan 路径仍须区别验证。
- 多点触控协议、Flutter 输入队列和初始窗口场景已开发/主机测试；实际 Shell 手势、窗口交互、Kitty、Settings、持续运行体验、旋转与中文输入法仍待验证/开发。
- 空闲内存、启动速度、60FPS 等为优化目标，不是测量结果。

源码采用 GPL-3.0-only；各第三方组件保留适用许可证。
本项目与 Denial、Termux、Debian 或其团队不存在官方隶属关系。
Denial™ 和 Denial 标志是 Doctor Logix 的商标。本项目使用独立名称 LinuxMobilePreview，仅准确描述兼容与上游软件，非官方、无隶属或赞助关系。遵循 [上游商标政策](third_party/licenses/DENIAL-TRADEMARKS.md)。历史技术标识保留用于数据和接口兼容。

### Dev7 窄屏适配与窗口启动预览
Dev6 真机方向、时间和基本手势已经确认。控制中心在较窄逻辑宽度时发生重叠，Dev7 默认自动适配 480dp，
也可在「控制」选择原手机 DPI 或 520dp 更紧凑模式（重启客户端生效）。
「安装窗口测试应用（Settings / Kitty）」可安装真实 Settings 原版 ARM64 可执行文件与 Debian Kitty，
之后从官方 Shell 的应用抽屉启动；Dev7 接入上游真实应用启动请求、窗口纹理更新和 Wayland frame callback。
实际窗口渲染、应用内触摸/输入及 Settings 后端控制尚需要真机验证/移植，不宣称完成完整桌面。

## Dev8：GPU 实验（Android 12+ ARM64）

- Android 宿主提供自动 EGL/GLES 呈现和原有 CPU SHM 呈现两种模式。自动模式将真实 Wayland SHM 帧上传纹理，使用真实 GLES shader 缩放和绘制；仅成功 swap 后记录实际 GL_RENDERER。软件 EGL 或初始化、绘制失败自动改用 CPU SHM，不伪造 Denial 界面。
- Debian 仍是原生 ARM64 PRoot。默认软件渲染；实验 Zink 模式先在来宾中执行真实 EGL pbuffer 渲染和像素回读，核对实际渲染器。未检测到硬件驱动、像素错误或客户端异常退出即改回软件。此版本没有内置专门编译的 Turnip/KGSL ICD，也不保证 Debian 的默认 Mesa 支持手机的 KGSL。宿主 EGL/GLES 成功不等于 Debian GPU 加速。
- 统一安装、APT 和运行日志至「日志」面板；控制按钮不再接收日志。
- Dev7 真机反馈：官方 Settings 能显示但触摸只到 Shell，Kitty 启动后退出。客户窗口触控路由与 Kitty 问题仍待解决；不宣称 GPU 已修复。

## Dev9：Adreno 来宾 GPU 与原生窗口触控

- 在 Dev8 已获真机验证的 Android Adreno 650 GLES 呈现基础上，Dev9 增加真正交叉编译的 GNU/Linux ARM64 Mesa 26.1.0，KGSL Turnip Vulkan + Zink GLES/EGL；独立安装到 `/opt/denialdroid/mesa-kgsl-26.1.0`，不替换系统 Mesa。默认尝试 GPU，只有真实像素回读通过才给实际 Denial 启用，失败保留原软件路径。
- Denial 真实 raster context 记录 GL_VENDOR / GL_RENDERER / GL_VERSION。宿主 GLES、来宾 probe 和真实 compositor 三份证据分开，UI 不将宿主 GPU 当作来宾 GPU。
- 将真实宿主触摸接入 Denial 原生 Wayland 客户端路由，保留 Flutter Shell 手势和鉴权边界；Settings/Kitty 客户端需 Android 真机确认。
- 根据 Dev8 真机日志修正 Kitty 缺失的 `libwayland-cursor0` 等依赖，真实 guest session/system D-Bus daemon 私有启动，并验证实际 ListNames 回复。缺失 NetworkManager、logind、BlueZ 等真实服务，不伪造 Android 控制功能。
- 诊断日志保留启动 GPU、D-Bus 和实际渲染器关键信息，即使后续日志刷屏也能复制。主动停止不再显示空错误。

## Dev10：真机 GPU 确证后的窗口兼容模式

- 2026-12-31 骁龙 870 / Adreno 650 真机：Dev9 确认 KGSL open、Turnip Zink GLES 像素回读 `[255,64,0,255]`、实际 Denial Flutter raster renderer `zink Vulkan 1.3(Turnip Adreno (TM) 650 (MESA_TURNIP))`，且真实 Flutter 输出完成；真实 system/session D-Bus 均收到 ListNames 回复。
- Dev9 的 Settings/Kitty 出现只有透明背景的真机问题。现有嵌套 Wayland 前端仅支持 SHM、不提供 Linux DMA-BUF；GPU 环境继承可能使客户端使用不适配这一显示路径的 EGL/Vulkan 驱动。
- Dev10 默认使用混合模式：保留经真机验证的 GPU 合成器，为子应用采用 Debian 软件 EGL/GLES 及 Lavapipe Vulkan。使用真实 Denial 的 applicationEnvironment 配置，按会话写入独立系统默认值目录，不修改用户配置、应用二进制或系统 Mesa。纯软件和 GPU 全部继承的对照模式仍可选。
- 这属于针对已确认架构风险的兼容性修复，Settings/Kitty 窗口及触控仍需 Dev10 真机确认。并非宣称子应用已实现硬件加速或任意 Android 系统服务已移植。缺少 Denial 控制 socket、logind 等服务仍是已知限制。

## Dev11：沉浸式宿主、日志文件与控制面板

- 图形 Activity 默认使用 Android 12+ 官方沉浸式 WindowInsetsController API 隐藏状态栏、导航栏，系统栏通过系统手势临时覆盖显示，不反复抢夺系统控制权。屏幕刘海/挖孔的安全区域通过稳定 insets 保留。
- 仅实际来宾运行、Activity 位于前台且没有输入法遮挡时，申请真实 Surface 左右边缘手势优先权；不排除 mandatorySystemGestures。系统仍可唤出系统栏和退出，厂商系统策略可能限制边缘排除。正常 APK 无 Root 不承诺彻底禁用 Android Home/通知面板。
- 切换全屏只在客户端停止时可用；系统栏和输入法采用覆盖布局，避免临时显示导致运行中的来宾画布尺寸变更。Android Back 在有活动工作时打开宿主控制面板；提供明确的停止并返回管理界面按钮。旋转时完整动态 guest resize 仍待实现。
- 图形测试控制面板按客户端、显示/GPU、Android 手势、诊断、安装运行分类。保留 Dev10 的三种 GPU 模式和独立日志对话框。
- 日志窗口提供复制最近诊断，以及通过系统文件选择器导出 UTF-8 TXT。导出包含诊断摘要和最多约 200 万 UTF-16 字符的有界会话记录；有历史截断时明确标记。无存储权限、无自动上传；文件选择器所选位置由用户决定。写入在后台线程执行。
- 新增 5 个边缘几何测试和 3 个日志测试。开发设备未连接 Android 真机；系统栏、手势、输入法覆盖和 SAF 导出仍需端到端真机确认。
- 官方约束：[手势导航](https://developer.android.com/develop/ui/views/touch-and-input/gestures/gesturenav)、[沉浸模式](https://developer.android.com/develop/ui/views/layout/immersive)。

## Dev12：恢复安全启动路径和崩溃诊断

- 真机反馈 Dev11 点击 Wayland 直接退出。Dev12 回退到 Dev10 的普通窗口布局与正常 Activity 启动顺序，取消启动时强制 edge-to-edge、切口模式与早期 WindowInsetsController 调用。启动失败显示可复制异常，避免无法排查。
- 沉浸全屏仍可在图形控制面板停止客户端后手动开启，仅本次会话生效。使用 target 28 兼容的 Android immersive-sticky flags，保留系统紧急退出手势；可失败回退。启动时不会自动启用旧设置。
- 主界面「关于 / 日志 → 崩溃诊断」读取 Android 自身保留的进程退出原因，及本版本捕获的 Java 异常（仅应用私有目录）。Java 与 native 退出区分；native tombstone 不冒充已捕获堆栈。不收集、不上传日志。
- 保留 Dev11 TXT 导出与分类控制面板。没有连接 Android 真机，因此启动修复须重新验证；Dev11 闪退未获具体异常堆栈，不宣称已确认唯一根因。

### Dev12：来宾窗口纹理修正

- GPU/软件后端都走真正的 Wayland SHM 外部纹理路径。发现此前 SHM 上传假定共享 Flutter/Impeller GLES 上下文保持默认像素解包状态；PBO、行长度、skip、对齐均可能使读取错误。补丁 0015 对实际 host SHM 上传验证精确尺寸，暂时复位解包状态和 PBO，使用 RGBA8 上传，再恢复原有绑定及状态；GL 错误不会冒充上传成功。
- 带有非默认解包状态及已绑定 PBO 的真实 Mesa GLES3 回读测试验证像素精确匹配和 GL 状态恢复。不是骁龙真机或完整 Denial UI 测试。
- 新增有界窗口诊断（源 staged、SHM 上传、实际交给 Flutter、不可用纹理/上传拒绝），包括透明度稀疏采样范围，不记录应用像素。宿主在日志摘要中保留这些真实事件。
- Dev12 的真机目标是修复 Settings/Kitty 透明窗口；尚未确认这个具体缺陷就是用户手机唯一根因。GPU 状态仍依据此前 Dev9 真机日志，不以环境变量宣称成功。

## Dev13：应用 GPU 的 Wayland SHM 真实预检与回退

- Dev12 真机确认普通布局可开启；Linux Mesa 软件模式及 Shell GPU + 应用软件兼容模式能显示真正 Settings/Kitty 窗口。全 Turnip 模式仍透明；日志显示首次纹理已 SHM 上传并交给 Flutter，但稀疏 alpha 采样全为零（首次帧可能是隐藏/初始化内容，不能断言所有后续帧透明）。
- 研究 Mesa 26.2.6 的 non-DMABUF kopper 修复后发现它针对 XCB pixmap 路径，不能当作当前纯 Wayland 问题的修复。Mesa 26.1.0 已有 Wayland CPU-present buffer blit + memcpy 到 wl_shm 的 WSI 支持：MESA_VK_WSI_DEBUG=sw,noshm,buffer 选择实际 GPU 渲染后拷贝输出，而不是强制软件光栅化。没有换驱动版本或宣称系统默认 Mesa 已通过。
- 第三个渲染选项变为「Shell + 应用 GPU / SHM 回读（先自动验证）」。先运行实际 ARM64 GNU EGL Wayland 窗口程序，要求真实 Turnip/Adreno renderer、两个真实 GPU clear 像素回读和 Wayland frame callback；Android Wayland 服务同时从接收的实际 SHM 帧核对两种颜色及顺序，mask=3 才启用该 GPU WSI 路径。试验失败自动使用 Dev12 已经真机可用的 Shell GPU + 应用软件模式，不再直接开启已知透明的旧模式。
- 这仅验证独立 EGL/Zink GPU 窗口呈现链路；Settings（Vulkan）、Kitty（OpenGL）本身仍需真机验证。不改变默认兼容模式，不重置 Debian，不以环境变量冒充硬件成功。
- x86_64 宿主实际 Mesa llvmpipe EGL/Wayland 协议集成测试用单独软件允许版本：两次真实窗口呈现，Android 宿主同源 Wayland server 实际读到两种颜色，mask=3；这不是 Adreno 硬件验证。ARM64 正式探针要求 Turnip/Adreno，无法播放伪造结果。
- 参考 Mesa 26.1.0 官方源归档的 src/vulkan/wsi/wsi_common.c 和 wsi_common_wayland.c；源归档 SHA256 a5095e6dc2986c78f0cef4c5555dc803e93b6bfe5670e991f9e8bd49395bae19。26.2.6 官方发布说明 https://docs.mesa3d.org/relnotes/26.2.6.html。

## Dev14：独立 KGSL Vulkan ICD 缓存一致性修复

- Dev13 真机实际 Adreno 650 的 Zink EGL 窗口、GL 像素回读与两次 Wayland frame callback 已通过，但 Android 收到的两色 SHM 序列为 mask=0。兼容模式自动回退成功，并出现实际非零 Alpha 的 Settings 窗口。
- 上游 Mesa 26.2 的 KGSL 内存类型检测修复（Valentine Burley）指出一些内核接受分配却清除不支持的 IOCOHERENT 等标志。Mesa 26.1.0 检测没有检查实际回显 flags。Dev14 依据官方源归档回移该小修复，同时为真实 GPU 强制 CPU-present 的 WSI 路径优先选择可见、coherent、非 cached 的合法内存类型，避免错误使用 CPU 缓存；检查 VkWaitForFences 返回值。
- 保留已验证的 Mesa 26.1.0 Zink/EGL/Vulkan 原始驱动供默认兼容模式和实际 Denial 合成器使用。只编译新的 GNU/Linux ARM64 Turnip Vulkan ICD，安装到隔离的 /opt/denialdroid/mesa-turnip-wsi1，不覆盖原驱动。
- 第三项仍需实际两色 WSI 预检通过才启用应用 GPU；使用已存在的 Denial applicationEnvironment 机制将新 ICD 与 WSI 选项仅提供给来宾子应用，Shell 继续使用已验证原驱动。若预检失败，退回兼容模式。测试窗口独立启用有界/专用内存类型及映射像素诊断，不记录普通真实应用像素。
- 修复来源：Mesa 26.2.0 官方更新日志 https://docs.mesa3d.org/relnotes/26.2.0.html；Mesa 26.1.0 / 26.2.6 官方归档都已核对 SHA256。补丁和许可证在 third_party/mesa-26.1.0/patches，构建脚本 scripts/build-turnip-wsi.sh。
- 仍无 Snapdragon 真机可由构建环境直接检验；预检和真实应用 GPU 是否正常均需用户手机验证。

### Dev15：GPU 窗口最后一次实验 / Android 文件交换

默认仍是已经真机验证能显示应用窗口的 **Shell GPU + 应用软件**。
第三种来宾渲染模式尝试独立 Mesa 26.1.0 Zink/Turnip 的普通 GPU 渲染目标，
经 Gallium 同步纹理映射送入已有 Wayland SHM loader，不依赖 DMA-BUF 或 Vulkan WSI swapchain。
真实硬件 GL_RENDERER、GPU 像素回读和宿主收到两种实际颜色必须全部通过，
否则自动使用兼容模式。此路径保留 CPU 读回与拷贝，不是零拷贝，不能据此宣称所有 Vulkan 应用可加速。
Dev14 的设备日志证实原 KGSL 补丁进入驱动但未收到宿主色块；不再围绕缓存反复试错。

阶段 5 初步实现 Android SAF 文件交换：管理页或图形控制中的“文件交换”打开系统文件选择器。
导入的文件出现在 Debian `/mnt/denialdroid`，在该目录放普通文件后可回到宿主管理界面导出。
只导入/导出显式选中的普通文件；同名自动编号，不遍历符号链接，不要求全部文件访问权限。
此版尚需真机验证 SAF 与 PRoot 绑定；双向 Wayland 剪贴板、完整中文输入法、音频及 Android 服务桥接仍未完成。

### 0.4.0-beta1
- 浅色宿主管理界面，首次安装保留、桌面自动启动，测试入口精简。
- 设置中可选上下 20dp 安全边框。
- 默认均衡分辨率 80%；实际像素数约为原来 64%，逻辑 DPI 同步，触摸按实际呈现尺寸映射。
- ARM64 SHM 像素转换采用 NEON；整屏匹配走快速路径；稳定尺寸复用像素和 mailbox 缓冲区；无变化提交仍回复 Wayland callback，但跳过重绘。批处理日志，减少主线程唤醒。
- 尚无 Beta1 真机帧率或能耗测量。保留软件兼容模式，首次启动自动验证 GPU。

### 0.4.0
- 宿主采用原生 Android Material 3 风格色彩、圆角和交互状态，简化设置；用户终端使用深色实际 ANSI 配色。
- 默认沉浸式全屏在 Surface 准备后设置，等稳定尺寸启动；桌面 Activity 不再创建 Android InputConnection，不弹宿主键盘。已运行桌面在临时系统栏/Surface 尺寸变化时保留真实 guest 分辨率，避免不必要的重新配置。
- 修复 Denial 自带键盘队列：上游 0016 补丁在 host-presented 真实事件循环恢复官方 synchronize_shell_keyboard，处理真实 focused seat 的 text 与 key 事件，保留鉴权约束。实际 ARM64 GNU 二进制已重编译；真机输入仍待确认。
- 停止按钮向本会话私有运行目录写停止标记，实际 guest runner 处理 TERM/KILL，停止后返回管理页；进程等待和日志读线程分离，防止 stdout 持有导致 UI 无法停止。主机实际进程停止测试通过。
- 一键安装自动依次准备 Debian、基础工具、官方桌面、Settings 与 Kitty。已有包与环境检查复用，只启动不重装；同一次安装复用新鲜 APT 索引。失败保留数据并允许重试。完整首次安装须真机验证，下载大小依赖官方包。
- 恢复官方 Denial 私有 Settings 控制 socket，复用真实设置文档 get/apply/subscribe、wallpaper.status 和只读宿主输出状态。锁屏拒绝设置写入；不存在的 DRM/KMS 显示、系统权限控制返回 unavailable，不伪造成功。

### 0.4.1 日常工作区
- 新的浅色工作台：独立卡片、宽松间距、主操作分层；40dp 桌面工具栏与沉浸式稳定系统栏布局。Android 强制手势仍可用。
- 用户和管理员终端各有独立真实 PTY，会话返回后保留在应用进程中，重新打开接回；停止只针对所选终端。桌面菜单可进入终端、文件管理器或返回工作台而不主动结束桌面。Surface 暂时分离时保留 compositor 和最后实际来宾帧，重新附着后重新呈现。
- 0018 为 HostPresented 的 Denial 官方移动端窗口避让默认开启；实际 `KeyboardCommand::PanelMotion` 驱动窗口 work-area、XDG configure，键盘收起恢复高度。保留已有显式关闭选择和普通 Linux DRM 默认设置。
- Android 文件管理器使用真实 SAF，支持嵌套共享目录、文件类型和大小、批量导入、新建文件夹、重命名和确认删除。仅限共享目录，拒绝路径穿越及符号链接；不递归删除目录。
- ARM64 GNU 真实 deniald 重新编译，Android 源码与本机测试；真机上的 Kitty/foot 键盘避让、终端返回、文件选择器和性能仍需验证。
