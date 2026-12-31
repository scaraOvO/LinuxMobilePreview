# KGSL WSI CPU-present correction (Dev14)

Base: upstream Mesa 26.1.0 (archive SHA256 a5095e6dc2986c78f0cef4c5555dc803e93b6bfe5670e991f9e8bd49395bae19).
The KGSL allocation-flag check backports the logic in Valentine's upstream
change “tu/kgsl: Fix memory type support detection for unsupported flags”
(Valentine Burley, Mesa 26.2.0 release notes:
https://docs.mesa3d.org/relnotes/26.2.0.html). It was verified by source
comparison against the official Mesa 26.2.6 archive
(b9436b3e1a8be76fbd4823dc884f90596ab7c6ac5e1867a305e66ffccfb31a92).
See the accompanying MIT-licensed upstream files/licenses.

DenialDroid additionally distinguishes a forced CPU-present WSI path on a
real GPU from a software raster device and prefers compatible noncached,
host-visible/coherent memory; fence wait errors propagate instead of
presenting potentially stale pixels. Trace logging of the known test
surface's CPU-mapped sample is explicitly enabled only by the dedicated
color probe, not by real application launches.

The patch is experimental on device. Build only the Vulkan ICD; original
Mesa/Zink/EGL remains installed and continues to drive the compositor.

0002: rootless GPU rendering via Zink ordinary render targets and synchronized
Gallium texture readback, using the Wayland SHM loader. Opt-in only; actual
hardware renderer, distinct real colors received by compositor required.
