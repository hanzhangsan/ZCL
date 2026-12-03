# Goal Spec：Minecraft Java 26.3 Android 客户端（Clean-room JVM + Vulkan 1.3 + Ore UI 风格）

> 状态：Draft v0.4（已锁定：Clean-room 全自研 / 启动器 + 游戏覆盖层 / 小范围内测 / 内置基础 JRE / 工作目录 ZCL / SDL3 窗口层）  
> 目标设备：Snapdragon 8 Gen 3 / Adreno 750 / Android 15 / 12 GB RAM 起  
> 游戏基线：Minecraft Java Edition **26.3** + Fabric  
> 运行时：原生 ARM64 **OpenJDK 25**（HotSpot/JIT，非 ART、非模拟器）  
> 渲染：原生 **Vulkan 1.3**（Adreno 750 原厂驱动优先，Turnip 可选）  
> UI：**Ore UI 视觉语言**的原创实现（不复制 Bedrock 资源/代码）  
> 分发：**小范围内测**（非公开上架）  
> 工作目录：`<ZCL project root>`  
> JRE 策略：**APK 内置基础 JRE 25**（离线可启动，支持校验/修复）  
> 窗口层：**SDL3（lwjgl-sdl 3.4.3）**；26.3 manifest 已确认不使用 GLFW  
> 文档用途：goal-driven 开发的主目标、验收标准、执行边界

---

## 0. 给执行 Agent 的使用方式

1. 先读完整文档，再动代码；任何与本文冲突的需求，先记录到「开放决策」并询问。
2. 按 G0 → G4 可行性门 → M0 → M8 顺序推进；每个门/里程碑必须通过「退出条件」才能进入下一个。
3. **Clean-room 硬约束**：不得复制、粘贴、改写 MojoLauncher / PojavLauncher / Amethyst 的代码；只允许阅读公开文档、Issue、日志做行为参考。
4. 不得把 Minecraft 游戏本体、资源、Bedrock 素材打进 APK；客户端只带启动器、运行时、桥接层和自有 UI。
5. 不得复制 Bedrock 的 Ore UI 图片、字体、JSON、代码；只复刻视觉语言，资产必须原创或使用 OFL/Apache 许可资源。
6. 每个阶段输出：变更摘要、真机日志、验收结果、剩余风险。
7. 目标设备只有一台时，所有性能结论必须标注「8 Gen 3 实测」，不外推到其他机型。
8. **所有项目文件只放在 `<ZCL project root>`**；不要污染 workspace 根目录或其他仓库。该目录当前为空，可直接作为新项目根目录。

### 0.1 并行取证（flash-fanout）

底层四层（JRE/LWJGL/SDL3/Vulkan）不允许「边写边猜」。每个阶段先按互斥范围并行派 `flash-scout`，把结论落到 `ZCL/docs/research/`，再由主代理做架构决策。

| Wave | 侦察范围 | 关键问题 | 产出 | 阻塞的门 |
|---|---|---|---|---|
| W0-A | OpenJDK 25 / Android arm64 | 交叉编译、JNI 加载、信号冲突、16 KB、JRE 体积 | `research/openjdk25.md` | G0 |
| W0-B | LWJGL 3.4 / lwjgl-sdl | 平台支持、native 模块、SDL3 加载、构建参数 | `research/lwjgl.md` | G1 |
| W0-C | SDL3/Surface/Vulkan | `VK_KHR_android_surface`、preTransform、AIDL Surface、Activity/Service | `research/surface.md` | G1 |
| W0-D | MC 26.3 / Fabric / Sodium | 版本元数据、Java/LWJGL、Vulkan 要求、兼容版本 | `research/versions.md` | G2/G3 |
| W0-E | Android 15 平台 | 16 KB、W^X、前台服务、跨进程 Surface、存储 | `research/android15.md` | M0/M2 |
| W0-F | Adreno 750 | Vulkan 能力、原厂 vs Turnip、公开运行报告 | `research/adreno750.md` | G2 |
| W0-G | Ore UI | 视觉 token、组件、字体、合规边界 | `research/oreui.md` | M5 |
| W0-H | 许可证 | GPL/LGPL/BSD/Zlib、内测合规、商标 | `research/licensing.md` | M8 |

**规则：**

- 单批最多 8–12 路，范围互斥；同一文件/问题不重复派。
- scout 只做取证，不做最终架构决策；结论必须带 URL，区分官方/社区/推测。
- 冲突点由主代理亲自读一次，不开新 scout 投票。
- 证据等级：`verified`（亲自确认）/ `reported`（scout 报告）/ `gap`（未找到）。
- 每个门关闭前，必须有对应的 `docs/research/*.md` 和「结论 → 证据 → 缺口」。
- 编辑代码前必须亲自读精确行；scout 摘要只用于定位，不能当编辑锚点。

---

## 1. 北极星目标（North Star）

在一台 **Snapdragon 8 Gen 3 / Android 15 / 12 GB RAM** 的真机上，安装一个 **arm64-v8a APK**，用玩家自己的 Microsoft 账号登录，下载并启动 **Minecraft Java 26.3 + Fabric**：

- 游戏跑在**自行构建的原生 ARM64 OpenJDK 25** 上，有 JIT，不是 ART 解释器、不是 Box64/Wine、不是 Linux 容器；
- 渲染走**原生 Vulkan 1.3**，F3 的 `system_specs` 明确显示 Vulkan + Adreno 750（或 Turnip），而不是 OpenGL/GL4ES/llvmpipe；
- 启动器、下载页、实例页、设置页、游戏内触摸覆盖层采用 **Ore UI 风格**；
- 720p 级渲染、8 chunk、Fast 预设下，**30 分钟平均 ≥ 30 FPS、1% low ≥ 20 FPS、无崩溃**；
- 全流程可复现：CI 能产出签名 APK，真机验收脚本能一键跑完关键路径；
- 代码与依赖可审计：OpenJDK/LWJGL/SDL/Mesa 的补丁与源码可获取。

---

## 2. 关键结果（Key Results，可量化）

