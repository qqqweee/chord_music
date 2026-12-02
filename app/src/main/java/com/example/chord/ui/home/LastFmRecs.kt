package com.example.chord.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.chord.data.home.FmKind
import com.example.chord.data.home.FmRec
import com.example.chord.data.home.HomeItem
import com.example.chord.data.home.HomeShelf
import com.example.chord.data.settings.AppSettings
import com.example.chord.ui.components.CoverArt
import com.example.chord.ui.components.pressScale
import com.example.chord.ui.theme.ChordType
import java.text.NumberFormat

private val FmGreen = Color(0xFF1DB87B)
private val CardBg = Color(0xFF17171A)
private const val PAGE = 6

private enum class FmTab(val label: String) {
    All("All Recommendations"), Artists("Artists"), Albums("Albums"), Tracks("Tracks")
}

/**
 * The Last.fm "All Recommendations" page, inside Home:
 *   a welcome note you can close, tabs (All / Artists / Albums / Tracks),
 *   big cover cards with listener counts and the green "you've scrobbled" note,
 *   and an X on every card. A card you remove stays gone, even after a refresh.
 */
@Composable
internal fun FmRecsSection(shelf: HomeShelf, onClick: (HomeItem) -> Unit) {
    val hidden = AppSettings.lastFmHidden
    val visible = remember(shelf.recs, hidden) { shelf.recs.filter { it.id !in hidden } }
    val removedCount = shelf.recs.size - visible.size
    var tab by remember { mutableStateOf(FmTab.All) }
    var shown by remember(tab) { mutableIntStateOf(PAGE) }

    val list = remember(visible, tab) {
        when (tab) {
            FmTab.All -> interleave(visible)
            FmTab.Artists -> visible.filter { it.kind == FmKind.Artist }
            FmTab.Albums -> visible.filter { it.kind == FmKind.Album }
            FmTab.Tracks -> visible.filter { it.kind == FmKind.Track }
        }
    }

    Column(Modifier.padding(top = 6.dp, bottom = 6.dp)) {
        if (!AppSettings.lastFmWelcomeClosed) Welcome()

        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = PageGutter),
            horizontalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            FmTab.values().forEach { t ->
                val on = t == tab
                Column(Modifier.pressScale(pressedScale = 0.96f, onClick = { tab = t })) {
                    Text(
                        t.label,
                        style = ChordType.CardTitle.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                        color = if (on) Color.White else Dim,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                    Box(Modifier.height(2.dp).fillMaxWidth().background(if (on) Color.White else Color.Transparent))
                }
            }
        }
        Spacer(Modifier.height(16.dp))

        if (list.isEmpty()) {
            Text(
                if (visible.isEmpty() && removedCount > 0) "You removed every card. Bring them back below."
                else "Nothing here yet. Play more and pull to refresh.",
                style = ChordType.CardSub, color = Dim,
                modifier = Modifier.padding(horizontal = PageGutter, vertical = 8.dp),
            )
        }

        list.take(shown).chunked(2).forEach { pair ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = PageGutter).padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                pair.forEach { rec ->
                    Box(Modifier.weight(1f)) {
                        FmCard(rec, onClick = { onClick(rec.item) }, onRemove = { AppSettings.hideLastFmRec(rec.id) })
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }

        Row(Modifier.padding(horizontal = PageGutter), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (list.size > shown) Pill("Show more") { shown += PAGE }
            if (removedCount > 0) Pill("Bring back $removedCount removed") { AppSettings.clearHiddenLastFmRecs() }
        }
    }
}

@Composable
private fun Welcome() {
    val name = AppSettings.lastFmUser.ifBlank { AppSettings.lastFmImportUser }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = PageGutter).padding(bottom = 14.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                if (name.isBlank()) "Welcome to Last.fm!" else "Welcome to Last.fm, $name!",
                style = ChordType.Section, color = Color.White,
            )
            Text(
                "Artists, albums and tracks picked from your listening, all in one place. The more you listen, the better they get.",
                style = ChordType.CardSub.copy(fontSize = 13.sp, lineHeight = 18.sp), color = Dim,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        Box(
            Modifier.padding(start = 10.dp).size(32.dp).clip(CircleShape)
                .pressScale(pressedScale = 0.9f, onClick = AppSettings::closeLastFmWelcome),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Close, "Close", tint = Dim, modifier = Modifier.size(20.dp)) }
    }
}

