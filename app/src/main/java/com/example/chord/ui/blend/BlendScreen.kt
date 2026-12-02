package com.example.chord.ui.blend

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.chord.data.blend.BlendApi
import com.example.chord.data.blend.BlendMember
import com.example.chord.data.blend.BlendStore
import com.example.chord.data.blend.BlendView
import com.example.chord.data.blend.blendTier
import com.example.chord.data.home.HomeItem
import com.example.chord.data.home.HomeItemType
import com.example.chord.data.model.Song
import com.example.chord.data.profile.ProfileStore
import com.example.chord.ui.AppOverlays
import com.example.chord.ui.components.ChordDialog
import com.example.chord.ui.components.ChordTextField
import com.example.chord.ui.components.MediaRow
import com.example.chord.ui.components.pressScale
import com.example.chord.ui.profile.Avatar
import com.example.chord.ui.theme.ChordTheme
import com.example.chord.ui.theme.ChordType
import kotlinx.coroutines.launch

private val Danger = Color(0xFFFF8A80)
private val Card = RoundedCornerShape(22.dp)

/** Draws the full screen story when one is open. Placed above the whole app. */
@Composable
fun BlendStoryOverlay() {
    val id = AppOverlays.storyBlendId ?: return
    val state by BlendStore.state.collectAsState()
    val view = state.views[id]
    if (view == null) {
        LaunchedEffect(id) { AppOverlays.storyBlendId = null }
        return
    }
    BlendStoryViewer(view) { AppOverlays.storyBlendId = null }
}

/**
 * The Blend tab: your Blends, and one page per Blend with its match, genres, people and songs.
 */