| ID | Key Result | 验收方式 |
|---|---|---|
| KR1 | APK 可安装、可启动，`minSdk 32`、`targetSdk 35`、`arm64-v8a`、16 KB page 兼容 | `adb install` + `zipalign -c -P 16` + 真机启动 |
| KR2 | 启动器冷启动 ≤ 3 s，游戏热启动 ≤ 25 s，首次资源下载后启动 ≤ 60 s | 3 次取中位数，`logcat` 打点 |
| KR3 | 26.3 原版进入主菜单并加载一个世界 | 真机录屏 + 游戏日志 |
| KR4 | Fabric Loader + Fabric API + Sodium 可加载并进入世界 | `latest.log` 显示 loader/mod 列表 |
| KR5 | F3 显示 Vulkan 后端，`VK_KHR_dynamic_rendering`、`VK_KHR_push_descriptor` 均可用 | 游戏内 F3 + 自建 capability 报告 |
| KR6 | 720p/8 chunk/Fast，30 分钟平均 ≥ 30 FPS，1% low ≥ 20 FPS | Perfetto + 游戏 FPS 采样 |
| KR7 | 峰值内存 ≤ 4.5 GB，30 分钟内不被 LMK 杀死 | `dumpsys meminfo` + `logcat` |
| KR8 | 启动器 8 个核心页面 100% 使用统一 design token，无 Bedrock 资产 | 设计走查 + 资源扫描 |
| KR9 | 断网、下载中断、驱动初始化失败、游戏崩溃四类故障均可恢复并导出日志 | 故障注入测试 |
| KR10 | CI 可重复产出 APK；GPL/LGPL/BSD/PolyForm 等许可与源码获取入口齐全 | CI artifact + 合规检查 |

---

## 3. 范围（Scope）

### 3.1 做

- Android 启动器：账号登录、实例管理、版本/资源下载、Java 运行时管理、Fabric 安装、Mod 管理、设置、日志/崩溃报告。
- 自行构建的 OpenJDK 25 Android 运行时（JIT、16 KB、headless）。
- 自行构建的 LWJGL 3.4.3 Android 原生库（core / SDL3 / OpenAL / 其他 26.3 所需模块）。
- SDL3 窗口/输入后端（真实 SDL3 或 ABI 兼容 `libSDL3.so`），负责 Vulkan Surface、输入、剪贴板、显示器信息。
- Vulkan 能力探测、驱动选择（原厂 / Turnip）、Surface/交换链桥接、失败诊断。
- Fabric Loader + Fabric API + Sodium（Vulkan 实验支持）的兼容链路。
- Ore UI 风格设计系统：token、组件、8 个核心页面、游戏内触摸控制覆盖层。
- 真机性能、热、内存、稳定性验收脚本。
- 小范围内测分发：签名、测试者协议、崩溃日志收集、隐私说明。

### 3.2 不做（Non-goals）

- 不打包、不分发 Minecraft 游戏 jar、assets、libraries；全部由用户账号在运行时下载。
- 不使用 MojoLauncher / PojavLauncher / Amethyst 的代码；不 fork 它们。
- 不复制 Bedrock 的 Ore UI 资源、字体、图标、JSON、代码；不做「像素级盗版复刻」。
- 不支持 iOS；不支持 32 位；不支持 Android 14 以下作为主目标。
- 不在首版支持 Iris/光影（Iris 目前仍是 OpenGL-only，与 Vulkan 目标冲突）。
- 不做联机服务端、代理、账号共享、离线盗版登录。
- 不在首版重做游戏内全部菜单；游戏内菜单保持原版，Ore UI 只覆盖启动器与触摸覆盖层（如需全量重绘，另立资源包/Mod 项目）。
- 不追 26.4；26.4 正式版稳定后再开分支评估。
- 不首版支持多 GPU 厂商；先锁定 Adreno 750，Mali/PowerVR 后续评估。

---

## 4. 目标设备基线

| 项 | 值 |
|---|---|
| SoC | Snapdragon 8 Gen 3（SM8650） |
| GPU | Adreno 750 |
| OS | Android 15（API 35） |
| RAM | 12 GB 起（16 GB 更稳） |
| 存储 | 预留 ≥ 8 GB |
| 屏幕 | 1080p+，120 Hz |
| Vulkan | 原厂驱动 1.3.x；Turnip a7xx 作为可选回退 |
| 页面大小 | 需兼容 16 KB |

**设备准入检查（M0 必做）：**

```bash
adb shell getprop ro.product.cpu.abi
adb shell getprop ro.build.version.sdk
adb shell cmd gpu vkjson
adb shell dumpsys meminfo
adb shell getconf PAGE_SIZE
```

记录：Vulkan API 版本、driverID、`dynamicRendering`、`pushDescriptor`、`fillModeNonSolid`、`synchronization2`、swapchain 支持、preTransform 能力。

---

## 5. Clean-room 定义与允许依赖

### 5.1 Clean-room 规则

**禁止：**

- 复制、翻译、改写 MojoLauncher / PojavLauncher / Amethyst 的 Java/C/Kotlin 代码。
- 复制它们的布局文件、资源、构建脚本、补丁。
- 把它们的 APK/JAR 反编译后直接使用。

**允许：**

- 阅读公开文档、README、Issue、崩溃日志、API 说明，做**行为级**参考。
- 通过真机黑盒测试记录行为（启动参数、日志格式、UI 流程），再独立实现。
- 使用上游开源项目作为依赖（见 5.2），但必须遵守其许可证。

**证据留存：**

- `docs/cleanroom-log.md` 记录每次参考的来源、日期、参考内容、独立实现方式。
- 代码评审时检查是否出现与参考项目高度相似的命名/结构/注释。

### 5.2 允许的上游依赖

| 依赖 | 用途 | 许可证 | 使用方式 |
|---|---|---|---|
| OpenJDK 25 | JVM/JRE | GPLv2+CE | 自行交叉编译，补丁开源 |
| LWJGL 3.4.x | Java 绑定 + native | BSD-3-Clause | 自行构建 Android natives |
| SDL3 | 窗口/输入/Vulkan surface（26.3 核心依赖） | Zlib | 自行构建 Android 版，或 ABI 兼容 shim |
| Mesa / Turnip（可选） | Vulkan 驱动回退 | MIT | 可作为可选组件分发 |
| OpenAL Soft | 音频 | LGPL-2.1 | 自行构建或动态链接 |
| Fabric Loader / API | Mod 加载 | Apache-2.0 | 运行时下载/安装 |
| Sodium | 渲染优化 | **PolyForm Shield 1.0.0**（旧 1.16 分支为 LGPLv3） | 首版仅运行时从官方源下载，不镜像/不预装；如内置需单独评估 |
| AndroidX / Compose | UI | Apache-2.0 | 正常依赖 |

> 原则：**依赖可以复用，产品代码必须自研。** 不允许把 Mojo/Pojav 当作「依赖」或「参考实现」直接改。

