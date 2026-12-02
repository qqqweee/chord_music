package com.example.chord.ui.blend

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.chord.data.blend.BlendMember
import com.example.chord.data.blend.BlendView
import com.example.chord.data.blend.StoryCard
import com.example.chord.data.blend.blendTier
import com.example.chord.data.profile.Avatars
import com.example.chord.ui.components.pressScale
import com.example.chord.ui.profile.Avatar
import com.example.chord.ui.theme.ChordType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val CARD_MS = 6500

/**
 * One bold colour world per page, like Spotify Blend / Wrapped:
 * a flat vivid background, dark ink text, and two loud shape colours.
 */
private class PageTheme(val bg: Color, val ink: Color, val shape1: Color, val shape2: Color) {
    val soft: Color get() = ink.copy(alpha = 0.72f)
}

private val CreamTheme = PageTheme(Color(0xFFF3F0DE), Color(0xFF14201B), Color(0xFF0E6B52), Color(0xFFFFB5D1))
private val LimeTheme = PageTheme(Color(0xFFD6F44F), Color(0xFF16180A), Color(0xFF7A5CFF), Color(0xFFFF7BAC))
private val PurpleTheme = PageTheme(Color(0xFFB7A6FF), Color(0xFF1B0F3F), Color(0xFFD6F44F), Color(0xFF2ED3A0))
private val TealTheme = PageTheme(Color(0xFF2ED3A0), Color(0xFF062B22), Color(0xFFFF8FC0), Color(0xFFD6F44F))
private val PinkTheme = PageTheme(Color(0xFFFFB5D1), Color(0xFF3A0B24), Color(0xFF7A5CFF), Color(0xFFD6F44F))
private val SunTheme = PageTheme(Color(0xFFFFB347), Color(0xFF2A1400), Color(0xFFFF5C8A), Color(0xFFF3F0DE))

private fun themeOf(card: StoryCard): PageTheme = when (card) {
    is StoryCard.Match -> CreamTheme
    is StoryCard.Together -> LimeTheme
    is StoryCard.Artist -> PurpleTheme
    is StoryCard.Genre -> TealTheme
    is StoryCard.Differ -> PinkTheme
    is StoryCard.Added -> SunTheme
}

/**
 * Full screen Blend story. Tap right for next, left for back, hold to pause.
 * Share sends a picture of the page you are looking at.
 */
@Composable
fun BlendStoryViewer(view: BlendView, onClose: () -> Unit) {
    val cards = view.stories
    if (cards.isEmpty()) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    BackHandler(onBack = onClose)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var index by remember(view.id) { mutableIntStateOf(0) }
    var paused by remember { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    val progress = remember { Animatable(0f) }
    val layers = remember { mutableMapOf<Int, GraphicsLayer>() }
    val last = cards.lastIndex
    // The Blend can refresh behind the story and end up with fewer cards.
    val page = index.coerceIn(0, last)
    val theme = themeOf(cards[page])

    fun go(to: Int) {
        if (to < 0) return
        if (to > last) {
            onClose()
            return
        }
        scope.launch { progress.snapTo(0f); index = to }
    }

    LaunchedEffect(page, paused, sharing) {
        if (paused || sharing) return@LaunchedEffect
        progress.animateTo(1f, tween(((1f - progress.value) * CARD_MS).toInt().coerceAtLeast(1), easing = LinearEasing))
        // The last page stays up until you close it.
        if (page < last) {
            progress.snapTo(0f)
            index = page + 1
        }
    }

    Box(
        Modifier.fillMaxSize().background(theme.bg).pointerInput(page, last) {
            detectTapGestures(onPress = { at ->
                val started = System.nanoTime()
                paused = true
                val released = tryAwaitRelease()
                paused = false
                if (released && System.nanoTime() - started < 250_000_000L) {
                    if (at.x < size.width * 0.3f) go(page - 1) else go(page + 1)
                }
            })
        },
    ) {
        AnimatedContent(
            targetState = page,
            transitionSpec = { (fadeIn(tween(320)) + scaleIn(tween(380), initialScale = 0.96f)) togetherWith fadeOut(tween(180)) },
            label = "blendStory",
        ) { i ->
            cards.getOrNull(i)?.let { card ->
                StoryPage(view, card, i, themeOf(card)) { layers[i] = it }
            }
        }

        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp).padding(top = 10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                cards.indices.forEach { i ->
                    Box(
                        Modifier.weight(1f).height(3.dp).clip(RoundedCornerShape(2.dp))
                            .background(theme.ink.copy(alpha = 0.18f))
                            .drawBehind {
                                val filled = when {
                                    i < page -> 1f
                                    i == page -> progress.value
                                    else -> 0f
                                }
                                drawRect(theme.ink, size = Size(size.width * filled, size.height))
                            },
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                CircleButton(Icons.Rounded.Share, "Share", theme) {
                    val layer = layers[page] ?: return@CircleButton
                    if (sharing) return@CircleButton
                    scope.launch {
                        sharing = true
                        sharePage(context, layer, view)
                        sharing = false
                    }
                }
                Spacer(Modifier.width(8.dp))
                CircleButton(Icons.Rounded.Close, "Close", theme, onClose)
            }
        }
    }
}

@Composable
private fun CircleButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, theme: PageTheme, onClick: () -> Unit) {
    Box(
        Modifier.size(36.dp).clip(CircleShape).background(theme.ink.copy(alpha = 0.12f))
            .pressScale(pressedScale = 0.9f, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = theme.ink, modifier = Modifier.size(20.dp)) }
}