@Composable
fun BlendScreen(
    nowPlayingId: String?,
    isPlaying: Boolean,
    onPlayQueue: (List<Song>, Int) -> Unit,
    backEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by BlendStore.state.collectAsState()
    val hasProfile = ProfileStore.isSet

    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    var showJoin by remember { mutableStateOf(false) }
    var joinText by remember { mutableStateOf("") }
    var joining by remember { mutableStateOf(false) }
    var joinError by remember { mutableStateOf<String?>(null) }
    var confirmLeave by remember { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf<Pair<String, BlendMember>?>(null) }

    // Closes the page by itself if you leave the Blend or it ends.
    val open = openId?.takeIf { id -> state.entries.any { it.id == id } }
    BackHandler(enabled = backEnabled && open != null) { openId = null }

    // A tapped invite link lands here. Wait until the profile exists, then ask to join.
    val pending = AppOverlays.pendingJoin
    LaunchedEffect(pending, hasProfile) {
        if (pending != null && hasProfile) {
            joinText = pending
            joinError = null
            showJoin = true
            AppOverlays.pendingJoin = null
        }
    }
    LaunchedEffect(hasProfile) { if (hasProfile) BlendStore.openTab(context) }

    val startBlend: () -> Unit = {
        if (!creating) scope.launch {
            creating = true
            message = null
            BlendStore.create(context)
                .onSuccess { openId = it }
                .onFailure { message = it.message ?: "Could not start a Blend" }
            creating = false
        }
    }
    val askJoin: () -> Unit = {
        joinText = ""
        joinError = null
        showJoin = true
    }

    Column(modifier.fillMaxSize().background(ChordTheme.bg).statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (open != null) {
                Box(
                    Modifier.size(42.dp).clip(CircleShape).background(ChordTheme.surface)
                        .pressScale(pressedScale = 0.9f, onClick = { openId = null }),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = ChordTheme.text) }
                Spacer(Modifier.width(14.dp))
            }
            Text("Blend", style = ChordType.Display, color = ChordTheme.text, modifier = Modifier.weight(1f))
            if (hasProfile) Box(Modifier.pressScale(pressedScale = 0.92f, onClick = { AppOverlays.showProfile = true })) {
                Avatar(ProfileStore.avatar, 40.dp)
            }
        }

        if (!hasProfile) {
            ProfileSetup()
        } else {
            // A fresh scroll position per page, so a Blend always opens at its top.
            val listState = remember(open) { LazyListState() }
            // 200dp keeps the last rows clear of the mini player and the nav bar.
            LazyColumn(
                Modifier.fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 200.dp),
            ) {
                state.notice?.let { notice ->
                    item(key = "notice") {
                        Row(
                            Modifier.fillMaxWidth().padding(bottom = 12.dp).clip(RoundedCornerShape(16.dp))
                                .background(ChordTheme.surface).padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(notice, style = ChordType.CardSub, color = ChordTheme.text, modifier = Modifier.weight(1f))
                            TextLink("OK") { BlendStore.clearNotice() }
                        }
                    }
                }
                message?.let { text ->
                    item(key = "message") {
                        Text(text, style = ChordType.CardSub, color = Danger, modifier = Modifier.padding(bottom = 12.dp))
                    }
                }

                if (open == null) {
                    if (state.entries.isEmpty()) {
                        item(key = "empty") { EmptyHero(creating, startBlend, askJoin) }
                    } else {
                        item(key = "actions") {
                            Row(Modifier.padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Pill(if (creating) "Creating…" else "New Blend", filled = true, onClick = startBlend)
                                Pill("Join with code", onClick = askJoin)
                            }
                        }
                        items(state.entries, key = { it.id }) { entry ->
                            BlendCard(
                                view = state.views[entry.id],
                                busy = entry.id in state.busy,
                                error = state.errors[entry.id],
                                onOpen = { message = null; openId = entry.id },
                                onPlay = { view -> onPlayQueue(view.queue(), 0) },
                            )
                        }
                    }
                } else {
                    val view = state.views[open]
                    val busy = open in state.busy
                    val error = state.errors[open]
                    if (view == null) {
                        item(key = "loading") {
                            Column(Modifier.fillMaxWidth().padding(top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    if (busy) "Loading your Blend…" else error ?: "Not loaded yet",
                                    style = ChordType.CardTitle, color = ChordTheme.textDim,
                                )
                                Spacer(Modifier.height(16.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Pill("Try again", filled = true) { scope.launch { BlendStore.syncOne(context, open) } }
                                    Pill("Invite") { invite(context, open) }
                                    Pill("Leave") { confirmLeave = open }
                                }
                            }
                        }
                    } else {
                        blendPage(
                            view = view,
                            busy = busy,
                            error = error,
                            nowPlayingId = nowPlayingId,
                            isPlaying = isPlaying,
                            onPlayQueue = onPlayQueue,
                            onStory = { AppOverlays.storyBlendId = view.id },
                            onInvite = { invite(context, view.id) },
                            onRefresh = { scope.launch { BlendStore.syncOne(context, view.id) } },
                            onRemove = { removing = view.id to it },
                            onLock = { closed ->
                                scope.launch {
                                    message = null
                                    BlendStore.setLocked(context, view.id, closed).onFailure { message = it.message }
                                }
                            },
                            onLeave = { confirmLeave = view.id },
                            onSource = { openLink(context, "https://www.last.fm") },
                        )
                    }
                }
            }
        }
    }

    if (showJoin) {
        ChordDialog(
            title = "Join a Blend",
            onDismiss = { if (!joining) showJoin = false },
            confirm = if (joining) "Joining…" else "Join",
            confirmEnabled = !joining && joinText.isNotBlank(),
            onConfirm = {
                scope.launch {
                    joining = true
                    joinError = null
                    message = null
                    BlendStore.join(context, joinText)
                        .onSuccess { openId = it; showJoin = false }
                        .onFailure { joinError = it.message ?: "Could not join" }
                    joining = false
                }
            },
            body = "Type the code or paste the invite.",
        ) {
            ChordTextField(joinText, { joinText = it }, "Code or link")
            joinError?.let {
                Text(it, style = ChordType.CardSub, color = Danger, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }

    confirmLeave?.let { id ->
        ChordDialog(
            title = "Leave this Blend?",
            body = "Its playlist is removed from this phone. Your friends keep the Blend.",
            confirm = "Leave",
            danger = true,
            onDismiss = { confirmLeave = null },
            onConfirm = {
                confirmLeave = null
                scope.launch {
                    message = null
                    BlendStore.leave(context, id).onFailure { message = it.message ?: "Could not leave" }
                }
            },
        )
    }

    removing?.let { (id, member) ->
        ChordDialog(
            title = "Remove ${member.name}?",
            body = "Their songs leave the Blend and they cannot join it again.",
            confirm = "Remove",
            danger = true,
            onDismiss = { removing = null },
            onConfirm = {
                removing = null
                scope.launch {
                    message = null
                    BlendStore.removeMember(context, id, member.ref).onFailure { message = it.message }
                }
            },
        )
    }
}

/* ------------------------------------------------------------------- list */

@Composable
private fun ProfileSetup() {
    Column(
        Modifier.fillMaxSize().padding(start = 28.dp, end = 28.dp, bottom = 160.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Avatar(ProfileStore.avatar, 96.dp)
        Spacer(Modifier.height(18.dp))
        Text("Pick your name and avatar", style = ChordType.Section, color = ChordTheme.text)
        Text(
            "Friends see them in your Blend.", style = ChordType.CardSub, color = ChordTheme.textDim,
            modifier = Modifier.padding(top = 4.dp, bottom = 20.dp),
        )
        Pill("Set up profile", filled = true) { AppOverlays.showProfile = true }
    }
}

@Composable
private fun EmptyHero(creating: Boolean, onStart: () -> Unit, onJoin: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(Card)
            .background(Brush.linearGradient(listOf(Color(0xFF3B2F7A), Color(0xFF14121F), Color(0xFF6E2350))))
            .padding(horizontal = 24.dp, vertical = 34.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy((-16).dp)) {
            Avatar(ProfileStore.avatar, 76.dp)
            Box(
                Modifier.size(76.dp).clip(CircleShape).background(Color(0xFF2A2738)),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.PersonAdd, null, tint = ChordTheme.text, modifier = Modifier.size(28.dp)) }
        }
        Spacer(Modifier.height(20.dp))
        Text("Blend your taste", style = ChordType.Hero, color = ChordTheme.text)
        Text(
            "One playlist from what you and up to 7 friends actually play. It changes every day, " +
                    "shows your Taste Match and tells the story behind it.",
            style = ChordType.CardSub.copy(textAlign = TextAlign.Center), color = ChordTheme.textDim,
            modifier = Modifier.padding(top = 8.dp, bottom = 22.dp),
        )
        Pill(if (creating) "Creating…" else "Start a Blend", filled = true, onClick = onStart)
        Spacer(Modifier.height(10.dp))
        Pill("Join with code", onClick = onJoin)
    }
}

@Composable
private fun BlendCard(
    view: BlendView?,
    busy: Boolean,
    error: String?,
    onOpen: () -> Unit,
    onPlay: (BlendView) -> Unit,
) {
    val (first, second) = blendColours(view?.members.orEmpty())
    Column(
        Modifier.fillMaxWidth().padding(bottom = 12.dp).clip(Card)
            .background(Brush.linearGradient(listOf(first.copy(alpha = 0.42f), ChordTheme.surface, second.copy(alpha = 0.30f))))
            .pressScale(pressedScale = 0.98f, onClick = onOpen)
            .padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy((-12).dp), modifier = Modifier.weight(1f)) {
                val shown = view?.members.orEmpty().take(5)
                shown.forEach { Avatar(it.avatar, 44.dp) }
                if (shown.isEmpty()) Avatar(ProfileStore.avatar, 44.dp)
            }
            Text(
                view?.score?.let { "$it%" } ?: "--",
                style = ChordType.Display.copy(fontSize = 34.sp, lineHeight = 38.sp), color = ChordTheme.text,
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    view?.let { namesOf(it, it.members.indices.toList()) } ?: "New Blend",
                    style = ChordType.Section.copy(fontSize = 17.sp), color = ChordTheme.text,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    error ?: when {
                        busy -> "Updating…"
                        view == null -> "Not loaded yet"
                        view.members.size < 2 -> "Waiting for a friend"
                        else -> "${blendTier(view.score)} · ${view.songs.size} songs"
                    },
                    style = ChordType.CardSub, color = if (error != null) Danger else ChordTheme.textDim,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (view != null && view.songs.isNotEmpty()) {
                Box(
                    Modifier.size(42.dp).clip(CircleShape).background(ChordTheme.accent)
                        .pressScale(pressedScale = 0.9f, onClick = { onPlay(view) }),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.PlayArrow, "Play", tint = ChordTheme.onAccent) }
            }
        }
    }
}