---

## 6. 系统架构

### 6.1 生产架构：双进程（推荐）

```text
┌──────────────────────────────────────────────────────────────┐
│ App 主进程（Kotlin / Compose）                                │
│  ├─ Ore UI Design System                                     │
│  ├─ 账号 / 实例 / 下载 / Mod / 设置 / 日志                    │
│  └─ 启动 GameActivity（Intent + 配置）                        │
│                     │ Intent / 状态回调                        │
├─────────────────────┼────────────────────────────────────────┤
│ :game 进程（GameActivity，SDLActivity glue）                  │
│  ├─ libgamehost.so（JNI，加载 JVM）                           │
│  ├─ OpenJDK 25（aarch64, JIT, 16KB）                          │
│  ├─ Minecraft 26.3 + Fabric Loader + Mods                     │
│  ├─ LWJGL3 + libSDL3.so（SDL3 窗口/输入/Vulkan surface）      │
│  ├─ Vulkan loader → Adreno 750 原厂 / Turnip                  │
│  ├─ SDL_Vulkan_CreateSurface / ANativeWindow → VkSurfaceKHR   │
│  └─ SDL SurfaceView + Compose overlay（触摸/性能 HUD）         │
└──────────────────────────────────────────────────────────────┘
```

**为什么双进程：**

- HotSpot 与 Android ART 都在同一进程会争抢信号处理（SIGSEGV/SIGBUS）、线程与内存管理，风险高。
- 游戏崩溃不拖死启动器；启动器可重新拉起、保留日志。
- stock SDL3 必须与 Activity 同进程；`:game` 的 GameActivity 正好提供这个 Activity，同时把启动器隔离在外。
- Surface 可由 `:game` 自己的 Activity 持有（SDL3 需要 Activity 时），或通过 Binder/AIDL 传递（`Surface` 是 Parcelable）。

**M0 允许单进程 spike：**

- 为了最快验证 JRE + SDL3 + Vulkan，G0/G1 可先做单进程 Demo；**进入 M2 前必须切到双进程/独立 GameActivity**，否则不进入 beta。

### 6.2 关键数据流

1. 登录 → 获取 Minecraft profile / entitlements。
2. 选择 26.3 → 下载 version json、client jar、libraries、assets（校验 SHA1）。
3. 安装 Fabric Loader → 生成启动参数与 classpath。
4. 启动 `:game` GameActivity（stock SDL3 必须）→ 传递 JRE 路径、classpath、JVM 参数、窗口配置。
5. `:game` 进程 `dlopen(libjvm.so)` → `JNI_CreateJavaVM` → 启动游戏主类。
6. SDL3 初始化 video → 创建窗口/Surface → `SDL_Vulkan_CreateSurface` 或 `ANativeWindow` + `vkCreateAndroidSurfaceKHR` → 游戏 Vulkan 后端初始化。
7. 覆盖层读取游戏状态（可选）→ 通过 Binder/输入队列注入触摸/手柄输入。

---

## 7. 核心技术决策

### D1：Clean-room 自研运行时与桥接层

**决策：** 不使用 Mojo/Pojav 代码；按「上游依赖 + 自研 glue」构建。

需要自研的关键件：

1. `gamehost`：JNI 加载 `libjvm.so`、创建 JVM、设置 classpath/module path、日志重定向。
2. `libSDL3.so` Android 构建（或 ABI 兼容 shim）：26.3 的窗口/输入/Vulkan surface 走 SDL3，不再使用 GLFW。
3. `lwjgl` Android natives：core / sdl / openal / stb / vma / shaderc / spvc / freetype / jemalloc 的 NDK 构建（按实际加载情况裁剪）。
4. Vulkan surface/swapchain 桥：`VK_KHR_android_surface`、preTransform、旋转、重建。
5. 启动器核心：认证、下载、实例、Fabric、Mod、日志。
6. Ore UI 设计系统与 Compose 页面。

### D2：OpenJDK 25 自行交叉编译

- 目标：`aarch64-linux-android`，`--with-jvm-variants=server`，启用 JIT，禁用 Zero。
- 必须处理：bionic、`pthread`、`spawn`、`shm`、iconv、fontconfig、headless、16 KB page。
- 产物：精简 JRE image（`lib/server/libjvm.so`、modules、配置），不含 JDK 工具。
- **分发策略：APK 内置基础 JRE 25**，保证首次安装后无需联网即可打开启动器；游戏资源仍需联网下载。
- 启动时校验 JRE 版本、ABI、16 KB 对齐与关键文件 SHA256；损坏时提供「修复运行时」，允许从官方源重新下载同版本 JRE。
- 加载方式：`:game` 进程 `dlopen` + `JNI_CreateJavaVM`；**不依赖 `exec java`**，规避 Android W^X/exec 限制。
- **libjvm.so 必须放 `jniLibs`/`nativeLibraryDir`**（只读、apk_data_file），不要解压到 `/data/data` 再 `dlopen`；JIT 代码缓存用 `sysconf(_SC_PAGESIZE)`，不要硬编码 4096。
- 验收：设备上跑 `HelloWorld` + JNI 回调 + 1 GB 堆分配 + JIT 编译日志。

### D3：LWJGL 3.4.3 Android 构建

- 版本必须与 26.3 的 version json 匹配：**LWJGL 3.4.3**（26.3 manifest 已确认）。
- 26.3 实际模块：`lwjgl`、`lwjgl-sdl`、`lwjgl-openal`、`lwjgl-opengl`、`lwjgl-stb`、`lwjgl-vulkan`、`lwjgl-vma`、`lwjgl-shaderc`、`lwjgl-spvc`、`lwjgl-freetype`、`lwjgl-jemalloc`。
- `lwjgl-vulkan` **没有 native .so**，只用 Java 绑定 + 系统 `libvulkan.so`。
- `lwjgl-sdl` 的 `natives-linux` jar 里只有 `libSDL3.so`（Maven 实测），Java 侧通过 `Library.loadNative` 直接 dlopen SDL3；**没有 JNI 中间层**。所以 Android 侧重点是构建 SDL3，而不是写 lwjgl-sdl JNI。
- 需要为 Android 构建/替代的 native：`liblwjgl.so`、`libSDL3.so`、`libopenal.so`、`liblwjgl_stb.so`、`liblwjgl_vma.so`、`libshaderc.so`、`libspirv-cross.so`（spvc）、`libfreetype.so`、`libjemalloc.so`；`liblwjgl_opengl.so` 仅在 OpenGL 回退时需要。
- `vma` 有生成的 JNI C++（`Vma.cpp`），必须构建 `liblwjgl_vma.so`；`shaderc`/`spvc` 需自建 glslang/SPIRV-Tools/SPIRV-Cross；`freetype` 用 Mojang 定制版；`openal` 用 OpenAL Soft；`jemalloc` 可先跳过（bionic/scudo 可能已够，需验证 MC 是否显式调用）。
- SDL3 用 NDK r28c+、CMake 构建：`-DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-24 -DSDL_SHARED=ON -DSDL_STATIC=OFF`；Vulkan 默认开启，音频后端 AAudio/OpenSLES。
- 使用 NDK r28+，`-DANDROID_PLATFORM=32`，16 KB 对齐；`liblwjgl.so` 可能依赖 libffi/liblog/libdl/libandroid，需逐项确认。
- 若 LWJGL 上游无 Android 平台，新增 `android` platform 配置与 CI job；补丁单独存放并开源。

