package com.example.chord.ui.stats.story

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/* ---------- colour ---------- */

/**
 * One page colour set. [top] -> [bottom] is the page gradient, the three pops colour the objects.
 * Bright sets carry Ink / Coral text, electric sets carry Cream / Hot text.
 */
@Immutable
internal class StoryPalette(
    val top: Color,
    val bottom: Color,
    val pop1: Color,
    val pop2: Color,
    val pop3: Color,
)

internal object StoryPalettes {
    private val Bright = listOf(
        // sunshine
        StoryPalette(Color(0xFFFFE45C), Color(0xFFFFCB66), Color(0xFFF72585), Color(0xFF3A56FF), Color(0xFF00C2A8)),
        // lilac
        StoryPalette(Color(0xFFDCCBFF), Color(0xFFC4DDFF), Color(0xFFFF4D6D), Color(0xFF00C9A7), Color(0xFFFFC300)),
        // mint
        StoryPalette(Color(0xFFBBFF9C), Color(0xFF7FF3C3), Color(0xFF7048E8), Color(0xFFFF5CA8), Color(0xFFFF9500)),
        // bubblegum
        StoryPalette(Color(0xFFFFC4EC), Color(0xFFFFDCCB), Color(0xFF6A35FF), Color(0xFF00BFA6), Color(0xFFFF9F1C)),
        // aqua
        StoryPalette(Color(0xFF8DF7E6), Color(0xFFB8F0FF), Color(0xFFFF3D8B), Color(0xFF5B3DF5), Color(0xFFFFB300)),
        // lime
        StoryPalette(Color(0xFFE9FF5E), Color(0xFFBDFB7A), Color(0xFF7B2FFF), Color(0xFFFF3D9A), Color(0xFF00B3A4)),
        // sky
        StoryPalette(Color(0xFFBDE6FF), Color(0xFFD6F7FF), Color(0xFFFF5400), Color(0xFF8338EC), Color(0xFFFF006E)),
    )

    private val Electric = listOf(
        // ultraviolet
        StoryPalette(Color(0xFF22006B), Color(0xFF470C8C), Color(0xFFFF3DAE), Color(0xFF21E6C1), Color(0xFFFFD23F)),
        // emerald
        StoryPalette(Color(0xFF00241F), Color(0xFF003B32), Color(0xFFC6FF3D), Color(0xFFFF5DA2), Color(0xFF4DC4FF)),
        // magenta
        StoryPalette(Color(0xFF370034), Color(0xFF660047), Color(0xFFFF8A00), Color(0xFF8C5BFF), Color(0xFF2DE2E6)),
        // cobalt
        StoryPalette(Color(0xFF000F4F), Color(0xFF0A2481), Color(0xFFFF4FD8), Color(0xFF3DF5A0), Color(0xFFFFC53D)),
        // wine
        StoryPalette(Color(0xFF33001A), Color(0xFF6A0C2E), Color(0xFFFFB627), Color(0xFFB14DFF), Color(0xFF29E7CD)),
        // lagoon
        StoryPalette(Color(0xFF03142F), Color(0xFF063247), Color(0xFFFF6AD5), Color(0xFFB8FF5A), Color(0xFFFFA14A)),
        // night
        StoryPalette(Color(0xFF14083A), Color(0xFF33156B), Color(0xFF00E5FF), Color(0xFFFF477E), Color(0xFFE5FF4D)),
    )

    private var runs = Random.nextInt(Bright.size)

    /** A new starting point every time the story opens, so the colours rotate between visits. */
    fun nextRun(): Int = runs++

    fun pick(onInk: Boolean, tone: Int): StoryPalette {
        val list = if (onInk) Electric else Bright
        return list[tone.mod(list.size)]
    }
}

/** What the player tells a slide frame: which colour, and when to throw confetti. */
internal class StoryLook(val tone: Int, val burstDelayMs: Long? = null)

