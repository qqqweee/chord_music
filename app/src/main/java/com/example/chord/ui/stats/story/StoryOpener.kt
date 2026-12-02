package com.example.chord.ui.stats.story

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.chord.data.stats.Recap
import com.example.chord.data.stats.RecapPeriod
import com.example.chord.ui.components.CoverImage
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** How long each beat of the opener stays: record drop, word wall, cover fan, title. */
private val BeatMs = longArrayOf(1700L, 1600L, 2300L, 3200L)
private const val COVERS_BEAT = 2
private const val TITLE_BEAT = 3

/**
 * The cinematic open, in four beats. Tap skips forward.
 * The last two beats wait for [recap], so slow loading never shows a blank page.
 */
@OptIn(ExperimentalAnimationApi::class)
@Composable
internal fun StoryOpener(
    period: RecapPeriod,
    recap: Recap?,
    run: Int,
    onDone: () -> Unit,
    onClose: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    var beat by remember { mutableIntStateOf(0) }
    val ready = recap != null
    val gate = beat >= COVERS_BEAT && ready
    val done by rememberUpdatedState(onDone)
    val data by rememberUpdatedState(recap)

    LaunchedEffect(beat, gate) {
        if (beat >= COVERS_BEAT) {
            if (!gate) return@LaunchedEffect
            // Nothing to show off: go straight to the empty page.
            if (data?.isEmpty == true) {
                done()
                return@LaunchedEffect
            }
        }
        if (beat > 0) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        delay(BeatMs[beat])
        if (beat < TITLE_BEAT) beat++ else done()
    }

    val tap by rememberUpdatedState<() -> Unit> {
        if (beat < COVERS_BEAT) {
            beat++
        } else if (ready) {
            if (beat == COVERS_BEAT) beat = TITLE_BEAT else done()
        }
        Unit
    }

    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { tap() } }) {
        AnimatedContent(
            targetState = beat,
            transitionSpec = { EnterTransition.None togetherWith fadeOut(tween(1, delayMillis = WIPE_MS)) },
            label = "openerBeat",
        ) { b ->
            val reveal = transition.animateFloat(
                transitionSpec = { tween(WIPE_MS, easing = FastOutSlowInEasing) },
                label = "beatWipe",
            ) { if (it == EnterExitState.PreEnter) 0f else 1f }
            val onInk = b == 0 || b == COVERS_BEAT
            val palette = StoryPalettes.pick(onInk, run + b + 2)

            Box(
                Modifier.fillMaxSize()
                    .storyWipe(b, palette.pop1) { reveal.value }
                    .storyBackdrop(palette, onInk)
                    .paperGrain(onInk, b + 3)
            ) {
                when (b) {
                    0 -> DropBeat(period, palette)
                    1 -> WordWallBeat(period, palette)
                    COVERS_BEAT -> CoversBeat(recap, palette)
                    else -> TitleBeat(period, palette, run) { done() }
                }
            }
        }

        Box(
            Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 14.dp, end = 16.dp)
                .size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.38f))
                .clickable(onClick = onClose),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Close, "Close", tint = StoryColors.Cream, modifier = Modifier.size(20.dp)) }
    }
}

/* ---------- beat 1: the record drops ---------- */