/* ------------------------------------------------------------------- page */

@OptIn(ExperimentalLayoutApi::class)
private fun LazyListScope.blendPage(
    view: BlendView,
    busy: Boolean,
    error: String?,
    nowPlayingId: String?,
    isPlaying: Boolean,
    onPlayQueue: (List<Song>, Int) -> Unit,
    onStory: () -> Unit,
    onInvite: () -> Unit,
    onRefresh: () -> Unit,
    onRemove: (BlendMember) -> Unit,
    onLock: (Boolean) -> Unit,
    onLeave: () -> Unit,
    onSource: () -> Unit,
) {
    val me = view.members.firstOrNull { it.me }
    val iOwn = me?.owner == true
    val full = view.members.size >= view.maxMembers

    item(key = "hero") {
        val (first, second) = blendColours(view.members)
        Column(
            Modifier.fillMaxWidth().clip(Card)
                .background(Brush.verticalGradient(listOf(first.copy(alpha = 0.55f), ChordTheme.surface, second.copy(alpha = 0.28f))))
                .padding(horizontal = 18.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AvatarStack(view.members, if (view.members.size <= 2) 84.dp else 58.dp)
            Spacer(Modifier.height(14.dp))
            Text(
                namesOf(view, view.members.indices.toList()),
                style = ChordType.Section.copy(textAlign = TextAlign.Center), color = ChordTheme.text,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            if (view.score != null) {
                Text(
                    "${view.score}%",
                    style = ChordType.Display.copy(fontSize = 64.sp, lineHeight = 70.sp, letterSpacing = (-3).sp),
                    color = ChordTheme.text, modifier = Modifier.padding(top = 8.dp),
                )
                Text("Taste Match · ${blendTier(view.score)}", style = ChordType.CardTitle, color = ChordTheme.text)
                val change = view.change
                val detail = when {
                    view.early -> "Early match. It sharpens as you listen"
                    change != null && change != 0 -> "${if (change > 0) "Up" else "Down"} ${kotlin.math.abs(change)} since last week"
                    else -> null
                }
                detail?.let { Note(it) }
                Note(basisText(view))
            } else {
                Note(
                    if (view.members.size < 2) "Waiting for a friend. Send them the invite."
                    else "Your Taste Match appears once two people have played enough music.",
                )
            }
        }
    }

    item(key = "buttons") {
        Column(Modifier.padding(top = 14.dp)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (view.songs.isNotEmpty()) {
                    Pill("Play", filled = true, icon = Icons.Rounded.PlayArrow) { onPlayQueue(view.queue(), 0) }
                    Pill("Shuffle", icon = Icons.Rounded.Shuffle) { onPlayQueue(view.queue().shuffled(), 0) }
                }
                if (view.stories.isNotEmpty()) Pill("Story", icon = Icons.Rounded.AutoAwesome, onClick = onStory)
                if (!full && !view.locked) {
                    Pill("Invite", filled = view.members.size < 2, icon = Icons.Rounded.PersonAdd, onClick = onInvite)
                }
                Pill(if (busy) "Updating…" else "Refresh") { if (!busy) onRefresh() }
            }
            error?.let { Text(it, style = ChordType.CardSub, color = Danger, modifier = Modifier.padding(top = 10.dp)) }
        }
    }

    item(key = "footer") {
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                "Code : ${view.id}",
                style = ChordType.CardTitle.copy(
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                ),
                color = ChordTheme.text,
            )
            TextLink("Leave Blend", Danger, onLeave)
        }
    }

    // Genres: shown only when the server has real data to show.
    val genres = view.genres
    if (genres.status != "off" && view.members.any { it.songs > 0 }) {
        item(key = "genres") {
            Column {
                Heading("Genres")
                if (genres.members.isEmpty()) {
                    Text(
                        "Not enough genre data yet. Refresh later.",
                        style = ChordType.CardSub, color = ChordTheme.textDim,
                    )
                } else {
                    if (genres.shared.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(bottom = 8.dp),
                        ) {
                            genres.shared.forEach { g ->
                                Chip("${g.name} · ${g.members.size} of ${genres.members.size}")
                            }
                        }
                    } else if (genres.members.size > 1) {
                        Text("No genre in common yet", style = ChordType.CardTitle, color = ChordTheme.text)
                    }
                    genres.members.forEach { g ->
                        val member = view.members.getOrNull(g.member) ?: return@forEach
                        Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Avatar(member.avatar, 24.dp)
                            Text(
                                g.top.joinToString(" · ") { it.name },
                                style = ChordType.CardSub, color = ChordTheme.textDim,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 10.dp),
                            )
                        }
                    }
                    val withMusic = view.members.count { it.songs > 0 }
                    if (genres.members.size < withMusic) {
                        Note("Genres are known for ${genres.members.size} of $withMusic people so far")
                    }
                    TextLink("Genre data from Last.fm", onClick = onSource)
                }
            }
        }
    }

    if (view.sharedArtists.isNotEmpty()) {
        item(key = "artists") {
            Column {
                Heading("Artists in common")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) { view.sharedArtists.forEach { Chip(it) } }
            }
        }
    }

    // With three or more people, show who matches whom.
    if (view.members.size > 2 && view.pairs.isNotEmpty()) {
        item(key = "pairs") {
            Column {
                Heading("Matches")
                view.pairs.sortedByDescending { it.score }.forEach { pair ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            namesOf(view, listOf(pair.a, pair.b)) + if (pair.early) " · early" else "",
                            style = ChordType.CardTitle, color = ChordTheme.text, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                        )
                        Text("${pair.score}%", style = ChordType.CardTitle, color = ChordTheme.text)
                    }
                }
            }
        }
    }

    item(key = "peopleHeading") { Heading("People · ${view.members.size} of ${view.maxMembers}") }
    items(view.members.size, key = { "member-" + view.members[it].ref.ifBlank { it.toString() } }) { i ->
        val member = view.members[i]
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(member.avatar, 40.dp)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(
                    if (member.me) "${member.name} (you)" else member.name,
                    style = ChordType.CardTitle, color = ChordTheme.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    listOfNotNull(
                        if (member.owner) "Owner" else null,
                        if (member.songs > 0) "${member.songs} songs shared" else "Waiting for their music",
                    ).joinToString(" · "),
                    style = ChordType.CardSub, color = ChordTheme.textDim,
                )
            }
            if (iOwn && !member.me && member.ref.isNotBlank()) TextLink("Remove") { onRemove(member) }
        }
    }
    if (iOwn) {
        item(key = "lock") {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (view.locked) "Closed to new people" else "Anyone with the code can join",
                    style = ChordType.CardSub, color = ChordTheme.textDim, modifier = Modifier.weight(1f),
                )
                TextLink(if (view.locked) "Open" else "Close") { onLock(!view.locked) }
            }
        }
    }

    item(key = "songsHeading") {
        Column {
            Heading("Today's Blend")
            Text(
                if (view.songs.isEmpty()) "No songs yet. Play some music, then tap Refresh."
                else "Every song comes from someone's listening. The pictures show whose.",
                style = ChordType.CardSub, color = ChordTheme.textDim, modifier = Modifier.padding(bottom = 6.dp),
            )
        }
    }
    itemsIndexed(view.songs, key = { _, s -> "song-" + s.id }) { index, s ->
        MediaRow(
            item = HomeItem(s.title, s.artist, s.thumb, s.id, null, HomeItemType.Song),
            active = s.id == nowPlayingId,
            playing = isPlaying,
            onClick = { onPlayQueue(view.queue(), index) },
            trailing = {
                // Whose song this is. Several pictures = you share it.
                Row(horizontalArrangement = Arrangement.spacedBy((-6).dp)) {
                    s.by.take(4).forEach { i -> view.members.getOrNull(i)?.let { Avatar(it.avatar, 22.dp) } }
                }
            },
        )
    }


}