### D4：SDL3 后端（最关键的自研件，架构待 G1 定稿）

26.3 的窗口/输入已由 GLFW 切到 **SDL3**（官方技术变更 + 26.3 manifest 确认），原 GLFW shim 方案作废。实现事实：`lwjgl-sdl` 是**纯 Java 函数指针绑定**，natives jar 里只有 `libSDL3.so`，没有 JNI 中间层；SDL3 的 Android 视频/输入**硬依赖 Java `SDLActivity`**。公开 26.3 Android 日志已出现 `Created window using SDL video driver: android`、`SDL Platform: Android`，说明 stock SDL3 路径可行；G1 的重点是 Activity/overlay/生命周期，不是从零写 SDL。

**A. 真实 SDL3 + `:game` Activity（唯一可行的 stock SDL3 路线）**

- `:game` 进程放一个 `GameActivity`（继承/复用 SDL3 的 `SDLActivity` glue），SDL3 初始化 video，SDLActivity 拥有 SurfaceView，`SDL_Vulkan_CreateSurface` 创建 `VkSurfaceKHR`。
- JVM 必须与 SDLActivity 同进程；启动器进程通过 Intent 传实例/JVM 参数。
- 游戏在 `:game` 前台 Activity 中运行，不需要 game 类型 FGS；下载使用 `dataSync` FGS（target 35 限 6h/24h，超时必须 `stopSelf`），通知需 `POST_NOTIFICATIONS`。
- SDL3 **不支持** `SDL_CreateWindowFrom`，也没有 `SDL_PROP_WINDOW_CREATE_ANDROID_*`；`SDL_PROP_WINDOW_ANDROID_WINDOW_POINTER` 只是只读输出，不能把外部 Surface 注入 SDL。因此不能用「App 进程 Surface + :game Service」的 stock SDL3 方案。
- 把 SDLActivity 的 SurfaceView 放进 `FrameLayout`，上层叠 Compose overlay；需要改 SDL 的 Java glue（Zlib 许可）或在其 `setContentView` 后插入 overlay。
- **pre-rotation 自己做**：raw Vulkan 路径用 `preTransform = capabilities.currentTransform`，extent 用自然方向，旋转 MVP；不要依赖 SDL_GPU 的 identity preTransform（那是 SDL_GPU 的已知问题）。
- **Surface/swapchain 不变量**：同一 `ANativeWindow` 只能有一个 `VkSurface`；`surfaceDestroyed` 前必须停渲染线程；`VK_ERROR_OUT_OF_DATE_KHR` 重查能力并重建，`VK_SUBOPTIMAL_KHR` 尽快重建，`VK_ERROR_SURFACE_LOST_KHR` 重建 surface；重建时传 `oldSwapchain`，不要销毁在用 image。
- 优点：复用 SDL3 的 Android 输入/音频/剪贴板/手柄；缺点：SDLActivity 生命周期、Surface 重建、overlay 层级必须摸清。

**B. 自定义 `libSDL3.so` shim / patch SDL（备选）**

- 若必须把 JVM 放到无 Activity 的 `:game` Service，或需要把 App 进程的 Surface 传进来：给 SDL3 打补丁增加 Android `CreateWindowFrom`/external-window 路径，或实现只覆盖 Minecraft 调用的 `libSDL3.so`。
- 用 `ANativeWindow` + `vkCreateAndroidSurfaceKHR`；输入由 Kotlin/Compose 注入；preTransform 从 ANativeWindow 查询。
- 风险：SDL3 事件/窗口状态机较大，必须用 26.3 实际调用面收敛。首版不选，除非 A 在 G1 失败。

**G1 必须先回答：**

1. SDLActivity 的 SurfaceView 能否嵌入我们的 `FrameLayout` 并叠加 Compose overlay？
2. `:game` Activity 进程 + JVM 同进程的 30 分钟信号稳定性（`-Xrs`）是否达标？
3. 26.3 是否调用 `SDL_CreateWindow` / `SDL_Vulkan_CreateSurface`？最小行为面多大？
4. 旋转/切后台/分屏时，SDL3 Surface 重建与游戏 Vulkan swapchain 的 `preTransform` 是否一致？

**验收 Gate：** 最小 LWJGL/SDL3 Vulkan 程序在设备上创建 surface、清屏、随旋转重建；且 Compose overlay 能叠在游戏画面上。

### D5：Vulkan 驱动策略

1. 启动时枚举设备，读取 `VkPhysicalDeviceProperties` / 扩展 / features。
2. 优先原厂 Adreno 750 驱动：公开数据为 **Vulkan 1.3.128**、`dynamicRendering`/`synchronization2`/`timelineSemaphore` 可用、`VK_KHR_push_descriptor` + `maxPushDescriptors=32`、`fillModeNonSolid=true`；仍须在目标真机实测确认。
3. 不满足则提示切换 Turnip：a7xx 为 **Vulkan 1.4.363 / 178 extensions**，通过 **libadrenotools** 免 root 按应用加载；代价是 Adreno 750 上约 **3% 总体性能损失**、个别 compute 失败、少量渲染差异，标记为 experimental。
4. 记录 driverID + 失败原因，支持导出诊断包。
5. 26.3 的 Vulkan 要求：至少 **Vulkan 1.2 + dynamic rendering + push descriptors**；26.3 新后端还可能要求 `synchronization2`/`timelineSemaphore`，以真机 capability 报告为准。`fillModeNonSolid` 已在 26.3 由 MC-307996 修复移除，不再作为门槛。

### D6：Fabric / Mod 版本锁定

