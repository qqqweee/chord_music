package com.example.chord.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.chord.ui.theme.ChordFont
import kotlinx.coroutines.delay

private val Ink = Color(0xFF14110F)
private val Cream = Color(0xFFEFE8D8)
private val Hot = Color(0xFFFF6B45)

/**
 * App open screen. The Chord mark draws itself as a thin line, fills in,
 * then the name fades in under it. About 2 s, then [onFinished].
 */
@Composable
fun ChordSplash(onFinished: () -> Unit) {
    val draw = remember { Animatable(0f) }
    val fill = remember { Animatable(0f) }
    val word = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        draw.animateTo(1f, tween(1000, easing = LinearEasing))
        fill.animateTo(1f, tween(450, easing = FastOutSlowInEasing))
        word.animateTo(1f, tween(450, easing = FastOutSlowInEasing))
        delay(450)
        onFinished()
    }

    // Flag of the Chord mark. Same shape as AppLogo.
    val flag = remember {
        Path().apply {
            moveTo(244f, 410f); lineTo(244f, 128f)
            cubicTo(244f, 114f, 256f, 106f, 270f, 111f)
            cubicTo(330f, 130f, 376f, 170f, 372f, 238f)
            cubicTo(370f, 276f, 350f, 298f, 328f, 306f)
            cubicTo(350f, 268f, 344f, 220f, 276f, 192f)
            lineTo(276f, 410f); close()
        }
    }
    val measure = remember { PathMeasure().also { it.setPath(flag, false) } }

    // Same colour as the system splash, so the hand-off is invisible. Blocks touches.
    Box(Modifier.fillMaxSize().background(Ink).pointerInput(Unit) {}, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(Modifier.size(width = 76.dp, height = 104.dp)) {
                val s = size.height / 320f
                val line = 1.6.dp.toPx() / s
                val stroke = Stroke(line, cap = StrokeCap.Round, join = StrokeJoin.Round)
                scale(s, pivot = Offset.Zero) {
                    translate(-150f, -100f) {
                        // Flag: line draws along the path.
                        val seg = Path()
                        measure.getSegment(0f, measure.length * draw.value, seg, true)
                        drawPath(seg, Hot, style = stroke)
                        drawPath(flag, Hot.copy(alpha = fill.value))
                        // Three notes: outlines appear one by one, then fill.
                        listOf(348f to 380f, 268f to 300f, 188f to 220f).forEachIndexed { i, (y, cy) ->
                            val a = ((draw.value * 1.6f) - i * 0.25f).coerceIn(0f, 1f)
                            rotate(-18f, pivot = Offset(204f, cy)) {
                                drawRoundRect(Hot.copy(alpha = a), Offset(162f, y), Size(84f, 64f), CornerRadius(18f), style = stroke)
                                drawRoundRect(Hot.copy(alpha = fill.value), Offset(162f, y), Size(84f, 64f), CornerRadius(18f))
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(
                "Chord",
                Modifier.graphicsLayer {
                    alpha = word.value
                    translationY = (1f - word.value) * 10.dp.toPx()
                },
                style = TextStyle(
                    fontFamily = ChordFont, fontWeight = FontWeight.SemiBold,
                    fontSize = 32.sp, letterSpacing = (-0.8).sp, color = Cream,
                ),
            )
        }
    }
}
