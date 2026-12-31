# 第三方版权与许可证

本项目代码 GPL-3.0-only。各独立组件保留上游版权/许可，不重新授权。
LinuxMobilePreview 是非官方项目，不声称与上游官方有关联。

- Termux App e61a5bec9cb0a4b69476c35d08381a3ab94c6c4d：
  GPLv3，terminal-emulator/terminal-view 含 Jack Palevich Terminal Emulator
  for Android 的 Apache 2.0 代码（源文件保留版权、上游 LICENSE.md 说明）。
  本项目仅更改模块 Gradle 和 TerminalView 的 final 修饰以处理启动错误，
  使用原有 PTY 渲染器。原模块源码随仓库。详见 third_party/TERMUX-LICENSE.md。
- PRoot：GPLv2 或更新，源包、补丁、许可证、可重建脚本位于 runtime/source。
- libandroid-shmem：BSD-3-Clause，源包和补丁位于 runtime/source。
- libtalloc 2.6.0：LGPLv3 或更新；原始 Termux DEB、源码包、构建 recipe 和
  ELF SONAME/RUNPATH 适配脚本位于 runtime/source。
- Zimfw v1.21.1：MIT；固定版本脚本、许可证随附。
- Apache Commons Compress、Apache Commons IO、Codec：Apache 2.0。
  Kotlin stdlib、AndroidX annotations：Apache 2.0；JUnit：EPL 1.0（仅测试）。
  Gradle/AGP 仅构建，Android SDK/NDK 不分发。
- Debian 13：许多独立自由软件包；应用下载官方镜像而非重新发布其内容。
  Debian 已安装包的版权信息位于 guest 的 /usr/share/doc/*/copyright；
  官方来源镜像工件 URL 与 hash 在 ARCHITECTURE.md / RootfsManager.kt。
- Denial、iDroid、Termux:X11、PRoot Distro、Mesa 目前为架构研究依据，
  未包含其未经许可的实现/品牌资产，也未将 Flutter 或 Mesa 预构建产物打包。

### 阶段 2
- Wayland 1.23.1、wayland-protocols 1.40（MIT/Expat），libffi 3.4.8（MIT）：
  官方原始源码归档、SHA256、许可证与生成协议位于 graphics/vendor/source
  及 graphics/vendor/protocols。静态链接的原生库可独立重建。
- weston-simple-shm、wayland-utils 由用户在 Debian 内经 apt 安装，
  不随 APK 重新分发。名称与真实程序一致，不模拟客户端截图。

- XKB 键盘映射来自自由的 xkeyboard-config 及 libxkbcommon 派生规则；
  生成器、许可与实际 keymap 位于 graphics/server，详见 KEYMAP-LICENSE.txt。

### 阶段 3 开发预览

- Denial upstream commit 66938f648fd7c24134a5d5785a2374ff64d99d9f，
  原 GPL-3.0-or-later；denial-port/0001 的真正上游源码补丁保留该许可。
- 官方 Denial ARM64 包及 Flutter fork/Skia/depot_tools 的固定版本核验信息
  位于 denial-port/toolchain；APK/仓库不重新分发官方 engine 和 Dart AOT。
  官方发行签名已验证，但 ARM64 ICU 清单不一致，严格工具拒绝原组合自动激活。另已验证官方签名同版本 x64 包中严格匹配的架构无关 ICU 数据，可显式生成独立候选副本。不重新分发官方包或 ICU 数据。

- 上游 Denial GPL-3.0-or-later 对应源码：固定 revision
  https://github.com/denialwm/denial/tree/66938f648fd7c24134a5d5785a2374ff64d99d9f ，
  以及本仓库依次应用的 denial-port/0001–0007 补丁、上游锁定 Cargo.lock、
  build-host-session.sh 与 presentation 构建脚本。随可执行文件提供对应源码和构建说明。
- Denial™ and the Denial logo are trademarks of Doctor Logix. 上游商标政策原文见
  third_party/licenses/DENIAL-TRADEMARKS.md；本非官方项目使用独立名称 LinuxMobilePreview，不把 Denial 标志作为项目自身品牌。官方 AOT 包仍按上游许可、
  由用户下载安装，不把 Denial 标志作为 Android 宿主自己的标志或宣传官方背书。

## Mesa 26.1.0 Turnip / Zink (Dev9)
Upstream unmodified source: https://archive.mesa3d.org/mesa-26.1.0.tar.xz
SHA256 from official release notes:
`a5095e6dc2986c78f0cef4c5555dc803e93b6bfe5670e991f9e8bd49395bae19`.
Core Mesa is MIT; individual components have their own licenses. All upstream license texts and license document are preserved under `third_party/mesa-26.1.0`. Runtime bundle contains corresponding license files. The upstream release archive plus our cross-compile recipe reproduces this independently compiled ARM64 GNU/Linux driver, no Android vendor binary or proprietary firmware is redistributed.
