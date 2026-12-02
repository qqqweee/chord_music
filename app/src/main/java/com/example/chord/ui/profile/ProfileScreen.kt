package com.example.chord.ui.profile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.chord.data.achievements.AchievementKind
import com.example.chord.data.achievements.AchievementRules
import com.example.chord.data.achievements.Achievements
import com.example.chord.data.blend.BlendStore
import com.example.chord.data.profile.Avatars
import com.example.chord.data.profile.ProfileStore
import com.example.chord.data.profile.Ranks
import com.example.chord.ui.achievements.AchievementsScreen
import com.example.chord.ui.components.pressScale
import com.example.chord.ui.theme.ChordTheme
import com.example.chord.ui.theme.ChordType

private const val COLUMNS = 5

/**
 * Pick your name and avatar. Big preview on top, then a grid of 30 sticker avatars.
 * Under it, six creature avatars (Fenrir to Anubis). Locked ones are shown dimmed so people can see
 * what they would get. The "Ranks" box unlocks them with a code, and (owner only) makes codes for friends.
 * An unlocked creature has a metal card. A row on top opens the achievements.
 */
@Composable
fun ProfileScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current

    var avatarId by remember { mutableStateOf(ProfileStore.avatar) }
    var name by remember { mutableStateOf(ProfileStore.name) }
    var lockedNote by remember { mutableStateOf<String?>(null) }
    val canSave = name.isNotBlank()
    val chosen = Avatars.parse(avatarId).first
    val chosenRank = Ranks.rankOfAvatar(chosen)
    /** Creature card on screen. Null = closed. */
    var cardRank by remember { mutableStateOf<Int?>(null) }
    var cardIsNew by remember { mutableStateOf(false) }
    var showAchievements by remember { mutableStateOf(false) }

    remember { Achievements.also { it.init(context) } }
    if (showAchievements) {
        AchievementsScreen(onBack = { showAchievements = false }, modifier = modifier)
        return
    }
    cardRank?.let { r ->
        CreatureCardDialog(
            rank = r, owned = ProfileStore.rank, justUnlocked = cardIsNew,
            onUse = { avatarId = Avatars.id(Ranks.avatarIndex(it)); lockedNote = null; cardRank = null },
            onDismiss = { cardRank = null },
        )
    }

    Column(modifier.fillMaxSize().background(ChordTheme.bg).statusBarsPadding().navigationBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(42.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.10f))
                    .pressScale(pressedScale = 0.9f, onClick = onBack),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Color.White) }
            Text("Your profile", style = ChordType.Display, color = Color.White, modifier = Modifier.padding(start = 14.dp))
        }

        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(8.dp))
            Avatar(avatarId, 120.dp)
            if (chosenRank > 0) {
                Text(
                    Ranks.name(chosenRank).uppercase(), style = ChordType.Eyebrow.copy(letterSpacing = 2.sp),
                    color = Color(Ranks.accents[chosenRank - 1]),
                    modifier = Modifier.padding(top = 6.dp),
                )
                if (chosenRank <= ProfileStore.rank) {
                    Text(
                        "View card", style = ChordType.Label, color = Color.White,
                        modifier = Modifier.padding(top = 8.dp).clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.10f))
                            .pressScale(pressedScale = 0.96f, onClick = { cardIsNew = false; cardRank = chosenRank })
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(ProfileStore.NAME_MAX) },
                label = { Text("Display name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "Friends in a Blend see this name and avatar.",
                style = ChordType.CardSub, color = ChordTheme.textDim,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            )

            Row(
                Modifier.fillMaxWidth().padding(top = 16.dp).clip(RoundedCornerShape(16.dp))
                    .background(Color.White.copy(alpha = 0.06f))
                    .pressScale(pressedScale = 0.98f, onClick = { showAchievements = true })
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Achievements", style = ChordType.CardTitle, color = Color.White, modifier = Modifier.weight(1f))
                Text("${Achievements.unlocked.size} unlocked", style = ChordType.CardSub, color = ChordTheme.textDim)
            }

            Label("Avatar")
            (0 until Avatars.COUNT).toList().chunked(COLUMNS).forEach { chunk ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    chunk.forEach { c -> AvatarTile(c, chosen == c, locked = false) { avatarId = Avatars.id(c); lockedNote = null } }
                    repeat(COLUMNS - chunk.size) { Spacer(Modifier.size(58.dp)) }
                }
            }

            Label("Creature ranks")
            (1..Ranks.MAX).chunked(3).forEach { chunk ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    chunk.forEach { r ->
                        val index = Ranks.avatarIndex(r)
                        val locked = r > ProfileStore.rank
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            AvatarTile(index, chosen == index, locked, size = 84.dp) {
                                if (locked) lockedNote = "${Ranks.name(r)}: ${Ranks.looks[r - 1]}. " +
                                    if (r > Ranks.GIFT_MAX) "Only the owner has it." else "Only the owner can give it."
                                else { avatarId = Avatars.id(index); lockedNote = null }
                            }
                            Text(
                                Ranks.name(r), style = ChordType.CardSub,
                                color = if (locked) ChordTheme.textDim else Color(Ranks.accents[r - 1]),
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                    }
                }
            }
            lockedNote?.let {
                Text(it, style = ChordType.CardSub.copy(fontSize = 13.sp, lineHeight = 18.sp), color = Color.White, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
            }

            AdminBox(onUnlock = { cardIsNew = true; cardRank = it })
            Spacer(Modifier.height(24.dp))
        }

        Box(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp).clip(RoundedCornerShape(50))
                .background(if (canSave) Color.White else Color.White.copy(alpha = 0.18f))
                .pressScale(pressedScale = 0.97f, onClick = {
                    if (!canSave) return@pressScale
                    ProfileStore.save(name, avatarId)
                    BlendStore.syncAllInBackground(context)   // friends see the new look
                    onBack()
                })
                .padding(vertical = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text("Save", color = if (canSave) Color.Black else Color.White.copy(alpha = 0.5f), fontSize = 16.sp)
        }
    }
}