初始锁定（构建时以最新兼容版为准，写入 `versions.lock`）：

- Minecraft **26.3**
- Fabric Loader **0.20.1**
- Fabric API **0.167.0+26.3**
- Fabric Installer **1.1.2**
- Sodium **0.9.3**（稳定）/ **0.9.4-beta.2**（26.3 Vulkan 测试）
- 可选：Lithium、FerriteCore（需逐个验证）
- 禁止：Iris、OptiFine、VulkanMod（与内置 Vulkan 后端冲突/重复）
- 注意：Sodium 当前许可证为 **PolyForm Shield 1.0.0**，不是 LGPL；首版仅从官方源运行时下载，不镜像/不预装。

### D7：UI 用 Kotlin + Jetpack Compose，自建 Ore UI 风格设计系统

- Compose 负责启动器与覆盖层；游戏画面用 `SurfaceView` 独立层。
- 视觉基调（来自社区逆向，非官方令牌）：**0 圆角、2 px 硬描边、硬边倒角**，面板 `#313233`、标题条 `#48494A`、描边 `#1E1E1F`、上亮边 `#5A5B5C`、下暗边 `#333334`；强调色 `#6CC349` / `#8CB3FF` / `#FFE866` / `#F46D6D`；按钮绿 `#3C8527`，按下 `#1D4D13`。
- 组件尺寸参考：按钮高 40 dp、按下下沉 4 dp / 100 ms ease；开关 58×24、滑块头 28 dp、滑轨 8 dp、复选 20 dp；弹窗标题条 40 dp；遮罩 `rgba(0,0,0,0.7)`。
- 字体：标题用 OFL 像素字体（Silkscreen / Press Start 2P）；中文用 **Fusion Pixel / Ark Pixel**（含 CJK）；正文用 Noto Sans SC / Inter。**不使用 Minecraft Ten/Five/Seven 字体**。
- 图标：原创 SVG/VectorDrawable；不抓取 Bedrock 图标；不使用 Minecraft logo/音效/截图。
- 动效：按钮 100 ms、开关 125 ms 过冲、滑块 100 ms linear；禁用 Material 阴影，焦点环 2 dp + 4 dp 外扩。
- 无障碍：触控目标 ≥48 dp（至少不低于 44 dp），对比度 ≥3:1，焦点不得只靠颜色；用 `focusRequester`/`focusProperties` 显式建焦点图。
- 合规：不自称 “Ore UI”，显著标注 “NOT AN OFFICIAL MINECRAFT PRODUCT”。

### D8：账号与内测合规

- Microsoft OAuth 2.0 Device Code Flow；token 存 Android Keystore 加密。
- 不存储明文密码；不提供账号共享。
- 首次启动展示「非官方客户端」声明与隐私说明。
- 日志脱敏：token、邮箱、IP、设备序列号。
- 内测分发：签名 APK、测试者名单、测试协议、崩溃日志需明示同意；提供退出/删除数据方式。

---

## 8. 可行性门（Go / No-Go）

> Clean-room 的最大风险不是 UI，而是 JRE/LWJGL/SDL3/Vulkan 四层。先设门，门不过就停，避免投入一年后才发现走不通。

### G0：OpenJDK 25 在设备上跑起来（2–4 周）

- 交叉编译 JRE 25，`dlopen` + `JNI_CreateJavaVM`。
- 上游走 `openjdk/mobile`：`--openjdk-target=aarch64-linux-android`、NDK r29、API 32+、`--with-jvm-variants=server`、`--enable-headless-only`、`make static-libs-image`；预计需要 30+ 个 bionic 补丁（Termux openjdk-25 为参考补丁集，只做行为参考）。
- **信号冲突是首要不变量：** ART 用 libsigchain 接管 SIGSEGV/SIGBUS/SIGILL/SIGFPE，HotSpot 也会安装处理器；必须 `-Xrs` + 把游戏放到独立 `:game` 进程，不能与启动器 UI 混在一起。注意 ART 仍存在于 `:game` 进程，不能假设完全避开，必须 30 分钟 soak 验证。
- CDS：aarch64 默认 64K 对齐，16 KB 设备需 `--enable-compatible-cds-alignment` 或 `-Xshare:off`。
- 跑 `HelloWorld`、JNI 回调、1 GB 堆、JIT 编译、16 KB 检查；记录精简 JRE 体积（预计 15–30 MB stripped，待实测）。
- **通过条件：** 设备上稳定运行 30 分钟，无 signal 崩溃。
- **失败则：** 换 OpenJDK 版本/补丁集；仍失败则重新评估方案。

### G1：LWJGL + SDL3 创建 Vulkan surface（4–6 周）

- 构建 `liblwjgl.so` + `libSDL3.so` + 必要模块（vma/shaderc/spvc/freetype/openal），并接入 SDL3 的 Android `SDLActivity` glue。
- 最小程序：`SDL_Init(VIDEO)` → 创建 window → `SDL_Vulkan_CreateSurface`（或 `ANativeWindow` + `vkCreateAndroidSurfaceKHR`）→ 清屏 → 旋转重建。
- **通过条件：** 连续 10 分钟无崩溃，旋转/切后台可恢复；Compose overlay 能叠在游戏画面上。
- **失败则：** 评估 ABI 兼容 `libSDL3.so` shim / 更小 JNI 直连方案；仍失败则停。

### G2：Minecraft 26.3 原版进入世界（4–6 周）

- 用自研 launcher 下载 26.3，拼 classpath，启动。
- 目标设备原厂 Adreno 750 已确认 Vulkan 1.3.128 + 所需扩展；公开资料未发现 750 专属 26.3 崩溃，主要失败集中在 Adreno 610/Mali/PowerVR 等 1.1/1.2 设备。
- 26.3 已有多份 Android 成功日志：`Created window using SDL video driver: android`、`SDL Platform: Android`，说明 SDL3 窗口路径在 Android 上已被验证；26.3 的 SDL 调用面包括 `SDL_CreateWindowWithProperties`、`SDL_Vulkan_CreateSurface`、`SDL_SetWindowRelativeMouseMode` 等。
- F3 确认 Vulkan + Adreno 750。
- **通过条件：** 进入主菜单 → 加载世界 → 30 分钟稳定。
- **失败则：** 定位是 LWJGL/SDL3 缺失、窗口行为差异、Vulkan 扩展还是 JRE 问题；必要时缩小到 26.2 验证链路。

### G3：Fabric + Sodium（2–4 周）

