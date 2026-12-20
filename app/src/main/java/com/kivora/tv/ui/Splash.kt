package com.kivora.tv.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kivora.tv.ui.components.Txt
import com.kivora.tv.ui.theme.KivoraLogo
import com.kivora.tv.ui.theme.Zc
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Process-wide flag so the splash plays once per launch, not on every configuration change. */
object SplashState { var played = false }

/**
 * Zoom splash (~1.7 s): the logo springs in, a coral shockwave expands, the wordmark fades in,
 * then everything zooms through and dissolves into the home screen that is already composed underneath.
 */
@Composable
fun SplashOverlay(onFinished: () -> Unit) {
    val scale = remember { Animatable(0.5f) }
    val alpha = remember { Animatable(0f) }
    val ring = remember { Animatable(0f) }
    val word = remember { Animatable(0f) }
    val exit = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        coroutineScope {
            launch { alpha.animateTo(1f, tween(220)) }
            launch { scale.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessLow)) }
            launch { delay(180); ring.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
            launch { delay(520); word.animateTo(1f, tween(420)) }
        }
        delay(200)
        exit.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
        SplashState.played = true
        onFinished()
    }
    Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = 1f - exit.value }.background(Zc.Bg), Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension * (0.08f + 0.5f * ring.value)
            drawCircle(Zc.Coral.copy(alpha = (1f - ring.value) * 0.55f), r, style = Stroke(width = 3.dp.toPx()))
        }
        Column(
            Modifier.graphicsLayer { val z = 1f + exit.value * 2.2f; scaleX = z; scaleY = z },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            KivoraLogo(96.dp, Modifier.graphicsLayer { scaleX = scale.value; scaleY = scale.value; this.alpha = alpha.value })
            Spacer(Modifier.height(18.dp))
            Txt(
                "Kivora", TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp, color = Zc.Text),
                Modifier.graphicsLayer { this.alpha = word.value; translationY = (1f - word.value) * 12f },
            )
        }
    }
}
