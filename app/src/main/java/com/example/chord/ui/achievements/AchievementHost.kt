package com.example.chord.ui.achievements

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.lifecycle.Lifecycle
import com.example.chord.data.achievements.Achievements
import com.example.chord.ui.components.pressScale
import com.example.chord.ui.theme.ChordTheme
import com.example.chord.ui.theme.ChordType
import kotlinx.coroutines.delay

private const val CHECK_EVERY_MS = 30_000L
private const val SHOW_FOR_MS = 3_500L

/** Put once in ChordApp. Checks achievements and shows the "unlocked" banner at the top. */
@Composable
fun AchievementHost() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    remember { Achievements.also { it.init(context) } }
    LaunchedEffect(lifecycle) {
        while (true) {
            // No checks while the app is in the background.
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) Achievements.refresh(context)
            delay(CHECK_EVERY_MS)
        }
    }

    val density = LocalDensity.current
    val top = WindowInsets.statusBars.getTop(density) + with(density) { 8.dp.roundToPx() }

    val item = Achievements.news.firstOrNull() ?: return
    LaunchedEffect(item) {
        // Wait until the app is in front (for example after the share sheet), so the banner is seen.
        while (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) delay(300)
        delay(SHOW_FOR_MS)
        Achievements.newsShown()
    }
    Popup(alignment = Alignment.TopCenter, offset = IntOffset(0, top)) {
        Row(
            Modifier.padding(horizontal = 18.dp).widthIn(max = 360.dp)
                .clip(RoundedCornerShape(50)).background(Color(0xF21C1C1F))
                .border(0.6.dp, ChordTheme.hairline, RoundedCornerShape(50))
                .pressScale(pressedScale = 0.97f, onClick = { Achievements.newsShown() })
                .padding(start = 8.dp, top = 8.dp, bottom = 8.dp, end = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AchievementAvatar(item.id ?: "first_beat", 40.dp, locked = false)
            Column {
                Text(item.title, style = ChordType.CardTitle.copy(fontWeight = FontWeight.SemiBold), color = Color.White)
                Text(item.text, style = ChordType.CardSub, color = ChordTheme.textDim)
            }
        }
    }
}