/* ----------------------------------------------------------------- pieces */

@Composable
private fun Heading(text: String) {
    Text(text, style = ChordType.Section, color = ChordTheme.text, modifier = Modifier.padding(top = 26.dp, bottom = 10.dp))
}

@Composable
private fun Note(text: String) {
    Text(
        text, style = ChordType.CardSub.copy(textAlign = TextAlign.Center), color = ChordTheme.textDim,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun Chip(text: String) {
    Text(
        text, style = ChordType.Label, color = ChordTheme.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(ChordTheme.surfaceHigh)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

@Composable
private fun TextLink(text: String, color: Color = ChordTheme.textDim, onClick: () -> Unit) {
    Text(
        text, style = ChordType.Label, color = color,
        modifier = Modifier.clip(RoundedCornerShape(50)).pressScale(pressedScale = 0.95f, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 8.dp),
    )
}

@Composable
private fun Pill(text: String, filled: Boolean = false, icon: ImageVector? = null, onClick: () -> Unit) {
    val ink = if (filled) ChordTheme.onAccent else ChordTheme.text
    Row(
        Modifier.clip(RoundedCornerShape(50))
            .background(if (filled) ChordTheme.accent else ChordTheme.surfaceHigh)
            .pressScale(pressedScale = 0.95f, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = ink, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, style = ChordType.Label, color = ink)
    }
}

private fun BlendView.queue(): List<Song> = songs.map { Song(it.title, it.artist, it.id, it.thumb) }

private fun invite(context: Context, id: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(
            Intent.EXTRA_TEXT,
            "Blend our music taste on Chord 🎧\n${BlendApi.inviteLink(id)}\nOr open Chord > Blend > Join and type: $id",
        )
    }
    context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

private fun openLink(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
