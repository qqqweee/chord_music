package com.example.chord.ui.home

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.chord.data.stats.RecapPeriod
import com.example.chord.ui.components.pressScale
import com.example.chord.ui.stats.story.StoryColors
import com.example.chord.ui.stats.story.Typewriter
import com.example.chord.ui.stats.story.pop
import com.example.chord.ui.stats.story.rememberReveal
import com.example.chord.ui.theme.ChordFont
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

private fun phrases(p: RecapPeriod) = when (p) {
    RecapPeriod.Week -> listOf("Listen to your music this week.", "Your week in sound is ready.", "Who ruled your replays?")
    RecapPeriod.Month -> listOf("Relive your month in music.", "Your month in sound is here.", "30 days. One soundtrack.")
    RecapPeriod.Year -> listOf("Your whole year, in sound.", "Your year in sound is here.", "A year of music. Wait for it.")
}

/**
 * Home card that says a recap is ready. Minimal: dark card, hairline border,
 * two thin flowing lines, five small bars, typed headline. Tap opens the story.
 */
@Composable
fun RecapTeaser(period: RecapPeriod, onOpen: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val enter = rememberReveal(150)
    val t = rememberInfiniteTransition(label = "teaser")
    val flow = t.animateFloat(0f, 1f, infiniteRepeatable(tween(7000, easing = LinearEasing), RepeatMode.Restart), label = "flow")
    val pulse = t.animateFloat(0.55f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulse")
    val bars = List(5) { i ->
        t.animateFloat(0.25f, 1f, infiniteRepeatable(tween(1000 + i * 130, easing = LinearEasing), RepeatMode.Reverse), label = "bar$i")
    }
    val lines = remember(period) { phrases(period) }
    val shape = RoundedCornerShape(24.dp)

    Box(
        modifier.padding(horizontal = PageGutter).padding(bottom = 20.dp).fillMaxWidth().height(164.dp)
            .pop(enter, rise = 40.dp)
            .clip(shape)
            .background(StoryColors.Ink)
            .border(0.5.dp, StoryColors.Cream.copy(alpha = 0.10f), shape)
            .pressScale(0.98f, onClick = onOpen)
    ) {
        // Thin flowing lines and five small bars.
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val ph = flow.value * 2f * PI.toFloat()
            fun wave(y: Float, amp: Float, cycles: Float, shift: Float) = Path().apply {
                for (i in 0..90) {
                    val f = i / 90f
                    val yy = y + amp * sin(f * 2f * PI.toFloat() * cycles + ph + shift)
                    if (i == 0) moveTo(w * f, yy) else lineTo(w * f, yy)
                }
            }
            drawPath(wave(h * 0.80f, h * 0.06f, 1.6f, 0f), StoryColors.Cream.copy(alpha = 0.08f), style = Stroke(1.dp.toPx(), cap = StrokeCap.Round))
            drawPath(wave(h * 0.86f, h * 0.05f, 2.2f, 1.4f), StoryColors.Hot.copy(alpha = 0.5f), style = Stroke(1.dp.toPx(), cap = StrokeCap.Round))

            val bw = 3.dp.toPx()
            val gap = 4.dp.toPx()
            val maxH = 24.dp.toPx()
            val x0 = w - 56.dp.toPx() - (bw * 5 + gap * 4)
            bars.forEachIndexed { i, s ->
                val bh = maxH * s.value
                drawRoundRect(StoryColors.Hot, Offset(x0 + i * (bw + gap), h - 24.dp.toPx() - bh), Size(bw, bh), CornerRadius(bw / 2f))
            }
        }

        Column(Modifier.fillMaxSize().padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).graphicsLayer { alpha = pulse.value }.background(StoryColors.Hot, CircleShape))
                Spacer(Modifier.size(8.dp))
                Text(
                    "YOUR ${period.word} · RECAP",
                    style = TextStyle(fontFamily = ChordFont, fontWeight = FontWeight.Medium, fontSize = 11.sp, letterSpacing = 1.4.sp, color = StoryColors.Cream.copy(alpha = 0.55f)),
                )
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier.size(28.dp).clip(CircleShape).background(StoryColors.Cream.copy(alpha = 0.08f))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Close, "Dismiss", tint = StoryColors.Cream.copy(alpha = 0.7f), modifier = Modifier.size(15.dp)) }
            }
            Spacer(Modifier.height(10.dp))
            Typewriter(
                lines,
                TextStyle(fontFamily = ChordFont, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 27.sp, letterSpacing = (-0.5).sp),
                StoryColors.Cream,
                Modifier.fillMaxWidth().height(56.dp), startDelay = 700,
            )
            Spacer(Modifier.weight(1f))
            Row(
                Modifier.clip(CircleShape).background(StoryColors.Cream).padding(start = 10.dp, end = 16.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.PlayArrow, null, tint = StoryColors.Coral, modifier = Modifier.size(20.dp))
                Spacer(Modifier.size(3.dp))
                Text("Play my story", style = TextStyle(fontFamily = ChordFont, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = StoryColors.Ink))
            }
        }
    }
}
