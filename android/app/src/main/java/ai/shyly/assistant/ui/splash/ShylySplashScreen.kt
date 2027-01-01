package ai.shyly.assistant.ui.splash

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.shyly.assistant.ui.brand.ShylyLogo
import kotlinx.coroutines.delay

/** Shyly 6.0 splash: new S-orbit mark draws in on near-black, wordmark
 *  fades up, then home. Short and calm (~2.4s), adapted from Rakesh's
 *  white-on-black splash direction. */
@Composable
fun ShylySplashScreen(onAnimationFinished: () -> Unit) {
    val mark = remember { Animatable(0f) }
    val text = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        mark.animateTo(1f, tween(1100, easing = FastOutSlowInEasing))
        text.animateTo(1f, tween(700, easing = FastOutSlowInEasing))
        delay(600)
        onAnimationFinished()
    }
    Box(
        Modifier.fillMaxSize().background(
            Brush.radialGradient(listOf(Color(0xFF0B1224), Color(0xFF05070D))),
        ),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            ShylyLogo(
                modifier = Modifier.size(168.dp)
                    .alpha(mark.value)
                    .graphicsLayer(scaleX = 0.86f + 0.14f * mark.value, scaleY = 0.86f + 0.14f * mark.value),
            )
            Spacer(Modifier.height(28.dp))
            Text(
                "SHYLY AI", color = Color.White.copy(alpha = text.value),
                fontSize = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 10.sp,
                modifier = Modifier.alpha(text.value),
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "INTELLIGENCE, IN FLOW", color = Color(0xFF94A3C4).copy(alpha = text.value),
                fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 3.sp,
                modifier = Modifier.alpha(text.value),
            )
        }
    }
}
