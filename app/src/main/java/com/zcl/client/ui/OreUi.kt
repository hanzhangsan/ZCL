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
    val Background: Color @Composable get() = androidx.compose.material3.MaterialTheme.colorScheme.background
    val Surface: Color @Composable get() = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerLow
    val SurfaceRaised: Color @Composable get() = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerHigh
    val Border: Color @Composable get() = androidx.compose.material3.MaterialTheme.colorScheme.outlineVariant
    val Text: Color @Composable get() = androidx.compose.material3.MaterialTheme.colorScheme.onSurface
    val TextMuted: Color @Composable get() = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
    val Green: Color @Composable get() = androidx.compose.material3.MaterialTheme.colorScheme.primary
    val GreenBright: Color @Composable get() = androidx.compose.material3.MaterialTheme.colorScheme.primary
    val Yellow: Color @Composable get() = androidx.compose.material3.MaterialTheme.colorScheme.tertiary
    val Red: Color @Composable get() = androidx.compose.material3.MaterialTheme.colorScheme.error
}

val OreShape = RoundedCornerShape(24.dp)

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
    val colors = if (primary) androidx.compose.material3.ButtonDefaults.buttonColors()
        else androidx.compose.material3.ButtonDefaults.filledTonalButtonColors()
    androidx.compose.material3.Button(onClick=onClick, modifier=modifier, enabled=enabled, colors=colors,
        contentPadding=androidx.compose.foundation.layout.PaddingValues(horizontal=12.dp, vertical=10.dp)) {
        Text(text, fontSize=14.sp, fontWeight=FontWeight.SemiBold)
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