internal val LocalStoryLook = compositionLocalOf<StoryLook?> { null }

/** Page gradient with two slow moving glows. */
@Composable
internal fun Modifier.storyBackdrop(p: StoryPalette, onInk: Boolean): Modifier {
    val t = rememberInfiniteTransition(label = "backdrop")
        .animateFloat(0f, 1f, infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Reverse), label = "glow")
    return drawWithCache {
        val base = Brush.verticalGradient(listOf(p.top, p.bottom))
        val r = (size.maxDimension * 0.5f).coerceAtLeast(1f)
        // Electric pages glow in neon. Bright pages only get lighter, so dark text stays crisp.
        val c1 = if (onInk) p.pop1 else Color.White
        val c2 = if (onInk) p.pop2 else Color.White
        val a = if (onInk) 0.11f else 0.55f
        val g1 = Brush.radialGradient(listOf(c1.copy(alpha = a), c1.copy(alpha = 0f)), Offset.Zero, r)
        val g2 = Brush.radialGradient(listOf(c2.copy(alpha = a * 0.8f), c2.copy(alpha = 0f)), Offset.Zero, r)
        onDrawBehind {
            drawRect(base)
            val v = t.value
            translate(size.width * (0.05f + 0.6f * v), size.height * 0.10f) { drawCircle(g1, r, Offset.Zero) }
            translate(size.width * (0.95f - 0.6f * v), size.height * 0.88f) { drawCircle(g2, r, Offset.Zero) }
        }
    }
}

/* ---------- floating objects ---------- */

/** x and y are fractions of the page. All of these sit near the edges, away from the text. */
private class Floater(val x: Float, val y: Float, val size: Float, val phase: Float)

private val Sparkles = listOf(
    Floater(.93f, .21f, 11f, 0f), Floater(.80f, .135f, 6f, .35f), Floater(.05f, .47f, 8f, .6f),
    Floater(.96f, .66f, 7f, .15f), Floater(.07f, .80f, 10f, .8f),
)

/** Notes rise only on pages with room on the sides. */
private val Notes = listOf(
    Floater(.91f, .62f, 9f, 0f), Floater(.94f, .40f, 7f, .45f), Floater(.07f, .78f, 8f, .72f),
)

/**
 * Vinyl, glossy balls, stickers, rings, sparkles and rising notes.
 * [slide] is the frame's seed. Each page has its own layout, so objects sit in its empty space:
 * 0 intro, 1 artist reveal and cover fan, 2 top artists, 3 top tracks, 4 DNA and opener title,
 * 5 outro, anything else = empty page.
 */
