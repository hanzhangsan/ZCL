# Minecraft 26.3 / Fabric / Sodium versions

Status: reported (W0-D), 2026-11-28

## Conclusion

- Latest release at the time of research: **26.3**, released 2026-09-15.
- Java 25 (`java-runtime-epsilon`), main class
  `net.minecraft.client.main.Main`, 114 libraries, assets index 34.
- LWJGL **3.4.3**; freetype `3.4.3-mojang-2.15.0`; 26.3 uses `lwjgl-sdl`,
  not GLFW.
- Vulkan requirement: at least 1.2 + dynamic rendering + push descriptors
  (26.2 statement, unchanged in 26.3 notes). 26.3 may also require
  synchronization2/timelineSemaphore. `fillModeNonSolid` was removed as a
  requirement by MC-307996 in 26.3.
- Fabric Loader **0.20.1**, Fabric API **0.167.0+26.3**, Installer **1.1.2**.
- Sodium **0.9.3** stable, **0.9.4-beta.2** for 26.3 Vulkan testing. Vulkan is
  still experimental; Iris remains OpenGL-only.
- Sodium license is **PolyForm Shield 1.0.0**, not LGPL.

## Evidence

- https://piston-meta.mojang.com/mc/game/version_manifest_v2.json
- https://piston-meta.mojang.com/v1/packages/daeed026145a189ff7234dcd8ed5b916dc18fa9b/26.3.json
- https://fabricmc.net/
- https://modrinth.com/mod/sodium
- https://github.com/IrisShaders/Iris/issues/3357

## Gaps

- No public Adreno-750-specific 26.3 FPS data.
- Exact 26.3 Vulkan minimum (1.2 vs 1.3) needs a device capability log.