/** The two colours of a Blend, taken from the first two avatars. */
fun blendColours(members: List<BlendMember>): Pair<Color, Color> {
    fun colourOf(i: Int, fallback: Long): Color =
        Color(members.getOrNull(i)?.let { Avatars.tint(it.avatar) } ?: fallback)
    return colourOf(0, Avatars.tints[0]) to colourOf(1, Avatars.tints[3])
}

/** Background shapes, a different arrangement for each page. Flat, loud, a little off the edges. */
@Composable
private fun Backdrop(t: PageTheme, variant: Int) {
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        when (variant % 3) {
            0 -> {
                // big ring cut by the top-left corner, pink wedge bottom-right
                drawCircle(t.shape1, radius = w * 0.62f, center = Offset(w * 0.02f, h * 0.05f), style = Stroke(width = w * 0.20f))
                drawCircle(t.shape2, radius = w * 0.55f, center = Offset(w * 1.02f, h * 0.98f))
            }
            1 -> {
                // two stacked discs bottom-left, a squiggle across the top
                drawCircle(t.shape1, radius = w * 0.50f, center = Offset(w * 0.05f, h * 1.00f))
                drawCircle(t.shape2, radius = w * 0.30f, center = Offset(w * 0.78f, h * 0.90f))
                squiggle(t.shape2, w, h * 0.13f, w * 0.045f)
            }
            else -> {
                // half disc top-right, ring bottom-left
                drawCircle(t.shape2, radius = w * 0.46f, center = Offset(w * 1.0f, h * 0.02f))
                drawCircle(t.shape1, radius = w * 0.40f, center = Offset(w * 0.0f, h * 0.96f), style = Stroke(width = w * 0.15f))
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.squiggle(color: Color, width: Float, y: Float, thick: Float) {
    val path = Path().apply {
        moveTo(-width * 0.05f, y)
        val step = width * 0.22f
        var x = -width * 0.05f
        var up = true
        while (x < width * 1.1f) {
            quadraticBezierTo(x + step / 2f, if (up) y - step * 0.55f else y + step * 0.55f, x + step, y)
            x += step
            up = !up
        }
    }
    drawPath(path, color, style = Stroke(width = thick, cap = StrokeCap.Round))
}

/** Background plus footer. The whole page records itself so Share can turn it into a picture. */
@Composable
private fun StoryPage(view: BlendView, card: StoryCard, index: Int, t: PageTheme, register: (GraphicsLayer) -> Unit) {
    val layer = rememberGraphicsLayer()
    SideEffect { register(layer) }

    Box(
        Modifier.fillMaxSize()
            .drawWithContent {
                layer.record { this@drawWithContent.drawContent() }
                drawLayer(layer)
            }
            .background(t.bg),
    ) {
        Backdrop(t, index)
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                .padding(start = 28.dp, end = 28.dp, top = 76.dp, bottom = 56.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            when (card) {
                is StoryCard.Match -> MatchPage(view, card, t)
                is StoryCard.Together -> TogetherPage(view, card, t)
                is StoryCard.Artist -> ArtistPage(view, card, t)
                is StoryCard.Genre -> GenrePage(view, card, t)
                is StoryCard.Differ -> DifferPage(view, card, t)
                is StoryCard.Added -> AddedPage(view, card, t)
            }
        }
        Footer(t)
    }
}

@Composable
private fun BoxScope.Footer(t: PageTheme) {
    Text(
        "Chord Blend",
        style = ChordType.Label,
        color = t.ink.copy(alpha = 0.55f),
        modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 22.dp),
    )
}

/* ------------------------------------------------------------------ pages */

/** Big, tight, heavy. Wrapped-style headline. */
private fun headline(size: Int = 32): TextStyle = ChordType.Display.copy(
    fontSize = size.sp, lineHeight = (size + 4).sp, fontWeight = FontWeight.ExtraBold,
    letterSpacing = (-1.2).sp, textAlign = TextAlign.Center,
)

/** Rotated ink sticker, like the "Taste Match 68%" stamp. */
@Composable
private fun Stamp(text: String, t: PageTheme, angle: Float = -5f) {
    Text(
        text.uppercase(), style = ChordType.Label.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = 1.2.sp), color = t.bg,
        modifier = Modifier.rotate(angle).clip(RoundedCornerShape(6.dp)).background(t.ink)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

/** "You + Asha", "Asha + Dev + Mo". */
private fun namesPlus(view: BlendView): String =
    view.members.sortedByDescending { it.me }.joinToString(" + ") { if (it.me) "You" else it.name }

@Composable
private fun MatchPage(view: BlendView, card: StoryCard.Match, t: PageTheme) {
    // Cream card: names, score, one big round picture, one short line. Same order as Spotify's Blend card.
    Text(namesPlus(view), style = headline(34), color = t.ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
    Spacer(Modifier.height(6.dp))
    Text("${card.score}% Taste Match", style = ChordType.Section.copy(fontWeight = FontWeight.SemiBold), color = t.ink)
    Spacer(Modifier.height(26.dp))
    Box(
        Modifier.size(248.dp).clip(CircleShape).background(t.shape1.copy(alpha = 0.92f)),
        contentAlignment = Alignment.Center,
    ) { AvatarStack(view.members, if (view.members.size <= 2) 112.dp else 72.dp) }
    Spacer(Modifier.height(26.dp))
    Text(blendTier(card.score), style = headline(26), color = t.ink)
    val note = when {
        card.early -> "Early match. It sharpens as you listen"
        card.change != null && card.change > 0 -> "Up ${card.change} since last week"
        card.change != null && card.change < 0 -> "Down ${-card.change} since last week"
        else -> null
    }
    note?.let { Caption(it, t) }
    Caption(basisText(view), t)
}

@Composable
private fun TogetherPage(view: BlendView, card: StoryCard.Together, t: PageTheme) {
    Cover(card.song.thumb, 248.dp, CircleShape, Modifier.border(6.dp, t.ink, CircleShape))
    Spacer(Modifier.height(26.dp))
    Text("The song that brings you together is", style = ChordType.Section.copy(textAlign = TextAlign.Center), color = t.soft)
    Spacer(Modifier.height(6.dp))
    Text("“${card.song.title}”", style = headline(34), color = t.ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
    Text(card.song.artist, style = ChordType.CardTitle.copy(fontSize = 16.sp), color = t.soft, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
    Spacer(Modifier.height(20.dp))
    People(view, card.song.by, "listen to it", t)
}

@Composable
private fun ArtistPage(view: BlendView, card: StoryCard.Artist, t: PageTheme) {
    Text("The artist that brings you together", style = headline(28), color = t.ink)
    Spacer(Modifier.height(28.dp))
    Cover(card.thumb, 236.dp, CircleShape, Modifier.border(6.dp, t.ink, CircleShape))
    Spacer(Modifier.height(24.dp))
    Text(card.name, style = headline(44).copy(lineHeight = 46.sp), color = t.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
    Spacer(Modifier.height(18.dp))
    People(view, card.members, "play them", t)
}

@Composable
private fun GenrePage(view: BlendView, card: StoryCard.Genre, t: PageTheme) {
    Text(
        if (card.members.size == view.members.size) "Your common ground" else "A genre in common",
        style = headline(26), color = t.ink,
    )
    Spacer(Modifier.height(26.dp))
    Text(
        card.name.uppercase(),
        style = headline(60).copy(lineHeight = 60.sp, letterSpacing = (-3).sp),
        color = t.ink, maxLines = 3,
    )
    Spacer(Modifier.height(24.dp))
    Stamp(if (card.members.size == view.members.size) "You all vibe" else "Some of you vibe", t)
    Spacer(Modifier.height(26.dp))
    People(view, card.members, "lean into it", t)
    // Only claim what the data covers.
    if (card.of < view.members.size) Caption("Genres are known for ${card.of} of ${view.members.size} people", t)
    Caption("Genre data from Last.fm", t)
}

@Composable
private fun DifferPage(view: BlendView, card: StoryCard.Differ, t: PageTheme) {
    Text("Where you go your own way", style = headline(28), color = t.ink)
    Spacer(Modifier.height(22.dp))
    // Eight people must still fit on one page.
    val art = if (card.items.size > 4) 40.dp else 56.dp
    val gap = if (card.items.size > 4) 4.dp else 6.dp
    card.items.forEach { item ->
        val member = view.members.getOrNull(item.member) ?: return@forEach
        Row(
            Modifier.fillMaxWidth().padding(vertical = gap).clip(RoundedCornerShape(20.dp))
                .background(Color.White.copy(alpha = 0.55f)).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Cover(item.thumb, art, CircleShape)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(item.artist, style = ChordType.CardTitle.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold), color = t.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull("Mostly ${shortName(member)}", item.genre).joinToString(" · "),
                    style = ChordType.CardSub, color = t.soft, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Avatar(member.avatar, 30.dp)
        }
    }
    if (card.items.any { it.genre != null }) Caption("Genre data from Last.fm", t)
}

@Composable
private fun AddedPage(view: BlendView, card: StoryCard.Added, t: PageTheme) {
    Text("Who brought what", style = headline(30), color = t.ink)
    Caption("${card.total} songs in today's Blend. Shared songs count for each person", t)
    Spacer(Modifier.height(22.dp))
    val most = card.items.maxOfOrNull { it.count }?.coerceAtLeast(1) ?: 1
    card.items.forEach { item ->
        val member = view.members.getOrNull(item.member) ?: return@forEach
        Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(member.avatar, 36.dp)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(shortName(member), style = ChordType.CardTitle.copy(fontWeight = FontWeight.Bold), color = t.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(
                    Modifier.padding(top = 5.dp).fillMaxWidth(item.count / most.toFloat()).height(10.dp)
                        .clip(RoundedCornerShape(5.dp)).background(t.ink),
                )
            }
            Text("${item.count}", style = ChordType.Section.copy(fontWeight = FontWeight.ExtraBold), color = t.ink)
        }
    }
}

/* ----------------------------------------------------------------- pieces */

@Composable
private fun Caption(text: String, t: PageTheme) {
    Text(
        text, style = ChordType.CardSub.copy(textAlign = TextAlign.Center, fontWeight = FontWeight.Medium), color = t.soft,
        modifier = Modifier.padding(top = 10.dp),
    )
}

@Composable
private fun People(view: BlendView, who: List<Int>, verb: String, t: PageTheme) {
    val members = who.mapNotNull { view.members.getOrNull(it) }
    AvatarStack(members, 44.dp)
    val everyone = who.size == view.members.size
    val line = when {
        everyone && who.size == 2 -> "You both $verb"
        everyone -> "All of you $verb"
        else -> "${namesOf(view, who)} $verb"
    }
    Caption(line, t)
}

/** Overlapping avatars, wrapped to two rows for big groups. */
@Composable
fun AvatarStack(members: List<BlendMember>, size: Dp, perRow: Int = 4) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        members.chunked(perRow).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(-(size / 5))) {
                row.forEach { Avatar(it.avatar, size) }
            }
        }
    }
}

/** Software bitmap, so the picture can be captured for sharing on every phone. */
@Composable
private fun Cover(url: String?, size: Dp, shape: androidx.compose.ui.graphics.Shape, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Box(modifier.size(size).clip(shape).background(Color.Black.copy(alpha = 0.10f)), contentAlignment = Alignment.Center) {
        Text("♪", fontSize = (size.value * 0.3f).sp, color = Color.Black.copy(alpha = 0.35f), fontWeight = FontWeight.Medium)
        if (url != null) {
            val request = remember(url) { ImageRequest.Builder(context).data(url).allowHardware(false).build() }
            AsyncImage(model = request, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

fun shortName(m: BlendMember): String = if (m.me) "you" else m.name

/** "You, Asha and Dev", "Asha and Dev". */
fun namesOf(view: BlendView, who: List<Int>): String {
    val names = who.mapNotNull { view.members.getOrNull(it) }
        .sortedByDescending { it.me }
        .map { if (it.me) "You" else it.name }
    return when (names.size) {
        0 -> ""
        1 -> names[0]
        else -> names.dropLast(1).joinToString(", ") + " and " + names.last()
    }
}

/** Says what the match was built from, so genres are never implied when there are none. */
fun basisText(view: BlendView): String = when (view.genresInScore) {
    "all" -> "Based on artists, songs and genres"
    "some" -> "Based on artists and songs, with genres where known"
    else -> "Based on artists and songs"
}

private suspend fun sharePage(ctx: Context, layer: GraphicsLayer, view: BlendView) {
    try {
        val bitmap: Bitmap = layer.toImageBitmap().asAndroidBitmap()
        val file = withContext(Dispatchers.IO) {
            val dir = File(ctx.cacheDir, "share").apply { mkdirs() }   // "share/" is already in share_paths.xml
            File(dir, "blend_story.png").also { f ->
                f.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, view.score?.let { "Our Chord Blend: $it% Taste Match" } ?: "Our Chord Blend")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(send, "Share your Blend").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Toast.makeText(ctx, "Could not share this page", Toast.LENGTH_SHORT).show()
    }
}