@Composable
internal fun StoryObjects(palette: StoryPalette, onInk: Boolean, slide: Int) {
    val loop = rememberInfiniteTransition(label = "objects")
    val spin = loop.animateFloat(0f, 1f, infiniteRepeatable(tween(18000, easing = LinearEasing)), label = "spin")
    val bob = loop.animateFloat(0f, 1f, infiniteRepeatable(tween(4200, easing = LinearEasing)), label = "bob")
    val intro = rememberReveal(250)

    Canvas(Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val e = intro.value.coerceIn(0f, 1.15f)
        val turn = spin.value
        val wave = bob.value * 2f * PI.toFloat()
        val lift = sin(wave) * 7.dp.toPx()
        val sway = cos(wave) * 5.dp.toPx()
        val line = if (onInk) StoryColors.Cream else StoryColors.Ink

        when (slide) {
            // beside the big minute count
            0 -> vinyl(Offset(w, h * 0.53f + lift), w * 0.16f * e, turn * 1440f, palette.pop1)
            1 -> {
                glossyBall(Offset(w, h * 0.28f + lift), w * 0.08f * e, palette.pop2)
                ring(Offset(0f, h * 0.78f - lift), w * 0.12f * e, -24f + sway / 2f, palette.pop1)
                squiggle(Offset(w * 0.70f, h * 0.80f), w * 0.26f * e, 8.dp.toPx(), wave, palette.pop3)
            }
            // list pages: one object beside the heading, rows stay clean
            2 -> glossyBall(Offset(w, h * 0.27f + lift), w * 0.09f * e, palette.pop1)
            3 -> starburst(Offset(w, h * 0.27f + lift), w * 0.09f * e, turn * 720f, palette.pop1)
            // the open band in the lower half
            4 -> {
                vinyl(Offset(0f, h * 0.69f - lift), w * 0.16f * e, turn * 1440f, palette.pop1)
                squiggle(Offset(w * 0.36f, h * 0.69f), w * 0.28f * e, 9.dp.toPx(), wave, palette.pop3)
                ring(Offset(w * 0.97f, h * 0.67f + lift), w * 0.13f * e, 28f + sway / 2f, palette.pop2)
            }
            5 -> {
                vinyl(Offset(w * 0.99f, h * 0.52f + lift), w * 0.19f * e, turn * 1440f, palette.pop1)
                starburst(Offset(w * 0.10f, h * 0.69f - lift), w * 0.10f * e, -turn * 720f, palette.pop2)
            }
            else -> {
                glossyBall(Offset(w, h * 0.24f + lift), w * 0.10f * e, palette.pop2)
                ring(Offset(0f, h * 0.72f - lift), w * 0.15f * e, -24f + sway / 2f, palette.pop1)
            }
        }

        val listPage = slide == 2 || slide == 3
        Sparkles.take(if (listPage) 2 else Sparkles.size).forEachIndexed { i, s ->
            val twinkle = 0.55f + 0.45f * sin(wave + s.phase * 2f * PI.toFloat())
            val color = if (i % 2 == 0) line else palette.pop1
            sparkle(Offset(w * s.x, h * s.y), s.size.dp.toPx() * twinkle * e.coerceAtMost(1f), color)
        }

        if (slide == 0 || slide == 1 || slide == 5) {
            Notes.forEachIndexed { i, n ->
                val rise = (turn * 3f + n.phase) % 1f
                val alpha = sin(rise * PI.toFloat()).coerceIn(0f, 1f) * 0.85f * e.coerceAtMost(1f)
                val at = Offset(w * n.x + sin(wave + i) * 8.dp.toPx(), h * (n.y - 0.14f * rise))
                val color = if (i == 1) line else palette.pop2
                note(at, n.size.dp.toPx(), color.copy(alpha = alpha))
            }
        }
    }
}

internal fun DrawScope.sparkle(c: Offset, r: Float, color: Color) {
    val k = r * 0.12f
    val p = Path().apply {
        moveTo(c.x, c.y - r)
        cubicTo(c.x + k, c.y - k, c.x + k, c.y - k, c.x + r, c.y)
        cubicTo(c.x + k, c.y + k, c.x + k, c.y + k, c.x, c.y + r)
        cubicTo(c.x - k, c.y + k, c.x - k, c.y + k, c.x - r, c.y)
        cubicTo(c.x - k, c.y - k, c.x - k, c.y - k, c.x, c.y - r)
        close()
    }
    drawPath(p, color)
}

/** A spinning record with grooves, a moving sheen and a coloured label. */
internal fun DrawScope.vinyl(c: Offset, r: Float, angle: Float, label: Color) {
    if (r < 1f) return
    drawCircle(Color.Black.copy(alpha = 0.18f), r, c + Offset(0f, r * 0.08f))
    drawCircle(Color(0xFF111016), r, c)
    val groove = Stroke(1.dp.toPx())
    for (i in 0..5) drawCircle(Color.White.copy(alpha = 0.09f), r * (0.43f + 0.1f * i), c, style = groove)
    rotate(angle, pivot = c) {
        val band = r * 0.66f
        listOf(-28f, 152f).forEach { start ->
            drawArc(
                color = Color.White.copy(alpha = 0.10f),
                startAngle = start,
                sweepAngle = 46f,
                useCenter = false,
                topLeft = Offset(c.x - band, c.y - band),
                size = Size(band * 2f, band * 2f),
                style = Stroke(r * 0.56f),
            )
        }
        drawCircle(label, r * 0.34f, c)
        drawCircle(Color.White.copy(alpha = 0.75f), r * 0.045f, c + Offset(0f, -r * 0.23f))
    }
    drawCircle(StoryColors.Cream, r * 0.05f, c)
}