- Fabric Loader/API + Sodium 进入世界。
- **通过条件：** 30 分钟稳定，日志无 mod 冲突。
- **失败则：** 锁定更保守的 Sodium 版本；不改游戏 jar。

### G4：Ore UI + 覆盖层 + 内测（6–10 周）

- 8 页 UI、触摸控制、性能预算、内测分发。
- **通过条件：** KR1–KR10 全部通过。

> 总工期估算（2–3 名熟悉 Android NDK/JVM/LWJGL 的工程师）：**9–14 个月**。  
> 单人全职：**18–24 个月**。  
> 如果 G0/G1 超过 8 周仍未通过，应停下来做 go/no-go 评审（含调整范围/引入现成运行时），由项目 owner 决策，而不是继续硬扛。

---

## 9. 里程碑（Goal-Driven）

### M0：设备与工具链基线（2–3 周）

**Goal：** 建立可重复的构建/调试环境，完成 G0。

**任务：**
- 在 `<ZCL project root>` 初始化项目仓库与目录骨架。
- 固定 NDK、CMake、Gradle、JDK、Android SDK 版本。
- 构建 OpenJDK 25 JRE，跑通 JNI HelloWorld。
- 采集 `vkjson`、页面大小、GPU 驱动信息。
- 建立 `docs/device-baseline.md`。

**退出条件：** G0 通过；CI 能构建 JRE 产物；真机日志可回收。

### M1：LWJGL + SDL3 + Vulkan surface（4–6 周）

**Goal：** 完成 G1，证明自研 SDL3 窗口层可行。

**任务：**
- 构建 LWJGL core / vma / shaderc / spvc / freetype / openal / stb natives；构建 `libSDL3.so`。
- 接入 SDL3 Android Java glue（SDLActivity），把 SurfaceView 放进可叠加 Compose overlay 的容器。
- 最小 Vulkan demo：`SDL_Init(VIDEO)` → window → surface → 清屏 → 旋转/切后台重建。
- 记录 preTransform、swapchain、ANativeWindow 生命周期行为。

**退出条件：** G1 通过；Demo APK 可安装；日志可诊断。

### M2：26.3 原版启动（4–6 周）

**Goal：** 完成 G2，游戏进入世界。

**任务：**
- 启动器核心：版本元数据、下载、classpath、JVM 参数。
- `gamehost` + `:game` 双进程 + GameActivity/Intent + SDLActivity glue。
- 首次启动引导、错误提示、日志重定向。
- 逐项补齐 SDL3 行为差异（以游戏日志为准）。

**退出条件：** 26.3 原版进世界；F3 Vulkan；30 分钟稳定。

### M3：账号、实例、下载产品化（4–6 周）

**Goal：** 从「能启动」到「可日常使用」。

**任务：**
- Microsoft 设备码登录、token 加密、刷新。
- 实例模型、JRE 管理、内存/分辨率/渲染器设置。
- 下载器：并发、断点续传、SHA1、镜像、空间检查。
- 崩溃恢复、日志导出、诊断页。

**退出条件：** 全新安装 → 登录 → 下载 → 启动全流程；断网/中断可恢复。

### M4：Fabric 与 Mod（3–4 周）

**Goal：** 完成 G3。

**任务：**
- Fabric Loader **0.20.1** / Installer **1.1.2** 安装器（版本锁定、校验、回滚）。
- Fabric API **0.167.0+26.3** / Sodium **0.9.3**（或 0.9.4-beta.2）兼容矩阵。
- Mod 管理：启用/禁用、冲突提示、崩溃归因。
- `latest.log` 解析：loader 版本、mod 列表、Vulkan 初始化结果。
- 禁止 Iris/OptiFine/VulkanMod 的提示与拦截。

**退出条件：** Fabric + API + Sodium 进世界，30 分钟稳定；禁用 Sodium 可回退原版 Vulkan。

### M5：Ore UI 设计系统与启动器（6–8 周）

**Goal：** 8 个核心页面全部 Ore UI 风格，且不侵权。

**页面：**
1. 首次启动/登录
2. 首页（继续游戏/最近实例）
3. 实例列表
4. 实例详情（版本、Fabric、内存、渲染器）
5. 下载/安装进度
6. Mod 管理
7. 设置（图形、Java、控制、存储、关于）
8. 日志/崩溃报告

**设计系统：**
- `OreTheme`：颜色、字体、圆角、间距、动效。
- 组件库 + Compose Preview + 截图回归。
- 焦点态/手柄导航/键盘 Tab。
- 48 dp 触控目标、对比度、动态字体。
- 资源扫描：确保无 Bedrock 提取物。

**退出条件：** 8 页可走通，无占位图/默认 Material 控件裸露；设计走查通过；资源清单 100% 原创/OFL。

### M6：游戏内覆盖层与输入（4–6 周）

**Goal：** 触屏可玩，键鼠/手柄可用，覆盖层不干扰渲染。

**任务：**
- 触摸控制：摇杆、视角、跳跃、潜行、攻击/使用、物品栏、聊天。
- 布局编辑器：位置、大小、透明度、预设。
- 键鼠映射；手柄焦点；输入注入延迟测试。
- 性能 HUD：FPS、帧时间、内存、驱动、温度（可选）。
- 覆盖层与游戏菜单的互斥/暂停逻辑。

**退出条件：** 仅触屏完成「移动 → 挖方块 → 放置 → 打开物品栏 → 聊天」；输入延迟可接受；不误触系统手势。

### M7：性能、热、稳定性（4–6 周）

**Goal：** 达到 KR6–KR9。

**任务：**
- 分辨率缩放（720p/900p/1080p）、帧率上限、渲染距离预设。
- 热管理：30 分钟温度/频率记录；降级策略。
- 启动耗时优化：JIT 预热、资源缓存、类预加载。
- 崩溃上报（本地优先，可选远端）、日志打包。
- 验收脚本：`scripts/acceptance.sh`（adb 驱动）。

**退出条件：** 720p/8 chunk/Fast 30 分钟达标；切后台/旋转/断网恢复通过。

### M8：内测发布（3–4 周）

**Goal：** 小范围可分发、可支持、可回滚。

**任务：**
- 签名 APK、版本号、渠道、升级/回滚。
- 测试者协议、隐私说明、数据删除入口。
- 已知问题清单、反馈模板、日志收集流程。
- 源码/许可/补丁获取页：OpenJDK GPLv2+CE 源码/书面要约、LWJGL BSD-3、SDL Zlib、OpenAL LGPL、Sodium PolyForm（仅官方源运行时下载）。
- 发布检查表与回滚演练。

