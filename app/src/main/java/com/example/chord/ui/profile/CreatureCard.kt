package com.example.chord.ui.profile

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.chord.R
import com.example.chord.data.profile.Ranks
import com.example.chord.ui.components.pressScale
import com.example.chord.ui.theme.ChordTheme
import com.example.chord.ui.theme.ChordType

/** Metal card of each creature, in [Ranks] order. Files: res/drawable-nodpi/card_*.webp */
private val cards = intArrayOf(
    R.drawable.card_fenrir, R.drawable.card_griffin, R.drawable.card_cerberus,
    R.drawable.card_phoenix, R.drawable.card_dragon, R.drawable.card_anubis,
)

/**
 * Full-screen card reveal. Opens on [rank] and lets you swipe through every card up to [owned].
 * Only show it for cards the user has unlocked.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CreatureCardDialog(rank: Int, owned: Int, justUnlocked: Boolean, onUse: (Int) -> Unit, onDismiss: () -> Unit) {
    if (owned < 1) return
    val last = owned.coerceAtMost(Ranks.MAX)
    val pager = rememberPagerState(initialPage = rank.coerceIn(1, last) - 1) { last }
    val flip = remember { Animatable(0f) }
    LaunchedEffect(Unit) { flip.animateTo(1f, tween(650, easing = FastOutSlowInEasing)) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.88f)), contentAlignment = Alignment.Center) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val shown = pager.currentPage + 1
                Text(
                    if (justUnlocked) "CARD UNLOCKED" else "CREATURE CARD",
                    style = ChordType.Eyebrow, color = ChordTheme.textDim,
                )
                Text(
                    Ranks.name(shown), style = ChordType.Display, color = Color(Ranks.accents[shown - 1]),
                    modifier = Modifier.padding(top = 2.dp, bottom = 14.dp),
                )
                HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth()) { page ->
                    Box(Modifier.fillMaxWidth().padding(horizontal = 44.dp), contentAlignment = Alignment.Center) {
                        Image(
                            painterResource(cards[page]), contentDescription = "${Ranks.name(page + 1)} card",
                            modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth().aspectRatio(2f / 3f).graphicsLayer {
                                val t = flip.value
                                rotationY = (1f - t) * -90f
                                scaleX = 0.8f + 0.2f * t
                                scaleY = 0.8f + 0.2f * t
                                cameraDistance = 14f * density
                            },
                        )
                    }
                }
                if (last > 1) {
                    Text("Swipe to see your cards", style = ChordType.CardSub, color = ChordTheme.textDim, modifier = Modifier.padding(top = 12.dp))
                }
                Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CardButton("Close", filled = false, onClick = onDismiss)
                    CardButton("Use as avatar", filled = true) { onUse(shown) }
                }
            }
        }
    }
}

@Composable
private fun CardButton(text: String, filled: Boolean, onClick: () -> Unit) {
    Text(
        text, style = ChordType.Label, color = if (filled) Color.Black else Color.White,
        modifier = Modifier.clip(RoundedCornerShape(50))
            .background(if (filled) Color.White else Color.White.copy(alpha = 0.12f))
            .pressScale(pressedScale = 0.96f, onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 11.dp),
    )
}
