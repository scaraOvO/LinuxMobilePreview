# 构建与运行

## Gradle / Android Studio

- JDK 17 或 21；Gradle wrapper 8.10.2；AGP 8.7.3；Kotlin 2.0.21。
- Android SDK platform 35、build-tools 35.0.0、NDK r28c (28.2.13676358)；
  ABI arm64-v8a。SDK/NDK 不随本仓库分发。
- 用 Android Studio 打开根目录，配置 SDK/NDK，或写本机 local.properties
  （不要提交），然后：

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

debug APK 位置 `app/build/outputs/apk/debug/app-debug.apk`。使用自己的
签名私钥为正式分发版本签名；不得公开私钥。Alpha 版本是测试包。

PRoot 原生组件在 `app/src/main/jniLibs/arm64-v8a`，来源/补丁与 SHA256
在 `runtime/source`。Linux x86_64 主机重建：

```sh
./runtime/source/build-runtime.sh /path/to/android-ndk-r28c app/src/main/jniLibs/arm64-v8a
```

libtalloc 对应上游源码和 Termux 包构建 recipe 随附，详见 runtime/source/README.md。
Android Studio 构建 JNI PTY 时使用实际 NDK r28c，APK 中只会打包 ARM64。

## 下载及验证 Debian RootFS

```sh
./scripts/fetch-rootfs.sh /path/to/debian13-arm64.tar.gz
DENIALDROID_TEST_ROOTFS=/path/to/debian13-arm64.tar.gz ./gradlew :app:testDebugUnitTest
```

固定 SHA-256：`9ecb652be573c707bd41b8b97f2597c2edd52a5ca421b966f5c8fc8a118ba6ed`。
该文件为 Debian 官方镜像工件，APK 下载/导入时验证，不会捆绑庞大 rootfs。
主机测试可真实提取官方 tar，验证 ARM64 ELF 与 Debian 版本。

## 真机验收（尚未执行）

1. Android 12+ ARM64 设备正常安装 APK；如系统拒绝，不强行绕过安装安全策略。
2. 自动下载/首次 SHA 验证、解压、APT 安装；若网络失败可以导入同一 rootfs。
3. 点击「实际运行自检」，确认 uname、dpkg architecture、apt、bash、
   python3、id user、zsh 的实际输出及 exit 0。
4. 在用户终端运行 `id`、`touch ~/test`，关闭再打开验证文件保留；
   管理员终端执行 `apt-get update`、实际安装小包，确认退出码。
5. 旋转屏幕、触摸软键盘、中文输入、物理键盘、Ctrl-C、停止与重新打开。
6. 在 4KB 与 16KB page size 的设备分别测试 PRoot loader 和所有 Android
   原生库，记录崩溃或 ptrace denied。真机结果不能从主机 ELF 对齐推断。

发布前主机验证详见 Prerelease 说明及 TEST-RESULTS.md。

## 阶段 2 图形原生组件