private fun DrawScope.starburst(c: Offset, r: Float, angle: Float, color: Color) {
    if (r < 1f) return
    val points = 28
    val p = Path()
    for (i in 0 until points) {
        val a = i / points.toFloat() * 2f * PI.toFloat()
        val rad = if (i % 2 == 0) r else r * 0.78f
        val x = c.x + cos(a) * rad
        val y = c.y + sin(a) * rad
        if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
    }
    p.close()
    rotate(angle, pivot = c) { drawPath(p, color) }
    drawCircle(Color.White.copy(alpha = 0.45f), r * 0.46f, c, style = Stroke(2.dp.toPx()))
    sparkle(c, r * 0.30f, Color.White)
}

private fun DrawScope.glossyBall(c: Offset, r: Float, color: Color) {
    if (r < 1f) return
    drawCircle(
        Brush.radialGradient(
            listOf(lerp(color, Color.White, 0.75f), color, lerp(color, Color.Black, 0.35f)),
            center = c + Offset(-r * 0.35f, -r * 0.40f),
            radius = r * 1.65f,
        ),
        r, c,
    )
    drawCircle(Color.White.copy(alpha = 0.8f), r * 0.10f, c + Offset(-r * 0.38f, -r * 0.42f))
}

/** A tilted, fat ring with a thin highlight. */
private fun DrawScope.ring(c: Offset, r: Float, angle: Float, color: Color) {
    if (r < 1f) return
    rotate(angle, pivot = c) {
        val topLeft = Offset(c.x - r, c.y - r * 0.56f)
        val box = Size(r * 2f, r * 1.12f)
        drawOval(color, topLeft, box, style = Stroke(r * 0.26f))
        drawOval(Color.White.copy(alpha = 0.55f), topLeft + Offset(0f, -r * 0.06f), box, style = Stroke(r * 0.035f))
    }
}