@Composable
private fun DropBeat(period: RecapPeriod, palette: StoryPalette) {
    val loop = rememberInfiniteTransition(label = "drop")
    val pulse = loop.animateFloat(0f, 1f, infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "pulse")
    val spin = loop.animateFloat(0f, 360f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "spin")
    val drop = rememberReveal(100)
    val words = rememberReveal(550)

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val rings = listOf(palette.pop1, palette.pop2, palette.pop3)
            repeat(6) { i ->
                val f = (pulse.value + i / 6f) % 1f
                drawCircle(
                    rings[i % rings.size].copy(alpha = (1f - f) * 0.75f * drop.value.coerceIn(0f, 1f)),
                    radius = size.width * 0.30f + f * size.height * 0.55f,
                    style = Stroke((1f - f) * 16.dp.toPx() + 1f),
                )
            }
            repeat(8) { i ->
                val x = size.width * (0.10f + 0.80f * ((i * 0.37f) % 1f))
                val y = size.height * (if (i % 2 == 0) 0.14f + i * 0.015f else 0.64f + i * 0.012f)
                val s = 0.4f + 0.6f * abs(sin((pulse.value + i / 8f) * PI.toFloat() * 2f))
                sparkle(Offset(x, y), 11.dp.toPx() * s, if (i % 3 == 0) StoryColors.Cream else rings[i % rings.size])
            }
        }

        Box(
            Modifier.size(250.dp).graphicsLayer {
                val v = drop.value
                scaleX = 0.4f + 0.6f * v
                scaleY = 0.4f + 0.6f * v
                translationY = (1f - v) * -260.dp.toPx()
                alpha = v.coerceIn(0f, 1f)
            },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) { vinyl(center, size.minDimension * 0.5f, spin.value, palette.pop1) }
            LogoDoodle(StoryColors.Cream, Modifier.size(width = 34.dp, height = 46.dp))
        }

        Column(
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 28.dp, end = 28.dp, bottom = 72.dp)
                .pop(words, rise = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("CHORD REPLAY", fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp, color = palette.pop3)
            Spacer(Modifier.height(10.dp))
            Text(
                "Your ${period.noun},\non the record.",
                style = PosterStyle.copy(fontSize = 32.sp, lineHeight = 36.sp),
                color = StoryColors.Cream,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/* ---------- beat 2: wall of words ---------- */

@Composable
private fun WordWallBeat(period: RecapPeriod, palette: StoryPalette) {
    val slide = remember { Animatable(0f) }
    LaunchedEffect(Unit) { slide.animateTo(1f, tween(5000, easing = LinearEasing)) }
    val line = remember(period) { "YOUR ${period.word.uppercase()}  ✦  ".repeat(8) }

    Column(
        Modifier.fillMaxSize().graphicsLayer { rotationZ = -9f; scaleX = 1.3f; scaleY = 1.3f },
        verticalArrangement = Arrangement.SpaceEvenly,
    ) {
        repeat(10) { i ->
            val enter = rememberReveal(i * 45)
            val toLeft = i % 2 == 0
            val strip = when (i % 4) {
                0 -> StoryColors.Ink
                2 -> palette.pop1
                else -> Color.Transparent
            }
            val color = when (i % 4) {
                0 -> palette.top
                1 -> StoryColors.Ink
                2 -> Color.White
                else -> palette.pop1
            }
            Box(
                Modifier.fillMaxWidth()
                    .graphicsLayer { alpha = enter.value.coerceIn(0f, 1f) }
                    .background(strip)
            ) {
                Text(
                    line,
                    style = PosterStyle.copy(fontSize = 46.sp, lineHeight = 54.sp),
                    color = color,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.wrapContentWidth(Alignment.Start, unbounded = true).graphicsLayer {
                        val run = slide.value * 700.dp.toPx()
                        translationX = if (toLeft) -40.dp.toPx() - run else -760.dp.toPx() + run
                    },
                )
            }
        }
    }
}

/* ---------- beat 3: your covers fan in ---------- */

@Composable
private fun CoversBeat(recap: Recap?, palette: StoryPalette) {
    val songs = recap?.topSongs.orEmpty().take(5)

    Box(Modifier.fillMaxSize()) {
        StoryObjects(palette, onInk = true, slide = 1)

        if (recap == null) {
            Loading(palette, Modifier.align(Alignment.Center))
        } else Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp)) {
            Spacer(Modifier.height(80.dp))
            PosterHeading(listOf("YOU PRESSED", "PLAY."), hiLine = 1, onInk = true, maxSp = 54f)

            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                // Last first, so the top song lands in the middle, above the rest.
                for (i in songs.indices.reversed()) {
                    val slot = if (i % 2 == 0) i / 2 else -(i + 1) / 2
                    val p = rememberReveal(250 + i * 150)
                    Box(
                        Modifier.graphicsLayer {
                            val v = p.value
                            alpha = v.coerceIn(0f, 1f)
                            translationX = slot * 54.dp.toPx() * v
                            translationY = (1f - v) * 420.dp.toPx() + abs(slot) * 18.dp.toPx()
                            rotationZ = slot * 10f * v + (1f - v) * 30f
                            val s = 1f - abs(slot) * 0.09f
                            scaleX = s
                            scaleY = s
                        }
                            .shadow(18.dp, RoundedCornerShape(22.dp))
                            .background(StoryColors.Cream, RoundedCornerShape(22.dp))
                            .padding(5.dp)
                    ) { CoverImage(songs[i].thumb, 176.dp, RoundedCornerShape(18.dp)) }
                }
            }

            val caption = rememberReveal(1100)
            Text(
                "Here's what stayed with you.",
                style = PosterStyle.copy(fontSize = 22.sp),
                color = StoryColors.Cream,
                modifier = Modifier.align(Alignment.CenterHorizontally).pop(caption, rise = 24.dp),
            )
            Spacer(Modifier.height(56.dp))
        }
    }
}