@Composable
private fun FmCard(rec: FmRec, onClick: () -> Unit, onRemove: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(CardBg)
            .border(1.dp, Color.White.copy(alpha = 0.08f), shape)
            .pressScale(pressedScale = 0.97f, onClick = onClick),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            CoverArt(rec.item.thumbnailUrl, 480, Modifier.matchParentSize())
            Box(
                Modifier.matchParentSize().drawBehind {
                    drawRect(Brush.verticalGradient(0.38f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.88f)))
                },
            )
            // round play mark, top left
            Box(
                Modifier.padding(10.dp).size(34.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.92f)),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.PlayArrow, null, tint = Color.Black, modifier = Modifier.size(22.dp)) }
            // remove, top right
            Box(
                Modifier.align(Alignment.TopEnd).padding(8.dp).size(30.dp).clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f))
                    .pressScale(pressedScale = 0.88f, onClick = onRemove),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Close, "Remove", tint = Color.White, modifier = Modifier.size(17.dp)) }

            Column(Modifier.align(Alignment.BottomStart).padding(start = 12.dp, end = 44.dp, bottom = 12.dp)) {
                Text(
                    rec.kind.name.uppercase(), style = ChordType.Eyebrow, color = Color.White.copy(alpha = 0.7f),
                )
                Text(
                    rec.title,
                    style = ChordType.CardTitle.copy(fontSize = 16.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold),
                    color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                if (rec.kind != FmKind.Artist && rec.artist.isNotBlank()) Text(
                    rec.artist, style = ChordType.CardSub, color = Color.White.copy(alpha = 0.78f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                countLine(rec)?.let {
                    Text(it, style = ChordType.CardSub, color = Color.White.copy(alpha = 0.78f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            // green "scrobble" mark, bottom right
            Canvas(Modifier.align(Alignment.BottomEnd).padding(10.dp).size(28.dp)) {
                drawCircle(FmGreen)
                drawCircle(Color.White, radius = size.minDimension * 0.30f, style = Stroke(width = size.minDimension * 0.09f))
                drawCircle(Color.White, radius = size.minDimension * 0.10f, center = Offset(size.width / 2f, size.height / 2f))
            }
        }
        rec.note?.let {
            Text(
                it, style = ChordType.CardSub.copy(fontSize = 12.sp, lineHeight = 16.sp), color = Dim,
                maxLines = 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun Pill(text: String, onClick: () -> Unit) {
    Text(
        text, style = ChordType.Label, color = Color.White,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.10f))
            .pressScale(pressedScale = 0.96f, onClick = onClick).padding(horizontal = 16.dp, vertical = 9.dp),
    )
}

private fun countLine(rec: FmRec): String? {
    val listeners = rec.listeners.takeIf { it > 0 }?.let { NumberFormat.getInstance().format(it) + " listeners" }
    val tracks = rec.tracks.takeIf { it > 0 }?.let { "$it tracks" }
    return listOfNotNull(tracks, listeners).joinToString(" · ").ifBlank { null }
}

/** Album, artist, track, album, artist, track ... so "All" is a real mix. */
private fun interleave(recs: List<FmRec>): List<FmRec> {
    val a = recs.filter { it.kind == FmKind.Album }
    val r = recs.filter { it.kind == FmKind.Artist }
    val t = recs.filter { it.kind == FmKind.Track }
    return buildList {
        for (i in 0 until maxOf(a.size, r.size, t.size)) {
            a.getOrNull(i)?.let(::add)
            r.getOrNull(i)?.let(::add)
            t.getOrNull(i)?.let(::add)
        }
    }
}
