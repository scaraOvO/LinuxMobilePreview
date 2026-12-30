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
