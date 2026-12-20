package com.zcl.client

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** Lucide icons. License in assets/Lucide-LICENSE.txt. */
object Glyph {
    private fun icon(name: String, vararg paths: Pair<String, Boolean>): ImageVector {
        val builder = ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        paths.forEach { (data, filled) ->
            builder.addPath(
                pathData = PathParser().parsePathString(data).toNodes(),
                fill = if (filled) SolidColor(Color.Black) else null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }
        return builder.build()
    }

    val Home: ImageVector by lazy { icon("Home",
        "M15 21v-8a1 1 0 0 0-1-1h-4a1 1 0 0 0-1 1v8" to false,
        "M3 10a2 2 0 0 1 .709-1.528l7-6a2 2 0 0 1 2.582 0l7 6A2 2 0 0 1 21 10v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z" to false
    ) }
    val Library: ImageVector by lazy { icon("Library",
        "m16 6 4 14" to false,
        "M12 6v14" to false,
        "M8 8v12" to false,
        "M4 4v16" to false
    ) }
    val Compass: ImageVector by lazy { icon("Compass",
        "M 2 12 a 10 10 0 1 0 20 0 a 10 10 0 1 0 -20 0" to false,
        "m16.24 7.76-1.804 5.411a2 2 0 0 1-1.265 1.265L7.76 16.24l1.804-5.411a2 2 0 0 1 1.265-1.265z" to false
    ) }
    val Settings: ImageVector by lazy { icon("Settings",
        "M9.671 4.136a2.34 2.34 0 0 1 4.659 0 2.34 2.34 0 0 0 3.319 1.915 2.34 2.34 0 0 1 2.33 4.033 2.34 2.34 0 0 0 0 3.831 2.34 2.34 0 0 1-2.33 4.033 2.34 2.34 0 0 0-3.319 1.915 2.34 2.34 0 0 1-4.659 0 2.34 2.34 0 0 0-3.32-1.915 2.34 2.34 0 0 1-2.33-4.033 2.34 2.34 0 0 0 0-3.831A2.34 2.34 0 0 1 6.35 6.051a2.34 2.34 0 0 0 3.319-1.915" to false,
        "M 9 12 a 3 3 0 1 0 6 0 a 3 3 0 1 0 -6 0" to false
    ) }
    val Download: ImageVector by lazy { icon("Download",
        "M12 15V3" to false,
        "M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4" to false,
        "m7 10 5 5 5-5" to false
    ) }
    val SlidersHorizontal: ImageVector by lazy { icon("SlidersHorizontal",
        "M10 5H3" to false,
        "M12 19H3" to false,
        "M14 3v4" to false,
        "M16 17v4" to false,
        "M21 12h-9" to false,
        "M21 19h-5" to false,
        "M21 5h-7" to false,
        "M8 10v4" to false,
        "M8 12H3" to false
    ) }
    val ArrowRight: ImageVector by lazy { icon("ArrowRight",
        "M5 12h14" to false,
        "m12 5 7 7-7 7" to false
    ) }
    val ArrowLeft: ImageVector by lazy { icon("ArrowLeft",
        "m12 19-7-7 7-7" to false,
        "M19 12H5" to false
    ) }
    val ChevronRight: ImageVector by lazy { icon("ChevronRight",
        "m9 18 6-6-6-6" to false
    ) }
    val ChevronDown: ImageVector by lazy { icon("ChevronDown",
        "m6 9 6 6 6-6" to false
    ) }
    val Check: ImageVector by lazy { icon("Check",
        "M20 6 9 17l-5-5" to false
    ) }
    val Plus: ImageVector by lazy { icon("Plus",
        "M5 12h14" to false,
        "M12 5v14" to false
    ) }
    val X: ImageVector by lazy { icon("X",
        "M18 6 6 18" to false,
        "m6 6 12 12" to false
    ) }
    val User: ImageVector by lazy { icon("User",
        "M19 21v-2a4 4 0 0 0-4-4H9a4 4 0 0 0-4 4v2" to false,
        "M 8 7 a 4 4 0 1 0 8 0 a 4 4 0 1 0 -8 0" to false
    ) }
    val UserPlus: ImageVector by lazy { icon("UserPlus",
        "M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2" to false,
        "M 5 7 a 4 4 0 1 0 8 0 a 4 4 0 1 0 -8 0" to false,
        "M19 8 L19 14" to false,
        "M22 11 L16 11" to false
    ) }
    val Palette: ImageVector by lazy { icon("Palette",
        "M12 22a1 1 0 0 1 0-20 10 9 0 0 1 10 9 5 5 0 0 1-5 5h-2.25a1.75 1.75 0 0 0-1.4 2.8l.3.4a1.75 1.75 0 0 1-1.4 2.8z" to false,
        "M 13 6.5 a .5 .5 0 1 0 1 0 a .5 .5 0 1 0 -1 0" to true,
        "M 17 10.5 a .5 .5 0 1 0 1 0 a .5 .5 0 1 0 -1 0" to true,
        "M 6 12.5 a .5 .5 0 1 0 1 0 a .5 .5 0 1 0 -1 0" to true,
        "M 8 7.5 a .5 .5 0 1 0 1 0 a .5 .5 0 1 0 -1 0" to true
    ) }
    val Monitor: ImageVector by lazy { icon("Monitor",
        "M4 3 H20 Q22 3 22 5 V15 Q22 17 20 17 H4 Q2 17 2 15 V5 Q2 3 4 3 Z" to false,
        "M8 21 L16 21" to false,
        "M12 17 L12 21" to false
    ) }
    val Smartphone: ImageVector by lazy { icon("Smartphone",
        "M7 2 H17 Q19 2 19 4 V20 Q19 22 17 22 H7 Q5 22 5 20 V4 Q5 2 7 2 Z" to false,
        "M12 18h.01" to false
    ) }
    val Tablet: ImageVector by lazy { icon("Tablet",
        "M6 2 H18 Q20 2 20 4 V20 Q20 22 18 22 H6 Q4 22 4 20 V4 Q4 2 6 2 Z" to false,
        "M12 18 L12.01 18" to false
    ) }
    val Play: ImageVector by lazy { icon("Play",
        "M5 5a2 2 0 0 1 3.008-1.728l11.997 6.998a2 2 0 0 1 .003 3.458l-12 7A2 2 0 0 1 5 19z" to false
    ) }
    val Box: ImageVector by lazy { icon("Box",
        "M21 8a2 2 0 0 0-1-1.73l-7-4a2 2 0 0 0-2 0l-7 4A2 2 0 0 0 3 8v8a2 2 0 0 0 1 1.73l7 4a2 2 0 0 0 2 0l7-4A2 2 0 0 0 21 16Z" to false,
        "m3.3 7 8.7 5 8.7-5" to false,
        "M12 22V12" to false
    ) }
    val Blocks: ImageVector by lazy { icon("Blocks",
        "M10 22V7a1 1 0 0 0-1-1H4a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-5a1 1 0 0 0-1-1H2" to false,
        "M15 2 H21 Q22 2 22 3 V9 Q22 10 21 10 H15 Q14 10 14 9 V3 Q14 2 15 2 Z" to false
    ) }
    val Trees: ImageVector by lazy { icon("Trees",
        "M10 10v.2A3 3 0 0 1 8.9 16H5a3 3 0 0 1-1-5.8V10a3 3 0 0 1 6 0Z" to false,
        "M7 16v6" to false,
        "M13 19v3" to false,
        "M12 19h8.3a1 1 0 0 0 .7-1.7L18 14h.3a1 1 0 0 0 .7-1.7L16 9h.2a1 1 0 0 0 .8-1.7L13 3l-1.4 1.5" to false
    ) }
    val Mountain: ImageVector by lazy { icon("Mountain",
        "m8 3 4 8 5-5 5 15H2L8 3z" to false
    ) }
    val Flower: ImageVector by lazy { icon("Flower",
        "M 9 12 a 3 3 0 1 0 6 0 a 3 3 0 1 0 -6 0" to false,
        "M12 16.5A4.5 4.5 0 1 1 7.5 12 4.5 4.5 0 1 1 12 7.5a4.5 4.5 0 1 1 4.5 4.5 4.5 4.5 0 1 1-4.5 4.5" to false,
        "M12 7.5V9" to false,
        "M7.5 12H9" to false,
        "M16.5 12H15" to false,
        "M12 16.5V15" to false,
        "m8 8 1.88 1.88" to false,
        "M14.12 9.88 16 8" to false,
        "m8 16 1.88-1.88" to false,
        "M14.12 14.12 16 16" to false
    ) }
    val Sun: ImageVector by lazy { icon("Sun",
        "M 8 12 a 4 4 0 1 0 8 0 a 4 4 0 1 0 -8 0" to false,
        "M12 2v2" to false,
        "M12 20v2" to false,
        "m4.93 4.93 1.41 1.41" to false,
        "m17.66 17.66 1.41 1.41" to false,
        "M2 12h2" to false,
        "M20 12h2" to false,
        "m6.34 17.66-1.41 1.41" to false,
        "m19.07 4.93-1.41 1.41" to false
    ) }
    val Moon: ImageVector by lazy { icon("Moon",
        "M20.985 12.486a9 9 0 1 1-9.473-9.472c.405-.022.617.46.402.803a6 6 0 0 0 8.268 8.268c.344-.215.825-.004.803.401" to false
    ) }
    val Cpu: ImageVector by lazy { icon("Cpu",
        "M12 20v2" to false,
        "M12 2v2" to false,
        "M17 20v2" to false,
        "M17 2v2" to false,
        "M2 12h2" to false,
        "M2 17h2" to false,
        "M2 7h2" to false,
        "M20 12h2" to false,
        "M20 17h2" to false,
        "M20 7h2" to false,
        "M7 20v2" to false,
        "M7 2v2" to false,
        "M6 4 H18 Q20 4 20 6 V18 Q20 20 18 20 H6 Q4 20 4 18 V6 Q4 4 6 4 Z" to false,
        "M9 8 H15 Q16 8 16 9 V15 Q16 16 15 16 H9 Q8 16 8 15 V9 Q8 8 9 8 Z" to false
    ) }
    val Gauge: ImageVector by lazy { icon("Gauge",
        "m12 14 4-4" to false,
        "M3.34 19a10 10 0 1 1 17.32 0" to false
    ) }
    val Gamepad2: ImageVector by lazy { icon("Gamepad2",
        "M6 11 L10 11" to false,
        "M8 9 L8 13" to false,
        "M15 12 L15.01 12" to false,
        "M18 10 L18.01 10" to false,
        "M17.32 5H6.68a4 4 0 0 0-3.978 3.59c-.006.052-.01.101-.017.152C2.604 9.416 2 14.456 2 16a3 3 0 0 0 3 3c1 0 1.5-.5 2-1l1.414-1.414A2 2 0 0 1 9.828 16h4.344a2 2 0 0 1 1.414.586L17 18c.5.5 1 1 2 1a3 3 0 0 0 3-3c0-1.545-.604-6.584-.685-7.258-.007-.05-.011-.1-.017-.151A4 4 0 0 0 17.32 5z" to false
    ) }
    val Wrench: ImageVector by lazy { icon("Wrench",
        "M14.7 6.3a1 1 0 0 0 0 1.4l1.6 1.6a1 1 0 0 0 1.4 0l3.106-3.105c.32-.322.863-.22.983.218a6 6 0 0 1-8.259 7.057l-7.91 7.91a1 1 0 0 1-2.999-3l7.91-7.91a6 6 0 0 1 7.057-8.259c.438.12.54.662.219.984z" to false
    ) }
    val FileText: ImageVector by lazy { icon("FileText",
        "M6 22a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h8a2.4 2.4 0 0 1 1.704.706l3.588 3.588A2.4 2.4 0 0 1 20 8v12a2 2 0 0 1-2 2z" to false,
        "M14 2v5a1 1 0 0 0 1 1h5" to false,
        "M10 9H8" to false,
        "M16 13H8" to false,
        "M16 17H8" to false
    ) }
    val Info: ImageVector by lazy { icon("Info",
        "M 2 12 a 10 10 0 1 0 20 0 a 10 10 0 1 0 -20 0" to false,
        "M12 16v-4" to false,
        "M12 8h.01" to false
    ) }
    val Copy: ImageVector by lazy { icon("Copy",
        "M10 8 H20 Q22 8 22 10 V20 Q22 22 20 22 H10 Q8 22 8 20 V10 Q8 8 10 8 Z" to false,
        "M4 16c-1.1 0-2-.9-2-2V4c0-1.1.9-2 2-2h10c1.1 0 2 .9 2 2" to false
    ) }
    val Trash2: ImageVector by lazy { icon("Trash2",
        "M10 11v6" to false,
        "M14 11v6" to false,
        "M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6" to false,
        "M3 6h18" to false,
        "M8 6V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2" to false
    ) }
    val Pencil: ImageVector by lazy { icon("Pencil",
        "M21.174 6.812a1 1 0 0 0-3.986-3.987L3.842 16.174a2 2 0 0 0-.5.83l-1.321 4.352a.5.5 0 0 0 .623.622l4.353-1.32a2 2 0 0 0 .83-.497z" to false,
        "m15 5 4 4" to false
    ) }
    val Search: ImageVector by lazy { icon("Search",
        "m21 21-4.34-4.34" to false,
        "M 3 11 a 8 8 0 1 0 16 0 a 8 8 0 1 0 -16 0" to false
    ) }
    val RefreshCw: ImageVector by lazy { icon("RefreshCw",
        "M3 12a9 9 0 0 1 9-9 9.75 9.75 0 0 1 6.74 2.74L21 8" to false,
        "M21 3v5h-5" to false,
        "M21 12a9 9 0 0 1-9 9 9.75 9.75 0 0 1-6.74-2.74L3 16" to false,
        "M8 16H3v5" to false
    ) }
    val TriangleAlert: ImageVector by lazy { icon("TriangleAlert",
        "m21.73 18-8-14a2 2 0 0 0-3.48 0l-8 14A2 2 0 0 0 4 21h16a2 2 0 0 0 1.73-3" to false,
        "M12 9v4" to false,
        "M12 17h.01" to false
    ) }
    val CircleCheck: ImageVector by lazy { icon("CircleCheck",
        "M 2 12 a 10 10 0 1 0 20 0 a 10 10 0 1 0 -20 0" to false,
        "m9 12 2 2 4-4" to false
    ) }
    val LogOut: ImageVector by lazy { icon("LogOut",
        "m16 17 5-5-5-5" to false,
        "M21 12H9" to false,
        "M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4" to false
    ) }
    val ShieldCheck: ImageVector by lazy { icon("ShieldCheck",
        "M20 13c0 5-3.5 7.5-7.66 8.95a1 1 0 0 1-.67-.01C7.5 20.5 4 18 4 13V6a1 1 0 0 1 1-1c2 0 4.5-1.2 6.24-2.72a1.17 1.17 0 0 1 1.52 0C14.51 3.81 17 5 19 5a1 1 0 0 1 1 1z" to false,
        "m9 12 2 2 4-4" to false
    ) }
    val UserRound: ImageVector by lazy { icon("UserRound",
        "M 7 8 a 5 5 0 1 0 10 0 a 5 5 0 1 0 -10 0" to false,
        "M20 21a8 8 0 0 0-16 0" to false
    ) }
    val HardDrive: ImageVector by lazy { icon("HardDrive",
        "M10 16h.01" to false,
        "M2.212 11.577a2 2 0 0 0-.212.896V18a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2v-5.527a2 2 0 0 0-.212-.896L18.55 5.11A2 2 0 0 0 16.76 4H7.24a2 2 0 0 0-1.79 1.11z" to false,
        "M21.946 12.013H2.054" to false,
        "M6 16h.01" to false
    ) }
    val Sparkles: ImageVector by lazy { icon("Sparkles",
        "M11.017 2.814a1 1 0 0 1 1.966 0l1.051 5.558a2 2 0 0 0 1.594 1.594l5.558 1.051a1 1 0 0 1 0 1.966l-5.558 1.051a2 2 0 0 0-1.594 1.594l-1.051 5.558a1 1 0 0 1-1.966 0l-1.051-5.558a2 2 0 0 0-1.594-1.594l-5.558-1.051a1 1 0 0 1 0-1.966l5.558-1.051a2 2 0 0 0 1.594-1.594z" to false,
        "M20 2v4" to false,
        "M22 4h-4" to false,
        "M 2 20 a 2 2 0 1 0 4 0 a 2 2 0 1 0 -4 0" to false
    ) }
    val Leaf: ImageVector by lazy { icon("Leaf",
        "M11 20A7 7 0 0 1 9.8 6.1C15.5 5 17 4.48 19 2c1 2 2 4.18 2 8 0 5.5-4.78 10-10 10Z" to false,
        "M2 21c0-3 1.85-5.36 5.08-6C9.5 14.52 12 13 13 12" to false
    ) }
    val RotateCcw: ImageVector by lazy { icon("RotateCcw",
        "M3 12a9 9 0 1 0 9-9 9.75 9.75 0 0 0-6.74 2.74L3 8" to false,
        "M3 3v5h5" to false
    ) }
    val Cloud: ImageVector by lazy { icon("Cloud",
        "M17.5 19H9a7 7 0 1 1 6.71-9h1.79a4.5 4.5 0 1 1 0 9Z" to false
    ) }
    val Layers: ImageVector by lazy { icon("Layers",
        "M12.83 2.18a2 2 0 0 0-1.66 0L2.6 6.08a1 1 0 0 0 0 1.83l8.58 3.91a2 2 0 0 0 1.66 0l8.58-3.9a1 1 0 0 0 0-1.83z" to false,
        "M2 12a1 1 0 0 0 .58.91l8.6 3.91a2 2 0 0 0 1.65 0l8.58-3.9A1 1 0 0 0 22 12" to false,
        "M2 17a1 1 0 0 0 .58.91l8.6 3.91a2 2 0 0 0 1.65 0l8.58-3.9A1 1 0 0 0 22 17" to false
    ) }
    val Zap: ImageVector by lazy { icon("Zap",
        "M4 14a1 1 0 0 1-.78-1.63l9.9-10.2a.5.5 0 0 1 .86.46l-1.92 6.02A1 1 0 0 0 13 10h7a1 1 0 0 1 .78 1.63l-9.9 10.2a.5.5 0 0 1-.86-.46l1.92-6.02A1 1 0 0 0 11 14z" to false
    ) }
    val Package: ImageVector by lazy { icon("Package",
        "M11 21.73a2 2 0 0 0 2 0l7-4A2 2 0 0 0 21 16V8a2 2 0 0 0-1-1.73l-7-4a2 2 0 0 0-2 0l-7 4A2 2 0 0 0 3 8v8a2 2 0 0 0 1 1.73z" to false,
        "M12 22V12" to false,
        "M3.29 7 12 12 20.71 7" to false,
        "m7.5 4.27 9 5.15" to false
    ) }
    val Globe: ImageVector by lazy { icon("Globe",
        "M 2 12 a 10 10 0 1 0 20 0 a 10 10 0 1 0 -20 0" to false,
        "M12 2a14.5 14.5 0 0 0 0 20 14.5 14.5 0 0 0 0-20" to false,
        "M2 12h20" to false
    ) }
    val KeyRound: ImageVector by lazy { icon("KeyRound",
        "M2.586 17.414A2 2 0 0 0 2 18.828V21a1 1 0 0 0 1 1h3a1 1 0 0 0 1-1v-1a1 1 0 0 1 1-1h1a1 1 0 0 0 1-1v-1a1 1 0 0 1 1-1h.172a2 2 0 0 0 1.414-.586l.814-.814a6.5 6.5 0 1 0-4-4z" to false,
        "M 16 7.5 a .5 .5 0 1 0 1 0 a .5 .5 0 1 0 -1 0" to true
    ) }
    val MousePointer2: ImageVector by lazy { icon("MousePointer2",
        "M4.037 4.688a.495.495 0 0 1 .651-.651l16 6.5a.5.5 0 0 1-.063.947l-6.124 1.58a2 2 0 0 0-1.438 1.435l-1.579 6.126a.5.5 0 0 1-.947.063z" to false
    ) }
    val Eye: ImageVector by lazy { icon("Eye",
        "M2.062 12.348a1 1 0 0 1 0-.696 10.75 10.75 0 0 1 19.876 0 1 1 0 0 1 0 .696 10.75 10.75 0 0 1-19.876 0" to false,
        "M 9 12 a 3 3 0 1 0 6 0 a 3 3 0 1 0 -6 0" to false
    ) }
    val Save: ImageVector by lazy { icon("Save",
        "M15.2 3a2 2 0 0 1 1.4.6l3.8 3.8a2 2 0 0 1 .6 1.4V19a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z" to false,
        "M17 21v-7a1 1 0 0 0-1-1H8a1 1 0 0 0-1 1v7" to false,
        "M7 3v4a1 1 0 0 0 1 1h7" to false
    ) }
    val Move: ImageVector by lazy { icon("Move",
        "M12 2v20" to false,
        "m15 19-3 3-3-3" to false,
        "m19 9 3 3-3 3" to false,
        "M2 12h20" to false,
        "m5 9-3 3 3 3" to false,
        "m9 5 3-3 3 3" to false
    ) }
    val Square: ImageVector by lazy { icon("Square",
        "M5 3 H19 Q21 3 21 5 V19 Q21 21 19 21 H5 Q3 21 3 19 V5 Q3 3 5 3 Z" to false
    ) }
    val ArrowUp: ImageVector by lazy { icon("ArrowUp",
        "m5 12 7-7 7 7" to false,
        "M12 19V5" to false
    ) }
    val ArrowDown: ImageVector by lazy { icon("ArrowDown",
        "M12 5v14" to false,
        "m19 12-7 7-7-7" to false
    ) }
    val Pause: ImageVector by lazy { icon("Pause",
        "M15 3 H18 Q19 3 19 4 V20 Q19 21 18 21 H15 Q14 21 14 20 V4 Q14 3 15 3 Z" to false,
        "M6 3 H9 Q10 3 10 4 V20 Q10 21 9 21 H6 Q5 21 5 20 V4 Q5 3 6 3 Z" to false
    ) }
    val CircleHelp: ImageVector by lazy { icon("CircleHelp",
        "M 2 12 a 10 10 0 1 0 20 0 a 10 10 0 1 0 -20 0" to false,
        "M9.09 9a3 3 0 0 1 5.83 1c0 2-3 3-3 3" to false,
        "M12 17h.01" to false
    ) }
    operator fun get(name: String): ImageVector = when (name) {
        "Home" -> Home
        "Library" -> Library
        "Compass" -> Compass
        "Settings" -> Settings
        "Download" -> Download
        "SlidersHorizontal" -> SlidersHorizontal
        "ArrowRight" -> ArrowRight
        "ArrowLeft" -> ArrowLeft
        "ChevronRight" -> ChevronRight
        "ChevronDown" -> ChevronDown
        "Check" -> Check
        "Plus" -> Plus
        "X" -> X
        "User" -> User
        "UserPlus" -> UserPlus
        "Palette" -> Palette
        "Monitor" -> Monitor
        "Smartphone" -> Smartphone
        "Tablet" -> Tablet
        "Play" -> Play
        "Box" -> Box
        "Blocks" -> Blocks
        "Trees" -> Trees
        "Mountain" -> Mountain
        "Flower" -> Flower
        "Sun" -> Sun
        "Moon" -> Moon
        "Cpu" -> Cpu
        "Gauge" -> Gauge
        "Gamepad2" -> Gamepad2
        "Wrench" -> Wrench
        "FileText" -> FileText
        "Info" -> Info
        "Copy" -> Copy
        "Trash2" -> Trash2
        "Pencil" -> Pencil
        "Search" -> Search
        "RefreshCw" -> RefreshCw
        "TriangleAlert" -> TriangleAlert
        "CircleCheck" -> CircleCheck
        "LogOut" -> LogOut
        "ShieldCheck" -> ShieldCheck
        "UserRound" -> UserRound
        "HardDrive" -> HardDrive
        "Sparkles" -> Sparkles
        "Leaf" -> Leaf
        "RotateCcw" -> RotateCcw
        "Cloud" -> Cloud
        "Layers" -> Layers
        "Zap" -> Zap
        "Package" -> Package
        "Globe" -> Globe
        "KeyRound" -> KeyRound
        "MousePointer2" -> MousePointer2
        "Eye" -> Eye
        "Save" -> Save
        "Move" -> Move
        "Square" -> Square
        "ArrowUp" -> ArrowUp
        "ArrowDown" -> ArrowDown
        "Pause" -> Pause
        "CircleHelp" -> CircleHelp
        else -> Box
    }
}
