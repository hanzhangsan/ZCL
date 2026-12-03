package com.zcl.client.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Original Ore-inspired design tokens. No Bedrock/Ore UI assets, fonts or code
 * are used; colors and proportions are our own interpretation.
 */
object OreColors {
    val Background = Color(0xFF1E1F22)
    val Surface = Color(0xFF2B2C2F)
    val SurfaceRaised = Color(0xFF3A3B3E)
    val Border = Color(0xFF4A4B4E)
    val Text = Color(0xFFF2F3F5)
    val TextMuted = Color(0xFFA7A9AD)
    val Green = Color(0xFF3C8527)
    val GreenBright = Color(0xFF6CC349)
    val Yellow = Color(0xFFF2C94C)
    val Red = Color(0xFFF46D6D)
}

val OreShape = RoundedCornerShape(10.dp)

@Composable
fun OreCard(
    modifier: Modifier = Modifier,
    accent: Color? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .background(OreColors.Surface, OreShape)
            .border(BorderStroke(1.dp, accent ?: OreColors.Border), OreShape)
            .padding(18.dp),
        content = content,
    )
}

@Composable
fun OreSectionTitle(text: String, trailing: (@Composable () -> Unit)? = null) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            color = OreColors.Text,
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.weight(1f))
        trailing?.invoke()
    }
}

@Composable
fun OreLabel(text: String, color: Color = OreColors.TextMuted) {
    Text(text = text, color = color, fontSize = 12.sp, fontWeight = FontWeight.Medium)
}

@Composable
fun OreValue(text: String, mono: Boolean = false) {
    Text(
        text = text,
        color = OreColors.Text,
        fontSize = 14.sp,
        fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
    )
}

@Composable
fun OreStatRow(label: String, value: String, mono: Boolean = false) {
    val font = if (mono) FontFamily.Monospace else FontFamily.Default
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        if (maxWidth < 400.dp || value.length > 36) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                OreLabel(label)
                Text(value, color = OreColors.Text, fontSize = 13.sp, fontFamily = font)
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OreLabel(label)
                Text(value, color = OreColors.Text, fontSize = 13.sp, fontFamily = font)
            }
        }
    }
}

@Composable
fun OreDivider() {
    Spacer(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(OreColors.Border)
    )
}

@Composable
fun OreBadge(text: String, color: Color = OreColors.GreenBright) {
    Box(
        modifier = Modifier
            .background(color.copy(alpha = 0.14f), RoundedCornerShape(50))
            .border(BorderStroke(1.dp, color.copy(alpha = 0.6f)), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 3.dp)
    ) {
        Text(text = text, color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun OreButton(
    text: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val bg = when {
        !enabled -> OreColors.SurfaceRaised.copy(alpha = 0.5f)
        primary -> OreColors.Green
        else -> OreColors.SurfaceRaised
    }
    val fg = when {
        !enabled -> OreColors.TextMuted
        primary -> Color.White
        else -> OreColors.Text
    }
    Box(
        modifier = modifier
            .height(46.dp)
            .background(bg, OreShape)
            .border(
                BorderStroke(1.dp, if (primary) OreColors.GreenBright.copy(alpha = 0.5f) else OreColors.Border),
                OreShape
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = text, color = fg, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun OreProgressBar(fraction: Float, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(8.dp)
            .background(OreColors.SurfaceRaised, RoundedCornerShape(50))
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .height(8.dp)
                .background(OreColors.GreenBright, RoundedCornerShape(50))
        )
    }
}
