package com.example.chord.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.chord.data.home.HomeItem
import com.example.chord.data.home.HomeItemType
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.unit.em

/** Provide once near the app root. Rows then show a 3-dot menu with "More from artist". */
val LocalOnSearchArtist = androidx.compose.runtime.staticCompositionLocalOf<((String) -> Unit)?> { null }

private val Dim = Color.White.copy(alpha = 0.60f)

/** Extra item in a row's 3-dot menu. */
class RowAction(val label: String, val onClick: () -> Unit)

/** "Song • Artist • Album" or "Artist • Album" -> "Artist". */
fun artistOf(subtitle: String): String {
    val kinds = setOf("song", "video", "single", "album", "ep")
    val parts = subtitle.split(" • ", "•").map { it.trim() }.filter { it.isNotEmpty() }
    return (if (parts.size > 1 && parts.first().lowercase() in kinds) parts[1] else parts.firstOrNull()).orEmpty()
}

/**
 * One row for a song, album, playlist or artist. 3-dot menu shows only when
 * [onMoreFromArtist] is given.
 */
@Composable
fun MediaRow(
    item: HomeItem,
    active: Boolean,
    playing: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    art: Dp = com.example.chord.ui.theme.ChordDims.rowArt,
    onMoreFromArtist: ((String) -> Unit)? = LocalOnSearchArtist.current,
    extraActions: List<RowAction> = emptyList(),
    /** Small extra shown before the 3-dot menu, such as who added a Blend song. */
    trailing: (@Composable () -> Unit)? = null,
) {
    val addToPlaylist = com.example.chord.ui.library.LocalAddToPlaylist.current
    val round = item.type == HomeItemType.Artist
    val shape = if (round) CircleShape else RoundedCornerShape(6.dp)
    val canMenu = onMoreFromArtist != null && item.videoId != null
    // Which spot the song menu hangs from: 0 = closed, 1 = the 3-dot button, 2 = press and hold on the row (under the cover).
    var menuFrom by remember { mutableStateOf(0) }
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
            .pressScale(
                pressedScale = 0.98f,
                onLongClick = if (canMenu) ({ menuFrom = 2 }) else null,
                onClick = onClick,
            )
            .padding(vertical = com.example.chord.ui.theme.ChordDims.rowGapV),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            CoverImage(item.thumbnailUrl, art, shape)
            if (active) NowPlayingOverlay(playing, Modifier.size(art).clip(shape))
            if (canMenu && menuFrom == 2) RowSongMenu(
                item = item, anchorSize = art, onDismiss = { menuFrom = 0 }, onPlay = onClick,
                onAddToPlaylist = addToPlaylist, onOpenArtist = onMoreFromArtist!!, extras = extraActions,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ExplicitMark(com.example.chord.data.explicit.ExplicitStore.has(item.videoId))

                Text(
                    item.title,
                    fontSize = com.example.chord.ui.theme.ChordDims.rowTitle,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Medium,

                )
            }
            if (item.subtitle.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
//                ExplicitMark(com.example.chord.data.explicit.ExplicitStore.has(item.videoId))
                Text(
                    item.subtitle, color = Dim, fontSize = com.example.chord.ui.theme.ChordDims.rowSub, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
        if (canMenu) {
            Box {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).clickable { menuFrom = 1 },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.MoreVert, "More", tint = Dim, modifier = Modifier.size(22.dp)) }
                if (menuFrom == 1) RowSongMenu(
                    item = item, anchorSize = 40.dp, onDismiss = { menuFrom = 0 }, onPlay = onClick,
                    onAddToPlaylist = addToPlaylist, onOpenArtist = onMoreFromArtist!!, extras = extraActions,
                )
            }
        }
    }
}

/**
 * The song menu for a [HomeItem]. Same menu for the 3-dot button and for press and hold.
 * Put it inside the Box that holds the cover, and compose it only while the menu should be open.
 * Does nothing for items that are not songs.
 */
@Composable
fun RowSongMenu(
    item: HomeItem,
    anchorSize: Dp,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onAddToPlaylist: ((com.example.chord.data.model.Song) -> Unit)? = com.example.chord.ui.library.LocalAddToPlaylist.current,
    onOpenArtist: ((String) -> Unit)? = LocalOnSearchArtist.current,
    extras: List<RowAction> = emptyList(),
) {
    val id = item.videoId ?: return
    SongMenu(
        expanded = true,
        onDismiss = onDismiss,
        song = com.example.chord.data.model.Song(
            title = item.title,
            details = com.example.chord.data.history.HistoryStore.cleanArtist(item.subtitle),
            videoId = id,
            thumbnailUrl = item.thumbnailUrl,
        ),
        onPlay = onPlay,
        onAddToPlaylist = onAddToPlaylist,
        onOpenArtist = onOpenArtist,
        artist = artistOf(item.subtitle),
        extras = extras,
        anchorSize = anchorSize,
    )
}
