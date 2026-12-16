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

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.google.android.material.color.utilities.Scheme
import kotlinx.coroutines.flow.catch
import java.io.IOException

private val Context.visualStore by preferencesDataStore("launcher_appearance")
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
    val colors = if(seed=="wallpaper") {
        if(dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
    } else remember(seed,dark) {
        val argb = android.graphics.Color.parseColor("#"+seed)
        val s = if(dark) Scheme.dark(argb) else Scheme.light(argb)
        val base = if(dark) darkColorScheme() else lightColorScheme()
        base.copy(primary=Color(s.primary),onPrimary=Color(s.onPrimary),
            primaryContainer=Color(s.primaryContainer),onPrimaryContainer=Color(s.onPrimaryContainer),
            secondary=Color(s.secondary),onSecondary=Color(s.onSecondary),
            secondaryContainer=Color(s.secondaryContainer),onSecondaryContainer=Color(s.onSecondaryContainer),
            tertiary=Color(s.tertiary),onTertiary=Color(s.onTertiary),
            tertiaryContainer=Color(s.tertiaryContainer),onTertiaryContainer=Color(s.onTertiaryContainer),
            background=Color(s.background),onBackground=Color(s.onBackground),
            surface=Color(s.surface),onSurface=Color(s.onSurface),surfaceTint=Color(s.primary),
            surfaceVariant=Color(s.surfaceVariant),onSurfaceVariant=Color(s.onSurfaceVariant),
            outline=Color(s.outline),outlineVariant=Color(s.outlineVariant),
            surfaceContainer=androidx.compose.ui.graphics.lerp(Color(s.surface),Color(s.primary),.06f),
            surfaceContainerLow=androidx.compose.ui.graphics.lerp(Color(s.surface),Color(s.primary),.035f),
            surfaceContainerHigh=androidx.compose.ui.graphics.lerp(Color(s.surface),Color(s.primary),.10f),
            surfaceContainerHighest=Color(s.surfaceVariant),surfaceContainerLowest=Color(s.surface))
    }
    CompositionLocalProvider(LocalAppearance provides style) {
        MaterialTheme(colorScheme=colors, motionScheme=MotionScheme.expressive(), shapes=Shapes(medium=RoundedCornerShape(20.dp),large=RoundedCornerShape(28.dp),extraLarge=RoundedCornerShape(36.dp))) {
            Surface(Modifier.fillMaxSize(), color=colors.background) { content() }
        }
    }
}

@Composable
internal fun AppearancePanel(showLayout:Boolean=true) {
    val style=LocalAppearance.current
    val current=style["color"].ifBlank { seeds.first() }
    var custom by rememberSaveable { mutableStateOf(false) }
    val recent=style["recent"].split(",").filter { it.length==6 }
    Text("主题颜色",style=MaterialTheme.typography.titleLarge)
    seeds.chunked(4).forEach { line ->
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            line.forEach { hex ->
                Column(Modifier.weight(1f).clip(RoundedCornerShape(18.dp))
                    .background(if(current==hex) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer)
                    .clickable { style.update("color",hex) }.padding(vertical=10.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                    Box(Modifier.size(36.dp).background(Color(android.graphics.Color.parseColor("#"+hex)),RoundedCornerShape(50)),contentAlignment=Alignment.Center) {
                        if(current==hex) Icon(Icons.Default.Check,null,tint=Color.White)
                    }
                    Text(labels[seeds.indexOf(hex)],fontSize=12.sp)
                }
            }
        }
    }
    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        FilledTonalButton({custom=true}) { Text("自定义颜色") }
        FilterChip(current=="wallpaper",{style.update("color","wallpaper")},{Text("动态取色")})
    }
    if(recent.isNotEmpty()) LazyRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        items(recent) { hex -> AssistChip({style.update("color",hex)},{Text("#"+hex)},leadingIcon={Box(Modifier.size(16.dp).background(Color(android.graphics.Color.parseColor("#"+hex)),RoundedCornerShape(50)))}) }
    }
    @Composable fun choices(key:String, values:List<String>) {
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
            values.forEachIndexed { i,t -> FilterChip((style[key].toIntOrNull()?:0)==i,{style.update(key,i.toString())},{ Text(t) }) }
        }
    }
    choices("mode",listOf("跟随系统","浅色","深色"))
    if(showLayout){
        Text("窗口布局",style=MaterialTheme.typography.titleMedium)
        choices("layout",listOf("自动适配","手机","平板"))
        TextButton({style.update("mode","0");style.update("color",seeds.first())}) { Text("恢复默认主题") }
    }
    if(custom){
        var hex by rememberSaveable { mutableStateOf(if(current=="wallpaper") seeds.first() else current) }
        val parsed=hex.takeIf { it.length==6 }?.toIntOrNull(16)
        val hsv=remember { FloatArray(3).also { android.graphics.Color.colorToHSV((parsed?:0) or 0xff000000.toInt(),it) } }
        var hue by rememberSaveable { mutableFloatStateOf(hsv[0]/360f) }
        var sat by rememberSaveable { mutableFloatStateOf(hsv[1]) }
        var value by rememberSaveable { mutableFloatStateOf(hsv[2]) }
        AlertDialog(onDismissRequest={custom=false},title={Text("自定义颜色")},text={
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Box(Modifier.fillMaxWidth().height(52.dp).background(Color((parsed?:0) or 0xff000000.toInt()),RoundedCornerShape(20.dp)))
                OutlinedTextField(hex,{ input ->
                    hex=input.trim().removePrefix("#").uppercase().filter { it in "0123456789ABCDEF" }.take(6)
                    if(hex.length==6){
                        android.graphics.Color.colorToHSV(hex.toInt(16) or 0xff000000.toInt(),hsv)
                        hue=hsv[0]/360f;sat=hsv[1];value=hsv[2]
                    }
                },label={Text("HEX")},singleLine=true)
                listOf("色相","饱和度","明度").forEachIndexed { i,t ->
                    Text(t)
                    Slider(listOf(hue,sat,value)[i],{ f ->
                        when(i){0->hue=f;1->sat=f;else->value=f}
                        hex="%06X".format(android.graphics.Color.HSVToColor(floatArrayOf(hue*360,sat,value)) and 0xffffff)
                    })
                }
            }
        },confirmButton={TextButton({style.update("color",hex);style.update("recent",(listOf(hex)+recent).distinct().take(6).joinToString(","));custom=false},enabled=parsed!=null){Text("应用")}},
            dismissButton={TextButton({custom=false}){Text("取消")}})
    }
}