从官方归档重建 libwayland/libffi，再编译 Android JNI：

    ./graphics/vendor/source/build-wayland.sh /path/to/android-ndk-r28c /tmp/denial-wayland-build
    cp -R /tmp/denial-wayland-build/android-arm64/. graphics/vendor/android-arm64/
    cp /tmp/denial-wayland-build/protocols/* graphics/vendor/protocols/
    ./graphics/build-android.sh /path/to/android-ndk-r28c
    WAYLAND_PREFIX=/tmp/denial-wayland-build/host/prefix ./graphics/server/test-host.sh

详见 graphics/vendor/source/README.md 的实际参数和 host prefix。
在 Linux host 上运行 graphics/server/test-host.sh，真实 libwayland 协议
客户端发送 SHM fd 与像素，并验证 xdg-shell、frame callback、touch/pointer。
设备上再验证 Surface。不要将 host 输出解释为 Android 真机结果。

## 阶段 3 工程源码

见 denial-port/README.md、denial-port/BUILD-RESULTS.md 及
denial-port/toolchain/README.md。使用精确上游 commit、真实 Cargo.lock、
Rust 1.98.0、真实 native development libraries。已验证整 bin deniald
Cargo check，尚未链接和运行 Android/Flutter。阶段 3 源文件不是 APK 的
图形引擎，也不假称完成第三阶段。


### 后续触控/scene 源码检查点的 guest 资产重建

此源码检查点中 APK 版本号和已编译资产仍为 Dev3。要构建包含新功能的
预览，先 checkout 精确 Denial upstream commit 66938f648fd7c24134a5d5785a2374ff64d99d9f，
依次应用 `denial-port/0001` 到 `0007`（使用 verify-series.sh 校验）。
准备真实 Debian 13 ARM64 GNU GCC 14 sysroot、依赖库及静态 Wayland/libffi
ARM64 prefix，Rust 1.98 aarch64-unknown-linux-gnu target，然后：

1. `CC=<GNU cross compiler> WAYLAND_PREFIX=<ARM64 static prefix> denial-port/presentation/build-gnu-sink.sh`
   重建 ARM64 guest presentation .so。
2. 按 `denial-port/build-host-session.sh` 的 SYSROOT / PRESENT_LIB_DIR /
   CC_ARM64 / AR_ARM64 / TARGET 参数，交叉编译实际 patched upstream deniald。
3. `STRIP_ARM64=<cross strip> denial-port/prepare-preview-asset.sh <new deniald ELF>`。
   脚本核验 ARM64 GNU ELF 对齐、真实依赖、以及 binary/library 均支持新 touch ABI；
   若仍混用了 Dev3 旧的预编译资产则拒绝。
4. 正常 Android Studio Gradle 构建并签名。同 applicationId 的覆盖安装必须
   使用原签名或合法签名沿袭链，否则请使用独立预览包并保留原安装数据。
   不应为了更新直接卸载已有 Debian 环境。

此检查点尚未构建包含触控/scene 新源码的 APK；先验证真实首帧与新输入链路，
勿将主机协议/编译测试宣称为 Android 真机通过。

### Dev4 修复
应用 0001–0008 后重建。构建前 `:app:verifyPreviewPins` 自动比较 APK 安装脚本与正式 release lock，并验证所有三个包的哈希长度。独立宿主测试：
```sh
python3 denial-port/toolchain/test-install-pins.py
python3 denial-port/toolchain/test-host-clock.py /path/to/patched/Denial
```
新预览包采用独立 applicationId `org.linuxmobile.preview`，旧 Dev3 不需要也不应卸载。

#### Dev4 紧急包（保留 Dev3 宿主代码）
若 Gradle 下载受阻，可用固定 SHA-256 的 Dev3 APK、已重建的 GNU 原生资产、AAPT2 重新编译真实资源及 manifest：
```sh
scripts/build-dev4-hotfix.sh DenialDroid-0.3.0-dev3-arm64.apk /path/to/sdk dev4-hotfix-unsigned.apk
# 使用自己的独立预览签名密钥，通过 apksigner sign 签名。
```
本紧急包保留 Dev3 的原始 classes.dex 与全部 Android JNI，资源 ID 完全一致，
只更新真正 GNU deniald、presentation 库与安装脚本，并用新 package ID 并行安装。
Dev3 Kotlin 内仍显示旧预览文字且限时 30 秒；不是完整 Gradle 重编译。

完整 Dev4 Android 工程的 minSdk 明确设为 31（Android 12），与原本的运行时检查和用户需求一致；无需忽略 NewApi Lint。紧急包为了保持既有 DEX 与 manifest 的兼容约束仍使用旧 API 24 安装声明（实际运行仍仅 Android 12+）。

Dev5 完整工程在原有 8 个补丁上追加 0009-host-authorized-output-clock.patch，实际使 host timer 使用上游输出 broker 的授权与渲染事务。完整 Gradle assembleRelease/testReleaseUnitTest/lintRelease 已通过。用同一预览签名签名后可直接覆盖 Dev4 Hotfix。

### Dev6 真机首帧与交互预览
当前构建使用 0001–0011；Dev5 真机已有官方 Shell 首帧，Dev6 修复 Y 行序、Android 时区、独立日志和无固定运行时限。测试方向的真实上游核心测试 `denial-port/test-host-output.sh`、实际 GLES `denial-port/probe-host-gles.sh`、时限函数 `denial-port/toolchain/test-host-lifetime.py` 通过；实际 Android 客户端交互仍待真机验证。

Dev7 新增 0012-host-app-launch-and-texture-updates.patch；Dev6 方向和手势真机反馈正常，窄控制中心发生重叠。Android 选择逻辑 DPI（Auto 480dp / Native / Compact 520dp）在正式输出创建前生效。同签名覆盖安装；安装 Settings/Kitty 为明确的单独控制菜单动作，原始 Settings 工件来自已签名上游包（验证 SHA-256），不覆盖不同的已有文件。

### Dev8
运行 `./graphics/build-android.sh /path/to/android-ndk-r28c` 重建链接 Android NDK EGL/GLES2 的宿主库，随后正常 Gradle 构建；guest deniald 和官方 AOT 资产保持 Dev7 的真实匹配版本。可在桌面 Linux 运行 `EGL_PLATFORM=surfaceless LIBGL_ALWAYS_SOFTWARE=1 python3 app/src/main/assets/guest-gpu-probe.py` 验证软件渲染器确实被拒绝（返回码 1），并在实际 Android Debian 上通过图形控制选择 Zink 实验模式。此测试不是硬件成功证据。

Dev8 的完整 Android Gradle 工程仍是首选。云端构建缓存重置时，可以用 `scripts/build-direct-dev8.sh SDK NDK JARS OUTPUT.apk` 从完整当前 Java/Kotlin、真实 Android 资源、原生 C 代码重新编译，生成对齐后未签名 APK（不复用旧 DEX）。JARS 目录包含固定版本的 Kotlin compiler embeddable/stdlib/script-runtime/daemon embeddable 2.0.21、reflect 1.6.10、Trove4j 1.0.20200330、kotlinx-coroutines-core-jvm 1.6.4、JetBrains annotations 13.0、AndroidX annotation-jvm 1.9.0、Commons Compress 1.27.1 / IO 2.16.1 / Codec 1.17.1 / Lang3 3.16.0、JUnit 4.13.2 和 Hamcrest Core 1.3，均来自 Google Maven 或 Maven Central。构建运行 13 项 JVM 单元测试并验证实际原生 ARM64 ELF 与 release pins。用原测试签名升级已有 Dev7；密钥不在源码内。

### Dev9
Mesa KGSL 单独按 `scripts/build-mesa-kgsl.sh` 构建，依赖见 `docs/GPU-PORT.md` 和 `docs/mesa-arm64-cross.example.ini`。使用官方 Mesa 26.1.0 归档和 GNU ARM64 sysroot，不得误用 NDK Bionic 产物。运行 `scripts/package-mesa-kgsl.sh` 创建带实际 SHA256 的 APK assets。再应用完整 Denial patch series、更新交叉编译 guest ELF 及其哈希，并使用正常 Gradle 或 `scripts/build-direct-dev9.sh` 从完整源文件构建，签名前通过 13 项 JVM 测试。