@Composable
private fun Loading(palette: StoryPalette, modifier: Modifier) {
    val t = rememberInfiniteTransition(label = "loading")
        .animateFloat(0f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart), label = "wave")
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.size(width = 96.dp, height = 56.dp)) {
            val bar = size.width / 13f
            val colors = listOf(palette.pop1, palette.pop2, palette.pop3)
            repeat(7) { i ->
                val f = 0.25f + 0.75f * abs(sin((t.value + i * 0.14f) * PI.toFloat()))
                val h = size.height * f
                drawRoundRect(colors[i % 3], Offset(i * bar * 2f, (size.height - h) / 2f), Size(bar, h), CornerRadius(bar / 2f))
            }
        }
        Spacer(Modifier.height(18.dp))
        Text("Mixing your replay…", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = StoryColors.Cream)
    }
}

/* ---------- beat 4: title ---------- */

@Composable
private fun TitleBeat(period: RecapPeriod, palette: StoryPalette, run: Int, onStart: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val fill = remember { Animatable(0f) }
    LaunchedEffect(Unit) { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
    LaunchedEffect(Unit) { fill.animateTo(1f, tween(BeatMs[TITLE_BEAT].toInt(), easing = LinearEasing)) }
    val bottom = rememberReveal(650)

    Box(Modifier.fillMaxSize()) {
        // Same seed as this beat's palette, so the dots match the page.
        DecorLayer(onInk = false, kinds = listOf(Decor.Scribble, Decor.Dots), seed = run + TITLE_BEAT + 2)
        StoryObjects(palette, onInk = false, slide = 4)

        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp)) {
            Spacer(Modifier.height(88.dp))
            Text(
                "A LOOK BACK AT YOUR MUSIC",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.8.sp,
                color = StoryColors.Ink.copy(alpha = 0.75f),
            )
            Spacer(Modifier.height(24.dp))
            PosterHeading(
                listOf("YOUR", period.word.uppercase(), "IN SOUNDS."),
                hiLine = 1,
                onInk = false,
                maxSp = 70f,
            )
            Spacer(Modifier.height(24.dp))
            TapeLabel(
                text = when (period) {
                    RecapPeriod.Week -> "THE WEEKLY REPLAY"
                    RecapPeriod.Month -> "THE MONTHLY REPLAY"
                    RecapPeriod.Year -> "THE YEARLY REPLAY"
                },
                onInk = false,
                tilt = -2f,
                sp = 17f,
            )

            Spacer(Modifier.weight(1f))

            Column(Modifier.pop(bottom, rise = 28.dp)) {
                Text(
                    when (period) {
                        RecapPeriod.Week -> "Seven days of your soundtrack."
                        RecapPeriod.Month -> "A month full of music and memories."
                        RecapPeriod.Year -> "One year. Countless moments."
                    },
                    fontSize = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = StoryColors.Ink,
                )
                Spacer(Modifier.height(18.dp))
                Box(
                    Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(27.dp))
                        .background(StoryColors.Ink)
                        .drawBehind { drawRect(StoryColors.Coral, size = Size(size.width * fill.value, size.height)) }
                        .clickable(onClick = onStart),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Let's go", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = StoryColors.Cream)
                }
                Spacer(Modifier.height(24.dp))
            }
        }

        ConfettiBurst(listOf(palette.pop1, palette.pop2, palette.pop3, StoryColors.Ink), delayMs = 300, seed = run)
    }
}