/** One tile. Locked creature avatars are dimmed with a lock, but still visible. */
@Composable
private fun AvatarTile(index: Int, selected: Boolean, locked: Boolean, size: Dp = 58.dp, onClick: () -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape)
            .then(if (selected) Modifier.border(3.dp, Color.White, CircleShape) else Modifier)
            .padding(if (selected) 3.dp else 0.dp)
            .pressScale(pressedScale = 0.9f, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Avatar(Avatars.id(index), size)
        if (locked) {
            Box(Modifier.size(size).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Lock, "Locked", tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.size(20.dp))
            }
        }
    }
}

/** Unlock box. Owner passphrase or a friend's code. The owner also gets the gift maker. */
@Composable
private fun AdminBox(onUnlock: (Int) -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var open by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    var note by remember { mutableStateOf<String?>(null) }
    var friend by remember { mutableStateOf("") }
    var giftRank by remember { mutableStateOf(1) }
    var made by remember { mutableStateOf<String?>(null) }
    var madeBadge by remember { mutableStateOf<Pair<String, String>?>(null) }   // title to code

    Label("Ranks")
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.06f)).padding(14.dp),
    ) {
        val status = when {
            ProfileStore.isOwner -> "You are the owner, so you have every creature. You can give all except ${Ranks.name(Ranks.MAX)} to a friend."
            ProfileStore.rank > 0 -> "Your rank: ${Ranks.name(ProfileStore.rank)}. You can wear it and every creature before it."
            else -> "Got a code from the owner? Enter it to unlock a creature card."
        }
        Text(status, style = ChordType.CardSub.copy(fontSize = 13.sp, lineHeight = 18.sp), color = ChordTheme.textDim)

        if (!ProfileStore.isOwner) {
            if (!open) {
                Text(
                    "Enter code", style = ChordType.Label, color = Color.White,
                    modifier = Modifier.padding(top = 10.dp).clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.10f))
                        .pressScale(pressedScale = 0.96f, onClick = { open = true })
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                )
            } else {
                OutlinedTextField(
                    value = input, onValueChange = { input = it; note = null },
                    label = { Text("Code or owner passphrase") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                )
                Text(
                    "Your friend ID: ${ProfileStore.friendId}  (tap to copy)",
                    style = ChordType.CardSub, color = ChordTheme.textDim,
                    modifier = Modifier.padding(top = 8.dp).pressScale(pressedScale = 0.97f, onClick = {
                        clipboard.setText(AnnotatedString(ProfileStore.friendId)); note = "Friend ID copied"
                    }),
                )
                Text(
                    "Unlock", style = ChordType.Label, color = Color.Black,
                    modifier = Modifier.padding(top = 10.dp).clip(RoundedCornerShape(50)).background(Color.White)
                        .pressScale(pressedScale = 0.96f, onClick = {
                            val got = ProfileStore.redeem(input)
                            val badge = if (got == 0) Achievements.redeem(context, input) else null
                            note = when {
                                got > 0 -> { input = ""; open = false; onUnlock(got); "Unlocked ${Ranks.name(got)}" }
                                badge != null -> { input = ""; open = false; "Unlocked ${badge.title}" }
                                ProfileStore.unlockOwner(input) -> {
                                    input = ""; open = false; onUnlock(Ranks.MAX); "Owner unlocked. All creatures are yours"
                                }
                                else -> "That code does not work on this phone"
                            }
                        })
                        .padding(horizontal = 18.dp, vertical = 9.dp),
                )
            }
        }

        if (ProfileStore.isOwner) {
            Spacer(Modifier.height(14.dp))
            Text("Give a rank to a friend", style = ChordType.CardTitle, color = Color.White)
            Text(
                "Your friend opens this screen, taps Enter code, and sends you their friend ID. Paste it here and pick a rank.",
                style = ChordType.CardSub, color = ChordTheme.textDim, modifier = Modifier.padding(top = 2.dp),
            )
            OutlinedTextField(
                value = friend, onValueChange = { friend = it.take(12); made = null; madeBadge = null },
                label = { Text("Friend ID") }, singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            Row(
                Modifier.padding(top = 10.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                (1..Ranks.GIFT_MAX).forEach { r ->
                    val on = giftRank == r
                    Text(
                        Ranks.name(r), style = ChordType.CardSub.copy(fontSize = 11.sp),
                        color = if (on) Color.Black else Color.White,
                        modifier = Modifier.clip(RoundedCornerShape(50))
                            .background(if (on) Color(Ranks.accents[r - 1]) else Color.White.copy(alpha = 0.10f))
                            .pressScale(pressedScale = 0.95f, onClick = { giftRank = r; made = null })
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                    )
                }
            }
            Text(
                "Make code", style = ChordType.Label, color = Color.Black,
                modifier = Modifier.padding(top = 10.dp).clip(RoundedCornerShape(50)).background(Color.White)
                    .pressScale(pressedScale = 0.96f, onClick = {
                        made = ProfileStore.giftFor(friend, giftRank)
                        note = if (made == null) "Friend ID should be 8 letters and numbers" else null
                    })
                    .padding(horizontal = 18.dp, vertical = 9.dp),
            )
            made?.let { code ->
                Text(
                    code, style = ChordType.Section, color = Color.White,
                    modifier = Modifier.padding(top = 12.dp).pressScale(pressedScale = 0.97f, onClick = {
                        clipboard.setText(AnnotatedString(code)); note = "Code copied. Send it to your friend"
                    }),
                )
                Text(
                    "${Ranks.name(giftRank)} code. Tap it to copy. It only works on that friend's phone. A higher rank code upgrades them.",
                    style = ChordType.CardSub, color = ChordTheme.textDim,
                )
            }

            Text("Give an achievement", style = ChordType.CardTitle, color = Color.White, modifier = Modifier.padding(top = 16.dp))
            Text("Uses the friend ID above.", style = ChordType.CardSub, color = ChordTheme.textDim, modifier = Modifier.padding(top = 2.dp))
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AchievementRules.all.filter { it.kind == AchievementKind.Owner }.forEach { a ->
                    Text(
                        a.title, style = ChordType.CardSub, color = Color.White,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.10f))
                            .pressScale(pressedScale = 0.95f, onClick = {
                                madeBadge = Achievements.giftCode(friend, a.id)?.let { a.title to it }
                                note = if (madeBadge == null) "Friend ID should be 8 letters and numbers" else null
                            })
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
            madeBadge?.let { (title, code) ->
                Text(
                    code, style = ChordType.Section, color = Color.White,
                    modifier = Modifier.padding(top = 12.dp).pressScale(pressedScale = 0.97f, onClick = {
                        clipboard.setText(AnnotatedString(code)); note = "Code copied. Send it to your friend"
                    }),
                )
                Text("$title code. Tap it to copy.", style = ChordType.CardSub, color = ChordTheme.textDim)
            }

            Text("Blend server", style = ChordType.CardTitle, color = Color.White, modifier = Modifier.padding(top = 16.dp))
            Text(
                "Save this ID on the server as ADMIN_KEY_HASHES, so friends can see your ${Ranks.name(Ranks.MAX)}.",
                style = ChordType.CardSub, color = ChordTheme.textDim, modifier = Modifier.padding(top = 2.dp),
            )
            Text(
                "Copy admin ID", style = ChordType.Label, color = Color.White,
                modifier = Modifier.padding(top = 10.dp).clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.10f))
                    .pressScale(pressedScale = 0.96f, onClick = {
                        clipboard.setText(AnnotatedString(ProfileStore.serverAdminId)); note = "Admin ID copied"
                    })
                    .padding(horizontal = 16.dp, vertical = 9.dp),
            )
        }

        note?.let { Text(it, style = ChordType.CardSub, color = Color.White, modifier = Modifier.padding(top = 10.dp)) }
    }
}

@Composable
private fun Label(text: String) {
    Text(
        text.uppercase(), style = ChordType.Eyebrow, color = ChordTheme.textDim,
        modifier = Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 6.dp),
    )
}