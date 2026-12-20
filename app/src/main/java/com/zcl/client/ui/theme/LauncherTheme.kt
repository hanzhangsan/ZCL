package com.zcl.client

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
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

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.google.android.material.color.utilities.Scheme
import kotlinx.coroutines.flow.catch
import java.io.IOException

internal val Context.visualStore by preferencesDataStore("launcher_appearance")
internal val seeds = listOf("397A4A","008673","727A35","C66A20","A87500","B7455D","896348","626661")
private val labels = listOf("森林绿","薄荷青","橄榄绿","暖橙","琥珀黄","玫瑰红","胡桃棕","石墨灰")
internal class Appearance(val data: Preferences, val update: (String,String)->Unit) {
    operator fun get(key:String) = data[stringPreferencesKey(key)].orEmpty()
    val layout get() = this["layout"].toIntOrNull() ?: 0
}
internal val LocalAppearance = staticCompositionLocalOf<Appearance> { error("Missing launcher theme") }

@Composable
internal fun LauncherTheme(content:@Composable ()->Unit) {
    val ctx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val stream = remember { ctx.visualStore.data.catch { if(it is IOException) emit(emptyPreferences()) else throw it } }
    val prefs by stream.collectAsState(initial=null)
    val data = prefs ?: return
    val style = remember(data) { Appearance(data) { k,v ->
        scope.launch { ctx.visualStore.edit { it[stringPreferencesKey(k)] = v } }
    } }
    val dark = when(style["mode"]) { "1" -> false; "2" -> true; else -> isSystemInDarkTheme() }
    val seed = style["color"].ifEmpty { seeds.first() }
    val colors = if(seed == "wallpaper" && android.os.Build.VERSION.SDK_INT >= 31) {
        if(dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
    } else remember(seed,dark) {
        val rgb = (if(seed == "wallpaper") seeds.first() else seed).takeIf { it.matches(Regex("[0-9A-Fa-f]{6}")) } ?: seeds.first()
        val channels = listOf(0,2,4).map { rgb.substring(it,it+2).toInt(16) }
        fun mix(v:Int,n:Double, from:List<Int> = channels) = from.map { kotlin.math.floor(it*(1-n)+v*n+.5).toInt().coerceIn(0,255) }
        fun col(a:List<Int>) = Color(a[0],a[1],a[2])
        fun lum(a:List<Int>):Double = a.map { val x=it/255.0; if(x<=.04045) x/12.92 else Math.pow((x+.055)/1.055,2.4) }.zip(listOf(.2126,.7152,.0722)).sumOf { it.first*it.second }
        var p = channels
        var n = 0.0
        while(if(dark) lum(p)<.45 else lum(p)>.18) {
            p = mix(if(dark) 255 else 0,n)
            n += .03
        }
        val bg=if(dark) mix(10,.92) else mix(252,.95)
        val ink=if(dark) mix(252,.89) else mix(13,.85)
        val muted=if(dark) mix(220,.82) else mix(68,.87)
        val card=if(dark) mix(30,.89) else listOf(255,255,255)
        val soft=if(dark) mix(48,.68) else mix(248,.77)
        val base=if(dark) darkColorScheme() else lightColorScheme()
        base.copy(primary=col(p),onPrimary=if(dark) Color(10,25,15) else Color.White,
            background=col(bg),onBackground=col(ink),surface=col(card),onSurface=col(ink),
            surfaceVariant=col(soft),onSurfaceVariant=col(muted),
            primaryContainer=col(soft),onPrimaryContainer=col(p),
            secondaryContainer=col(soft),onSecondaryContainer=col(ink),secondary=col(p),outline=col(muted),surfaceContainer=col(card),surfaceContainerLow=col(card),
            surfaceContainerHigh=col(soft),surfaceContainerHighest=col(soft),
            error=if(dark) Color(255,175,160) else Color(165,30,15))
    }
    CompositionLocalProvider(LocalAppearance provides style) {
        MaterialTheme(colorScheme=colors, shapes=Shapes(medium=RoundedCornerShape(20.dp),large=RoundedCornerShape(28.dp),extraLarge=RoundedCornerShape(36.dp))) {
            Surface(Modifier.fillMaxSize(), color=colors.background) { content() }
        }
    }
}

internal fun appearanceName(style:Appearance):String {
    val c=style["color"].ifBlank { seeds.first() }
    return if(c=="wallpaper") "动态取色" else labels.getOrNull(seeds.indexOf(c)) ?: "#"+c
}

@Composable
internal fun AppearancePanel(showLayout:Boolean=true) {
    val style=LocalAppearance.current
    val current=style["color"].ifBlank { seeds.first() }
    var custom by rememberSaveable { mutableStateOf(false) }
    val recent=style["recent"].split(",").filter { it.matches(Regex("[0-9A-Fa-f]{6}")) }
    val cs=MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(cs.surfaceContainer).padding(12.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(16.dp)) {
            Icon(Glyph.Home,null,Modifier.background(cs.secondaryContainer,RoundedCornerShape(22.dp)).padding(horizontal=13.dp,vertical=6.dp),tint=cs.primary)
            Icon(Glyph.Library,null,tint=cs.onSurfaceVariant)
            Icon(Glyph.Settings,null,tint=cs.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Row(Modifier.background(cs.primary,RoundedCornerShape(28.dp)).padding(horizontal=17.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically){ Icon(Glyph.Play,null,tint=cs.onPrimary);Text("启动",color=cs.onPrimary) }
        }
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
        Text("主题颜色",style=MaterialTheme.typography.titleLarge)
        TextButton({custom=true}) { Icon(Glyph.Palette,null);Text("自定义") }
    }
    Column(verticalArrangement=Arrangement.spacedBy(9.dp)) { seeds.chunked(4).forEach { line ->
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(9.dp)) {
            line.forEach { hex ->
                val selected=current==hex
                Column(Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(if(selected)cs.secondaryContainer else cs.surfaceContainer).then(if(selected)Modifier.border(2.dp,cs.primary,RoundedCornerShape(20.dp)) else Modifier)
                    .clickable { style.update("color",hex) }.padding(vertical=10.dp),
                    horizontalAlignment=Alignment.CenterHorizontally) {
                    Box(Modifier.size(37.dp).background(Color(android.graphics.Color.parseColor("#"+hex)),RoundedCornerShape(50))
                        ,
                        contentAlignment=Alignment.Center) {
                        if(selected) Icon(Glyph.Check,null,tint=Color.White)
                    }
                    Text(labels[seeds.indexOf(hex)],fontSize=12.sp)
                }
            }
        }
    }
    }
    FilledTonalButton({style.update("color","wallpaper")},enabled=android.os.Build.VERSION.SDK_INT>=31,modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)) {
        Icon(Glyph.Leaf,null)
        Text("动态取色",Modifier.padding(start=8.dp))
        if(current=="wallpaper") Icon(Glyph.Check,null)
    }
    SegmentedButtons(listOf("跟随系统","浅色","深色"),style["mode"].toIntOrNull()?:0) { style.update("mode",it.toString()) }
    if(showLayout) {
        Text("窗口布局",style=MaterialTheme.typography.titleMedium)
        SegmentedButtons(listOf("自动适配","手机","平板"),style.layout) { style.update("layout",it.toString()) }
        TextButton({style.update("mode","0");style.update("color",seeds.first())}) { Text("恢复默认主题") }
    }
    if(custom) {
        var hex by rememberSaveable { mutableStateOf(if(current=="wallpaper") seeds.first() else current) }
        val parsed=hex.takeIf { it.length==6 }?.toIntOrNull(16)
        val hsv=remember { FloatArray(3).also { android.graphics.Color.colorToHSV((parsed?:0) or 0xff000000.toInt(),it) } }
        var hue by rememberSaveable { mutableFloatStateOf(hsv[0]/360f) }
        var sat by rememberSaveable { mutableFloatStateOf(hsv[1]) }
        var value by rememberSaveable { mutableFloatStateOf(hsv[2]) }
        AlertDialog(onDismissRequest={custom=false},title={Text("自定义颜色")},text={
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Box(Modifier.fillMaxWidth().height(52.dp).background(Color(android.graphics.Color.HSVToColor(floatArrayOf(hue*360,sat,value))),RoundedCornerShape(20.dp)))
                OutlinedTextField(hex,{ input ->
                    hex=input.trim().removePrefix("#").uppercase().filter { it in "0123456789ABCDEF" }.take(6)
                    if(hex.length==6){
                        android.graphics.Color.colorToHSV(hex.toInt(16) or 0xff000000.toInt(),hsv)
                        hue=hsv[0]/360f;sat=hsv[1];value=hsv[2]
                    }
                },label={Text("HEX")},singleLine=true)
                fun updateColor() {
                    hex="%06X".format(android.graphics.Color.HSVToColor(floatArrayOf(hue*360,sat,value)) and 0xffffff)
                }
                Canvas(Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(16.dp))
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down=awaitFirstDown()
                            fun move(p:Offset) {
                                sat=(p.x/size.width).coerceIn(0f,1f)
                                value=1f-(p.y/size.height).coerceIn(0f,1f)
                                updateColor()
                            }
                            move(down.position)
                            do {
                                val event=awaitPointerEvent()
                                val change=event.changes.first()
                                move(change.position)
                                change.consume()
                            } while(event.changes.any { it.pressed })
                        }
                    }) {
                    drawRect(Brush.horizontalGradient(listOf(Color.White,Color.hsv(hue*360f,1f,1f))))
                    drawRect(Brush.verticalGradient(listOf(Color.Transparent,Color.Black)))
                    val point=Offset(sat*size.width,(1f-value)*size.height)
                    drawCircle(Color.Black,9.dp.toPx(),point,style=Stroke(3.dp.toPx()))
                    drawCircle(Color.White,7.dp.toPx(),point,style=Stroke(2.dp.toPx()))
                }
                Canvas(Modifier.fillMaxWidth().height(36.dp).clip(RoundedCornerShape(18.dp))
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down=awaitFirstDown()
                            fun move(x:Float) {
                                hue=(x/size.width).coerceIn(0f,0.999999f)
                                updateColor()
                            }
                            move(down.position.x)
                            do {
                                val event=awaitPointerEvent()
                                val change=event.changes.first()
                                move(change.position.x)
                                change.consume()
                            } while(event.changes.any { it.pressed })
                        }
                    }) {
                    drawRect(Brush.horizontalGradient((0..6).map { Color.hsv((it*60f)%360f,1f,1f) }))
                    val point=Offset(hue*size.width,size.height/2)
                    drawCircle(Color.Black,10.dp.toPx(),point,style=Stroke(3.dp.toPx()))
                    drawCircle(Color.White,8.dp.toPx(),point,style=Stroke(2.dp.toPx()))
                }
                if(recent.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    recent.forEach { item ->
                        AssistChip({
                            hex=item
                            android.graphics.Color.colorToHSV(item.toInt(16) or 0xff000000.toInt(),hsv)
                            hue=hsv[0]/360f;sat=hsv[1];value=hsv[2]
                        },{Text("#"+item)},leadingIcon={
                            Box(Modifier.size(16.dp).background(Color(android.graphics.Color.parseColor("#"+item)),RoundedCornerShape(50)))
                        })
                    }
                }
            }
        },confirmButton={TextButton({style.update("color",hex);style.update("recent",(listOf(hex)+recent).distinct().take(6).joinToString(","));custom=false},enabled=parsed!=null){Text("应用")}},
            dismissButton={TextButton({custom=false}){Text("取消")}})
    }
}
