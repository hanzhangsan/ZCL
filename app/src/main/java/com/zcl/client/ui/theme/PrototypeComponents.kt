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


private val InGroup=compositionLocalOf {false}
internal val LocalPhone=compositionLocalOf {true}
@Composable
internal fun GroupedList(modifier:Modifier=Modifier,content:@Composable ColumnScope.()->Unit){
    CompositionLocalProvider(InGroup provides true){
        Column(modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)),verticalArrangement=Arrangement.spacedBy(3.dp),content=content)
    }
}
@Composable
internal fun ActionRow(title:String,subtitle:String="",icon:ImageVector=Glyph.Settings,onClick:()->Unit)=
    ChoiceRow(title,subtitle,icon,false,onClick)
@Composable
internal fun ChoiceRow(title:String,subtitle:String="",icon:ImageVector=Glyph.Settings,selected:Boolean=false,onClick:()->Unit){
    val c=MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(if(InGroup.current)6.dp else 24.dp))
        .background(if(selected)c.secondaryContainer else c.surfaceContainer).clickable(onClick=onClick).padding(16.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
        Icon(icon,null,tint=c.primary,modifier=Modifier.size(22.dp))
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
            Text(title,fontSize=16.sp,lineHeight=22.sp,fontWeight=FontWeight.Bold)
            if(subtitle.isNotBlank()) Text(subtitle,fontSize=13.sp,lineHeight=18.sp,color=c.onSurfaceVariant)
        }
        Icon(Glyph.ChevronRight,null,Modifier.size(20.dp))
    }
}
@Composable
internal fun SegmentedButtons(labels:List<String>,selected:Int,onSelect:(Int)->Unit){
    val c=MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(27.dp)),horizontalArrangement=Arrangement.spacedBy(3.dp)){
        labels.forEachIndexed { i,s->
            val active=i==selected
            Button({onSelect(i)},Modifier.weight(1f).heightIn(min=48.dp),shape=RoundedCornerShape(if(active)27.dp else 6.dp),
                contentPadding=PaddingValues(horizontal=2.dp,vertical=8.dp),
                colors=ButtonDefaults.buttonColors(containerColor=if(active)c.primary else c.secondaryContainer,contentColor=if(active)c.onPrimary else c.onSecondaryContainer)){
                Text(s,fontSize=14.sp,fontWeight=FontWeight.Bold)
            }
        }
    }
}
@Composable
internal fun ZclSurface(content:@Composable ColumnScope.()->Unit){
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer,RoundedCornerShape(28.dp)).padding(20.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp),content=content)
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AdaptiveDialog(title:String,dismiss:()->Unit,content:@Composable ColumnScope.()->Unit){
    val body:@Composable ()->Unit={
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement=Arrangement.spacedBy(16.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){
                Text(title,Modifier.weight(1f),fontSize=24.sp,fontWeight=FontWeight.Bold)
                IconButton(dismiss){Icon(Glyph.X,"关闭",tint=MaterialTheme.colorScheme.primary)}
            }
            content()
        }
    }
    if(LocalPhone.current) ModalBottomSheet(onDismissRequest=dismiss,containerColor=MaterialTheme.colorScheme.background){body()}
    else Dialog(dismiss,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.padding(16.dp).widthIn(max=500.dp).fillMaxWidth(),shape=RoundedCornerShape(32.dp),color=MaterialTheme.colorScheme.background){body()}
    }
}

@Composable
internal fun ZclPrimary(label:String,onClick:()->Unit,modifier:Modifier=Modifier){
    Button(onClick,modifier.heightIn(min=66.dp),shape=RoundedCornerShape(30.dp)){
        Icon(Glyph.ArrowRight,null);Spacer(Modifier.width(9.dp));Text(label,fontSize=18.sp,fontWeight=FontWeight.Bold)
    }
}