**退出条件：** 10–30 名测试者安装成功；崩溃率/反馈可控；合规材料齐全。

---

## 10. 验收测试矩阵

| # | 场景 | 步骤 | 期望 |
|---|---|---|---|
| T1 | 全新安装 | 卸载 → 安装 → 启动 | 3 s 内出启动器；无崩溃 |
| T2 | 登录 | 设备码登录 | 成功获取 profile；token 加密存储 |
| T3 | 下载 26.3 | 弱网/断网/续传 | SHA1 正确；可恢复；空间不足有提示 |
| T4 | 原版启动 | 进主菜单 → 世界 | F3 显示 Vulkan；无 GL 回退 |
| T5 | Fabric | 安装 loader + API | `latest.log` 显示正确版本 |
| T6 | Sodium | 启用 Sodium | 进入世界；30 分钟稳定 |
| T7 | 性能 | 720p/8 chunk/Fast 30 min | 平均 ≥30 FPS；1% low ≥20 |
| T8 | 内存 | 30 min + 切后台 | 峰值 ≤4.5 GB；不被杀 |
| T9 | 旋转/分辨率 | 横竖屏/改分辨率 | 不黑屏；交换链重建成功 |
| T10 | 驱动故障 | 强制缺扩展/坏驱动 | 明确报错 + 诊断包；不静默闪退 |
| T11 | 游戏崩溃 | 注入崩溃/杀进程 | 启动器存活；可重启；日志完整 |
| T12 | 输入 | 触屏/键鼠/手柄 | 全流程可操作；无系统手势冲突 |
| T13 | UI 合规 | 资源扫描 + 设计走查 | 无 Bedrock 资产；token 全覆盖 |
| T14 | 16 KB | `zipalign -c -P 16` + 真机 | 通过；无 native 加载失败 |
| T15 | 升级/回滚 | 旧版 → 新版 → 旧版 | 实例/存档不丢；可回滚 |
| T16 | 内测合规 | 检查包内许可/源码入口 | GPL/LGPL/BSD/PolyForm 材料齐全 |

---

## 11. 性能与资源预算

| 项 | 预算 |
|---|---|
| APK（含 JRE，不含游戏资源） | ≤ 240 MB |
| 安装后运行时（JRE + native） | ≤ 350 MB |
| 启动器内存 | ≤ 300 MB |
| 游戏堆 | 3–4 GB（可调） |
| 游戏总内存峰值 | ≤ 4.5 GB |
| 启动器冷启动 | ≤ 3 s |
| 游戏热启动 | ≤ 25 s |
| 首进世界（资源已下载） | ≤ 60 s |
| 720p/8 chunk/Fast | 平均 ≥30 FPS，1% low ≥20 FPS |
| 30 分钟表面温度 | 记录并设阈值；不承诺不降频 |
| 崩溃率 | 30 分钟 soak 0 崩溃 |

> 说明：8 Gen 3 的持续性能受机身散热影响很大；「30 FPS」是目标而非所有场景保证。测试时必须记录环境温度、是否插电、是否戴壳。

---

## 12. 风险与缓解

| 风险 | 影响 | 缓解 |
|---|---|---|
| OpenJDK 25 Android 交叉编译失败/不稳定 | 项目根基不成立 | G0 先行；准备多套补丁集；必要时降级到 21 验证链路，但 26.3 必须 25 |
| HotSpot 与 ART 信号/内存冲突 | 随机崩溃 | 双进程架构；G0 30 分钟 soak；必要时隔离 JVM 到独立进程/服务 |
| LWJGL Android natives 构建困难 | 无法启动游戏 | G1 先行；最小模块优先；补丁开源；必要时只实现游戏用到的 JNI 子集 |
| SDL3 Activity/Surface 行为与预期不一致 | 黑屏/输入错乱/崩溃 | SDLActivity glue 可定制；以游戏日志逐项补齐；最小 demo + 真机回归；保留 ABI shim 兜底 |
| preTransform/交换链处理错误 | 花屏、旋转异常、掉帧 | `preTransform=currentTransform`；自然方向 extent；旋转/分屏/后台专项测试 |
| Vulkan surface/preTransform 错误 | 花屏/旋转异常 | 直接查 `ANativeWindow` transform；旋转/分屏测试；记录 swapchain 参数 |
| Adreno 750 原厂驱动有 bug | 黑屏/崩溃 | Turnip 可选回退；capability 探测；诊断包；锁定驱动版本 |
| `VK_KHR_push_descriptor` 缺失/有 bug | 无法启动 Vulkan | 26.3 仍要求；Turnip 优先；仅诊断性绕过，不默认 |
| 26.4 改变 Vulkan 要求/默认 | 26.3 方案过期 | 锁定 26.3；26.4 单独分支；版本矩阵 |
| Fabric/Sodium 更新导致回归 | 启动失败 | `versions.lock`；Mod 兼容矩阵；一键回滚 |
| Iris 不支持 Vulkan | 无法用光影 | 首版明确不支持；如必须，另做 OpenGL 分支 |
| GPL/LGPL 合规 | 内测分发受阻 | 源码/补丁/NOTICE/重链接说明；发布前法律审查 |
| Mojang EULA 认定 “Modded Version” | 项目被要求停止/账号风险 | 内测前法律评估；严格官方源/自购/无破解；保留退出方案 |
| Sodium 许可证（PolyForm Shield） | 不能内置/镜像 | 仅官方源运行时下载；不预装、不代下；加载器允许替换 |
| Ore UI 侵权 | 下架/法律风险 | 只复刻风格；原创资产；OFL 字体；不使用 Bedrock 名称/图标 |
| Microsoft 登录/风控 | 无法登录 | 官方 OAuth；不存密码；异常提示；不使用共享账号 |
| Android 15 前台服务/存储限制 | 下载/后台被杀 | Foreground Service + 分区存储 + 断点续传 |
| 16 KB page 不兼容 | 安装/加载失败 | 构建检查 + `zipalign` + 真机验证 |
| W^X/native 库位置错误 | `dlopen` 失败/被系统拒绝 | `libjvm.so` 等放 `jniLibs`/nativeLibraryDir；不要从 app data 执行/映射可执行文件 |
| 热降频 | 帧率下滑 | 分辨率缩放、帧率上限、散热提示、性能预设 |
| 项目范围膨胀 | 延期 | 严格 Non-goals；M5 只做 8 页；游戏内菜单不重绘 |
| 单人/小团队工期误判 | 烂尾 | 先跑 G0–G2；不通过就停；按门决策，不按愿望推进 |

