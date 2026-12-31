# Adreno 650 来宾 GPU 方案

设备：用户实测骁龙 870（Adreno 650）。Android NDK EGL/GLES 可作为宿主 Surface 呈现，因此 Dev8 首先把真实 SHM 帧交给 GPU，并显示真实 GL_RENDERER；该阶段仍有来宾 SHM readback / copy。

2026-12-31 上游 Mesa 26.1.0 归档下载并核对官方 SHA256：
`a5095e6dc2986c78f0cef4c5555dc803e93b6bfe5670e991f9e8bd49395bae19`
来源：https://docs.mesa3d.org/relnotes/26.1.0.html （archive.mesa3d.org/mesa-26.1.0.tar.xz）。

源码分析：`meson.options` 的 freedreno-kmds 默认仅 msm，kgsl 是可选值；
`meson.build` 已有 Zink + KGSL 的 DRI 配置，`src/freedreno/vulkan/meson.build` 按该 KMD 选入 `tu_knl_kgsl.cc`。
因此不能假定发行版默认的 freedreno Vulkan ICD 已包含 KGSL。候选构建组合为
`-Dgallium-drivers=zink -Dvulkan-drivers=freedreno -Dfreedreno-kmds=kgsl`，
使用 ARM64 GNU/Linux glibc cross sysroot，运行路径应独立于 Android Bionic 与 Debian 默认 Mesa。
这是源码研究结论，不是完成的 Turnip 构建或真机加速证据。后续必须构建并验证实际 ICD ELF、其依赖版本、可访问的 /dev/kgsl-3d0、真实 Vulkan 队列提交/像素以及真实 guest GLES 输出。失败保持原软件呈现。

## Dev9 编译方案

构建于 Debian 13.8 签名索引（sqv 检查 Debian archive keys，Packages.xz 与每个 .deb 都核对索引 SHA256）。GNU GCC/G++ 14.2、glibc ARM64 2.41 sysroot、Meson 1.7.0、Ninja 1.12.1、Wayland 1.23.1 / protocols 1.44。采用 `-Dplatforms=wayland -Dgallium-drivers=zink -Dvulkan-drivers=freedreno -Dfreedreno-kmds=kgsl -Degl=enabled -Dgbm=disabled -Dglx=disabled -Dllvm=disabled`。KGSL-only 的上游构建明确禁用 GBM（不支持 DRM/KMS），不是模拟 GPU。真正的 GLES EGL surfaceless/Wayland、Vulkan Turnip 和 Gallium Zink 安装于 `/opt/denialdroid/mesa-kgsl-26.1.0`。仅实验 GPU 进程的 LD_LIBRARY_PATH / VK_DRIVER_FILES 指向此目录；不覆盖 Debian 原有库。具体构建见 `scripts/build-mesa-kgsl.sh` 和 cross.ini 示例。

用户真实设备测试已证明 Dev8 Android 端 Adreno (TM) 650 呈现，而 Linux GPU 未加速；Dev9 仍需真实物理 GPU probe 和官方 Denial compositor GL renderer 确认，软件结果绝不算成功。
