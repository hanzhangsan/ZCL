# Minecraft 26.3 graphics on Android

ZCL starts Minecraft with Vulkan preferred. On startup it writes a system-driver
report to the launcher under Logs → Graphics capabilities (日志 → 图形能力).
The report identifies the GPU, Vulkan version, driver version, and required
features or extensions that the 26.3 client checks. Minecraft performs its own
window-surface and device initialization after the report.

The 26.3 client requests VK_EXT_vertex_attribute_divisor. When the system
driver exposes an equivalent VK_KHR_vertex_attribute_divisor, the adapter
translates the extension name for the client and device creation. It checks
vertexAttributeInstanceRateDivisor and supportsNonZeroFirstInstance before
offering the alias. Devices that already pass with the original extension
continue through the system loader. The adapter does not supply missing
features, present modes, or desktop OpenGL.

The client's OpenGL fallback requests desktop OpenGL 3.3 Core through SDL.
The stock Android EGL stack normally exposes OpenGL ES, which can yield an
EGL config error when asked for that desktop profile. Selecting OpenGL in
Minecraft cannot provide such a context on its own. A compatible desktop
OpenGL translation layer would require its own validation.

Dimensity 9500 uses an Arm Mali-G1 Ultra. Android 16's Vulkan 1.4 launch
requirement and the GPU's advertised API do not tell us which extension names
and feature bits an individual phone's firmware exposes. On a phone showing
"Device missing capabilities", record the Graphics capabilities report and
the matching Startup log. The latter contains Minecraft's own Vulkan and SDL
failure details.

- [Minecraft 26.3 release notes](https://www.minecraft.net/en-us/article/minecraft-java-edition-26-3)
- [Android Vulkan implementation requirements](https://source.android.com/docs/core/graphics/implement-vulkan)
- [MediaTek Dimensity 9500 product specifications](https://www.mediatek.com/products/smartphones/mediatek-dimensity-9500)
- [Khronos vertex attribute divisor compatibility](https://docs.vulkan.org/refpages/latest/refpages/source/VK_KHR_vertex_attribute_divisor.html)