---

## 13. 合规与法律边界

1. **游戏本体**：APK 不含 MC jar/assets；运行时由用户账号从 Mojang 官方源下载。
2. **账号**：仅支持自有 Microsoft 账号；不做离线盗版、账号共享、绕过 entitlement。
3. **Bedrock/Ore UI**：Ore UI 是 Bedrock 的专有 UI；Mojang 的 `ore-ui` 仓库仅代码为 MIT，不包含 Minecraft 视觉识别/字体/图标。本项目只做「视觉风格参考」，所有图片、图标、字体、布局代码必须原创或使用 OFL/Apache 许可资源；不自称 “Ore UI”，并显著标注 “NOT AN OFFICIAL MINECRAFT PRODUCT”。
4. **商标**：应用名不使用「Minecraft」作为主品牌；描述可用「for Minecraft Java Edition」的合理指代；不暗示 Mojang/Microsoft 官方。
5. **OpenJDK（GPLv2+CE）**：分发 JRE 需提供对应源码/补丁获取方式；修改文件保留 notices。
6. **LWJGL（BSD-3）**：保留版权声明与许可证文本。
7. **SDL（Zlib）/ Mesa（MIT）/ OpenAL（LGPL）**：按各自许可证保留 notices；LGPL 组件允许替换/重链接。
8. **Sodium（PolyForm Shield 1.0.0）**：当前版本不是 LGPL；禁止用于与授权方竞争的产品，内置/镜像风险高。首版仅由用户从官方源运行时下载，不预装、不代下；加载器不得限制用户替换。
9. **隐私**：日志脱敏；提供隐私政策；账号 token 加密；不采集未声明数据。
10. **内测**：测试者协议、数据删除入口、崩溃日志明示同意；不公开传播 APK；NDA 不得限制 GPL 组件再分发。
11. **Mojang EULA 红线**：自研客户端可能被认定为 “Modded Version”/alteration；这是项目最大法律不确定性。内测前必须做法律评估，并严格保留：用户自购、官方源下载、无破解、无账号共享、无游戏文件分发。

---

## 14. 仓库结构建议

```text
<ZCL project root>\
├─ app/                     # Compose UI、导航、主题
│  ├─ ui/ore/               # Ore UI design system
│  ├─ ui/screens/           # 8 个核心页面
│  └─ overlay/              # 游戏内触摸/性能 HUD
├─ core/                    # 账号、实例、下载、Mod、设置
├─ runtime/                 # OpenJDK 25 构建脚本、JRE 打包、校验
├─ lwjgl/                   # LWJGL Android 构建、补丁、natives
├─ gamehost/                # JNI 加载 JVM、GameActivity、SDLActivity glue、Intent
├─ sdl-backend/             # SDL3 构建、SDLActivity glue、Surface/输入
├─ vulkan/                  # capability 探测、surface/swapchain、驱动选择
├─ gamepatch/               # 26.3 兼容补丁、Fabric 安装
├─ design/                  # token、图标源文件、截图回归
├─ scripts/                 # 构建、真机验收、日志收集
├─ docs/                    # 架构、构建、验收、合规、cleanroom-log
└─ versions.lock            # MC/Fabric/Sodium/JRE/LWJGL 版本锁定
```

---

## 15. 开放决策（需要确认）

1. **应用名/包名**：需要确定，避免与官方/现有项目冲突。
2. **Turnip**：原厂 1.3.128 已满足需求；是否额外提供 Turnip 作为实验选项（默认关闭，走 libadrenotools）？
3. **团队/预算**：2–3 人全职，还是单人业余？这直接决定 9–14 个月还是 18–24 个月。
4. **内测规模**：10 人、30 人还是 100 人？影响崩溃收集与支持成本。
5. **是否允许 26.2 回退**：如果 26.3 在 Adreno 750 上遇到阻塞，是否接受先发 26.2（Vulkan 仍可用，但要求更多）？
6. **是否要求手柄**：首版是否必须支持蓝牙手柄？建议 P1，不阻塞 beta。
7. **SDL3 Java glue**：是否接受维护一份 SDLActivity glue 的轻量 fork（Zlib 许可）？建议接受，否则 overlay/生命周期成本更高。

---

## 16. Definition of Done（总验收）

- [ ] G0–G4 全部通过，且有真机记录。
- [ ] 目标设备安装并启动，无原生库加载错误。
- [ ] APK 内置基础 JRE 25，首次安装后离线可打开启动器；运行时校验/修复可用。
- [ ] 登录、下载、启动 26.3 全流程可复现。
- [ ] F3 确认 Vulkan 1.3 + 目标 GPU；无 GL/llvmpipe 回退。
- [ ] SDL3 GameActivity 可创建窗口/Surface，旋转/切后台/分屏可恢复，Compose overlay 正常叠加。
- [ ] Fabric + Fabric API + Sodium 稳定 30 分钟。
- [ ] 720p/8 chunk/Fast 达到 KR6。
- [ ] 8 个 Ore UI 页面完成，资源合规。
- [ ] 触屏/键鼠/手柄全流程可玩。
- [ ] 故障注入四类场景全部可恢复。
- [ ] CI 产出签名 APK；文档、许可、隐私页齐全。
- [ ] 内测分发材料与回滚方案交付。

---

## 17. 前 30 天执行清单

| 周 | 任务 | 产出 |
|---|---|---|
| W1 | 初始化 `ZCL` 仓库；设备基线：vkjson、页面大小、驱动、温度；固定工具链 | `docs/device-baseline.md` |
| W2 | OpenJDK 25 交叉编译；设备跑 HelloWorld + JNI | G0 报告 |
| W3 | 1 GB 堆 + JIT + 30 分钟 soak；修复 signal/链接问题 | G0 通过/不通过 |
| W4 | LWJGL + SDL3 最小窗口；Vulkan 清屏 demo | G1 初步 demo |

> 30 天结束时只回答一个问题：**G0/G1 是否值得继续？** 如果答案是否定的，立即切换到备选方案，而不是继续投入 UI。

---

## 18. 一句话执行原则

**先证明 JRE 与 Vulkan surface 能自研跑通，再谈启动器；先锁定 26.3 与 8 Gen 3，再谈兼容；先做 8 页 Ore UI，再谈全量重绘；G0/G1 不过就停，不要用 UI 掩盖底层风险。**
