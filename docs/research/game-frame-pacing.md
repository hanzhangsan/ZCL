# ZCL 游戏帧呈现对照

先在原版和 Fabric + Sodium 验证启动、横屏翻转、退后台后恢复、背包持物拖动、热栏、攻击与放置、中文输入。发现可重复的交互退化时，先定位并修复，再对比帧时间。

在 REDMI K80 和 Lenovo TB321FU 上分别比较当前版、优化后 TextureView 和优化后 SurfaceView。每组跑三次，单次采集 60 秒。同一设备使用同一存档和操作路线，保持渲染分辨率、帧率上限、GUI 缩放、起始热状态、事件输入及大小核开关一致。主对照关闭投屏，另外对照一次开启投屏的表现。

在「设置 → 实验性功能」打开「性能采集」，重启游戏后进入存档。开关默认关闭，各组使用相同的采集设置。脚本会先检查当前游戏进程的采集状态，再开始记录。达到测试起始状态后，在仓库根目录运行：

    pwsh -File scripts/record-game-performance.ps1 -Run k80-surface-1 -Projection off

多设备连接时加 `-Serial` 指定目标。脚本使用 `-TraceProcessor` 指定的 Perfetto 命令行分析器，也可从 PATH 或 `build/perfetto` 查找。采集期间保持在游戏中。脚本为本次采集清空设备的 SurfaceFlinger TimeStats 累计值，保存原始跟踪、显示层、起止温控、投屏信息，以及游戏日志中的实际输入模式、缓冲尺寸和画面路径。旧版日志缺少的字段可按该组的已验证配置补记，并标明来源。Perfetto 同时采集 FrameTimeline、线程调度与唤醒、CPU 频率和设备注册的 GPU 数据源。用 Perfetto 检查 trace 的数据丢失情况与实际覆盖时间。应用触控标记依赖设备和构建是否允许应用级跟踪，缺少标记时将触控延迟记为不可用。

查看 `capture.json` 的会话、覆盖范围和可比性。脚本能唯一识别游戏层时自动生成帧统计。存在多个候选层时，在 `timestats.txt` 确认确切的 `layerName`，用 `-Layer` 重跑采集。也可为已有记录单独验证直方图：

    python scripts/summarize-timestats.py <记录目录>/timestats.txt --layer "<游戏层的确切名称>"

TextureView 取承载游戏画面的 GameActivity 图层，SurfaceView 取 GameActivity 的独立绘制层。结合 `layers.txt` 核对名称和画面路径。统计使用单层的 `present2present` 直方图，1% low 取最慢 1% 区间平均时长的倒数。P95、P99 和超过 50 ms 的次数均为直方图估算，超出最大区间的样本受设备系统分桶规则影响。任一路径缺同口径的游戏层数据时，保留诊断证据，该设备的性能比较记为不可判定。

在 Perfetto 中用 FrameTimeline 找到长帧，并检查相同时段的调度、唤醒、频率和可用 GPU 轨迹。能定位到具体线程等待或 GPU 工作时再归因。对齐两条路径时同时查看触控处理延迟、超过 50 ms 的频率和热状态，保留各次运行的结果。

[Perfetto 调度数据](https://perfetto.dev/docs/data-sources/cpu-scheduling) · [Perfetto GPU 数据](https://perfetto.dev/docs/data-sources/gpu) · [Android 合成路径](https://source.android.com/docs/core/graphics/arch-tv) · [SurfaceFlinger TimeStats 源码](https://android.googlesource.com/platform/frameworks/native/+/58bca588b79f339a2ae26f4348b88ac93084e038/services/surfaceflinger/TimeStats/TimeStats.cpp)
