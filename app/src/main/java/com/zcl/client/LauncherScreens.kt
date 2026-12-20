package com.zcl.client

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zcl.client.download.ClientLoader
import kotlinx.coroutines.launch

import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import com.zcl.client.ui.OreColors

internal enum class Page(val label:String) {
    Home("首页"), Instances("游戏库"), Explore("探索"), Settings("设置"),
    Mods("模组管理"), Downloads("下载中心"), Account("账户")
}
internal enum class SettingsRoute(val title:String) {
    Accounts("账户管理"), TouchControls("触控键位"), Logs("日志"), About("关于")
}

@Composable
internal fun Brand(){
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        Image(painterResource(R.mipmap.ic_zcl_launcher),null,Modifier.size(44.dp).drawWithContent {
            val u=size.width/192f
            val mask=Path().apply {
                addRect(androidx.compose.ui.geometry.Rect(86*u,29*u,106*u,50*u))
                moveTo(38*u,87*u);lineTo(96*u,56*u);lineTo(154*u,87*u)
                lineTo(153*u,148*u);lineTo(96*u,175*u);lineTo(39*u,148*u);close()
            }
            clipPath(mask){ this@drawWithContent.drawContent() }
        })
        Text("ZCL",fontSize=25.sp,fontWeight=FontWeight.Black)
    }
}

@Composable
internal fun Forest(modifier:Modifier){
    Image(painterResource(R.drawable.zcl_forest),null,modifier,contentScale=ContentScale.Crop)
}

@Composable
internal fun ScrollPane(modifier:Modifier=Modifier,body:@Composable ColumnScope.()->Unit){
    Column(modifier.verticalScroll(rememberScrollState()).padding(bottom=24.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp),content=body)
}

internal fun formatLastPlayed(at: Long): String =
    if (at <= 0L) "从未" else java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
        .format(java.util.Date(at))

internal fun humanBytes(bytes: Long): String = when {
    bytes >= 1_073_741_824 -> "%.1f GB".format(bytes / 1_073_741_824.0)
    bytes >= 1_048_576 -> "%.1f MB".format(bytes / 1_048_576.0)
    bytes >= 1024 -> "%.0f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}

internal fun jreDisplay(version: String): String = if (version == "missing") "缺失" else version

@Composable
internal fun PageHeader(title: String, subtitle: String) {
    Text(title, color = OreColors.Text, fontSize = 30.sp, fontWeight = FontWeight.Bold)
    Text(subtitle, color = OreColors.TextMuted, fontSize = 13.sp)
    Spacer(Modifier.height(20.dp))
}