private fun DrawScope.squiggle(start: Offset, length: Float, amp: Float, phase: Float, color: Color) {
    if (length < 1f) return
    val p = Path()
    val steps = 48
    for (i in 0..steps) {
        val f = i / steps.toFloat()
        val x = start.x + length * f
        val y = start.y + amp * sin(f * 5f * PI.toFloat() + phase)
        if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
    }
    drawPath(p, color, style = Stroke(5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.note(at: Offset, s: Float, color: Color) {
    rotate(-18f, pivot = at) { drawOval(color, at + Offset(-s * 0.65f, -s * 0.45f), Size(s * 1.3f, s * 0.9f)) }
    val stemTop = at + Offset(s * 0.52f, -s * 2.4f)
    drawLine(color, at + Offset(s * 0.52f, -s * 0.1f), stemTop, strokeWidth = s * 0.24f, cap = StrokeCap.Round)
    val flag = Path().apply {
        moveTo(stemTop.x, stemTop.y)
        cubicTo(stemTop.x + s * 0.2f, stemTop.y + s * 0.7f, stemTop.x + s * 1.2f, stemTop.y + s * 0.6f, stemTop.x + s * 0.9f, stemTop.y + s * 1.5f)
    }
    drawPath(flag, color, style = Stroke(s * 0.24f, cap = StrokeCap.Round))
}

/* ---------- confetti ---------- */

private class Bit(val vx: Float, val vy: Float, val w: Float, val h: Float, val spin: Float, val flip: Float, val color: Int)

private const val CONFETTI_MS = 2600

/** One burst of paper confetti, [delayMs] after it appears. Draws nothing before and after. */
@Composable
internal fun ConfettiBurst(colors: List<Color>, delayMs: Long, seed: Int = 7) {
    val t = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(delayMs)
        t.animateTo(1f, tween(CONFETTI_MS, easing = LinearEasing))
    }
    val bits = remember(seed) {
        val r = Random(seed)
        List(90) {
            Bit(
                vx = (r.nextFloat() - 0.5f) * 1.3f,
                vy = r.nextFloat() * 0.55f - 0.33f,
                w = 5f + r.nextFloat() * 6f,
                h = 8f + r.nextFloat() * 10f,
                spin = (r.nextFloat() - 0.5f) * 720f,
                flip = 4f + r.nextFloat() * 8f,
                color = r.nextInt(1000),
            )
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        val v = t.value
        if (v <= 0f || v >= 1f) return@Canvas
        val sec = v * CONFETTI_MS / 1000f
        val travel = 1f - exp(-3.2f * sec)
        val alpha = ((1f - v) * 2.5f).coerceIn(0f, 1f)
        bits.forEach { b ->
            val x = size.width * (0.5f + b.vx * travel)
            val y = size.height * (0.32f + b.vy * travel + 0.11f * sec * sec)
            val bw = b.w.dp.toPx()
            val bh = (b.h.dp.toPx() * abs(cos(sec * b.flip))).coerceAtLeast(1f)
            rotate(b.spin * sec, pivot = Offset(x, y)) {
                drawRoundRect(
                    colors[b.color % colors.size].copy(alpha = alpha),
                    Offset(x - bw / 2f, y - bh / 2f),
                    Size(bw, bh),
                    CornerRadius(2.dp.toPx()),
                )
            }
        }
    }
}

/* ---------- page transitions ---------- */

internal const val WIPE_MS = 620

/**
 * Reveals a page as [progress] goes 0 -> 1, with a coloured leading edge.
 * Styles rotate: 0 = iris from the corner, 1 = slanted sweep, 2 = rising columns.
 */
internal fun Modifier.storyWipe(style: Int, edge: Color, progress: () -> Float): Modifier = drawWithCache {
    val clip = Path()
    val columns = 5
    onDrawWithContent {
        val p = progress().coerceIn(0f, 1f)
        if (p >= 1f) {
            drawContent()
            return@onDrawWithContent
        }
        val w = size.width
        val h = size.height
        val kind = style.mod(3)
        val origin = Offset(w * 0.86f, h * 0.84f)
        val radius = p * hypot(w, h)
        val slant = h * 0.35f
        val lead = p * (w + slant)
        fun columnTop(i: Int) = h * (1f - (p * 1.6f - i * 0.15f).coerceIn(0f, 1f))

        clip.reset()
        when (kind) {
            0 -> clip.addOval(Rect(origin, radius))
            1 -> {
                clip.moveTo(-slant, 0f)
                clip.lineTo(lead, 0f)
                clip.lineTo(lead - slant, h)
                clip.lineTo(-slant, h)
                clip.close()
            }
            else -> {
                for (i in 0 until columns) {
                    clip.addRect(Rect(i * w / columns, columnTop(i), (i + 1) * w / columns + 1f, h))
                }
            }
        }
        clipPath(clip) { this@onDrawWithContent.drawContent() }

        val thick = 14.dp.toPx() * (1f - p)
        if (p > 0f && thick > 0.5f) {
            when (kind) {
                0 -> drawCircle(edge, radius, origin, style = Stroke(thick))
                1 -> drawLine(edge, Offset(lead, 0f), Offset(lead - slant, h), strokeWidth = thick)
                else -> {
                    for (i in 0 until columns) {
                        val top = columnTop(i)
                        if (top < h) drawRect(edge, Offset(i * w / columns, top), Size(w / columns + 1f, thick))
                    }
                }
            }
        }
    }
}
