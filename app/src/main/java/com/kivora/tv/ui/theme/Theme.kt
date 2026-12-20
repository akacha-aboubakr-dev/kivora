package com.kivora.tv.ui.theme

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme

/** Kivora palette: Stremio-like deep violet-black surfaces with the Kanalo coral as the single accent. */
object Zc {
    val Bg = Color(0xFF0C0B11)
    val Surface = Color(0xFF15141D)
    val SurfaceHi = Color(0xFF1F1E2B)
    val SurfaceFocus = Color(0xFF2B2A3A)
    val Line = Color(0xFF2A2938)
    val Text = Color(0xFFFFFFFF)
    val Dim = Color(0xFFA3A2B3)
    val Faint = Color(0xFF6E6D80)
    val Coral = Color(0xFFF43F5E)
    val CoralDeep = Color(0xFFBE123C)
    val CoralTint = Color(0x33F43F5E)
    val Green = Color(0xFF22C55E)
    val Amber = Color(0xFFF59E0B)
}

object ZType {
    val Hero = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Zc.Text)
    val Title = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Zc.Text)
    val Section = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Zc.Text)
    val Body = TextStyle(fontSize = 14.sp, color = Zc.Text)
    val BodyDim = TextStyle(fontSize = 13.sp, color = Zc.Dim)
    val Small = TextStyle(fontSize = 11.sp, color = Zc.Dim)
    val Label = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Zc.Text)
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun KivoraTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Zc.Coral, onPrimary = Color.White, secondary = Zc.Coral, background = Zc.Bg, onBackground = Zc.Text,
            surface = Zc.Surface, onSurface = Zc.Text, surfaceVariant = Zc.SurfaceHi, onSurfaceVariant = Zc.Dim,
            border = Zc.Line, error = Color(0xFFEF4444),
        ),
        content = content,
    )
}

/** The Kanalo mark drawn natively: coral rounded square with three cascading bars. */
@Composable
fun KivoraLogo(size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.22f))
            .drawBehind {
                drawRect(Zc.Coral)
                val s = this.size.width
                val x = s * 0.2f; val h = s * 0.125f; val r = CornerRadius(h / 2)
                drawRoundRect(Color.White, Offset(x, s * 0.25f), Size(s * 0.55f, h), r)
                drawRoundRect(Color.White.copy(alpha = 0.8f), Offset(x, s * 0.45f), Size(s * 0.4f, h), r)
                drawRoundRect(Color.White.copy(alpha = 0.6f), Offset(x, s * 0.65f), Size(s * 0.225f, h), r)
            }
    )
}
