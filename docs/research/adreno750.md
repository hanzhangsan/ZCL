# Adreno 750 / Vulkan 1.3

Status: reported (W0-F), 2026-11-28

## Conclusion

- Snapdragon 8 Gen 3 officially supports Vulkan 1.3. Retail Adreno 750 drivers
  report **1.3.128**, conformance 1.3.6.0.
- Dynamic rendering and synchronization2 are Vulkan 1.3 core; timeline
  semaphores pass; `VK_KHR_push_descriptor` is present (32 descriptors);
  `fillModeNonSolid=true` on the sampled driver.
- Public reports show no Adreno-750-specific 26.3 failure. Failures are mostly
  Adreno 610/Mali/PowerVR (Vulkan 1.1/1.2) or shader/OIT issues.
- Turnip a7xx is Vulkan 1.4.363 / 178 extensions, rootless via libadrenotools,
  but ~3% slower overall on Adreno 750 and marked experimental. Keep optional.
- Capability collection: `adb shell cmd gpu vkjson`, `dumpsys gpu`,
  Vulkan Hardware Capability Viewer.

## Evidence

- Qualcomm Snapdragon 8 Gen 3 product brief: Vulkan 1.3
- vulkan.gpuinfo.org Adreno 750 / 732 reports (1.3.128, push descriptors)
- https://github.com/bylaws/libadrenotools
- Collabora: Turnip Vulkan 1.4 conformant on Adreno 700 series

## Gaps

- No public Adreno-750 26.3 FPS benchmark.
- `fillModeNonSolid`/push descriptor need a direct vkjson from the target phone.
