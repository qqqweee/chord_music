package com.example.chord.ui.achievements

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.chord.data.achievements.Achievement
import com.example.chord.data.achievements.AchievementGroup
import com.example.chord.data.achievements.AchievementKind
import com.example.chord.data.achievements.AchievementRules
import com.example.chord.data.achievements.AchievementUnit
import com.example.chord.data.achievements.Achievements
import com.example.chord.data.stats.formatListenTime
import com.example.chord.ui.components.pressScale
import com.example.chord.ui.theme.ChordTheme
import com.example.chord.ui.theme.ChordType

/** All achievements, grouped. Each shows its coin and how to get it. */
@Composable
fun AchievementsScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    remember { Achievements.also { it.init(context) } }
    LaunchedEffect(Unit) { Achievements.refresh(context) }

    val unlocked = Achievements.unlocked
    val groups = remember { AchievementRules.all.groupBy { it.group } }
    val countable = remember { AchievementRules.all.filter { it.kind != AchievementKind.Soon } }
    val done = countable.count { it.id in unlocked }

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
            Text("Achievements", style = ChordType.Display, color = Color.White, modifier = Modifier.padding(start = 14.dp))
        }

        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 18.dp)) {
            item {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = 0.07f)).padding(16.dp),
                ) {
                    Text("$done of ${countable.size} unlocked", style = ChordType.Section, color = Color.White)
                    Bar(done.toFloat() / countable.size, Modifier.padding(top = 10.dp))
                }
            }
            AchievementGroup.entries.forEach { group ->
                val list = groups[group].orEmpty()
                item(key = "h_${group.name}") {
                    val can = list.filter { it.kind != AchievementKind.Soon }
                    Column(Modifier.padding(top = 22.dp, bottom = 8.dp)) {
                        Text(group.title, style = ChordType.Section, color = Color.White)
                        Text(
                            "${can.count { it.id in unlocked }} of ${can.size} unlocked",
                            style = ChordType.CardSub, color = ChordTheme.textDim,
                        )
                    }
                }
                items(list, key = { it.id }) { AchievementRow(it, it.id in unlocked, Achievements.progress[it.id] ?: 0L) }
            }
            item { Box(Modifier.height(28.dp)) }
        }
    }
}

@Composable
private fun AchievementRow(a: Achievement, done: Boolean, progress: Long) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = if (done) 0.10f else 0.05f)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AchievementAvatar(a.id, 52.dp, locked = !done)
        Column(Modifier.weight(1f)) {
            Text(
                a.title,
                style = ChordType.CardTitle.copy(fontWeight = FontWeight.SemiBold),
                color = if (done) Color.White else Color.White.copy(alpha = 0.75f),
            )
            Text(a.how, style = ChordType.CardSub, color = ChordTheme.textDim)
            val target = AchievementRules.target(a)
            if (!done && a.kind == AchievementKind.Auto && target > 1) {
                Bar(progress.toFloat() / target, Modifier.padding(top = 7.dp))
                Text(
                    if (a.unit == AchievementUnit.Hours) "${formatListenTime(progress)} / ${formatListenTime(target)}"
                    else "$progress / $target",
                    style = ChordType.CardSub, color = ChordTheme.textDim, modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
        when {
            done -> Icon(Icons.Rounded.Check, "Unlocked", tint = Color.White, modifier = Modifier.size(20.dp))
            a.kind == AchievementKind.Soon -> Tag("Soon")
            a.kind == AchievementKind.Owner -> Tag("Gift")
        }
    }
}

@Composable
private fun Tag(text: String) {
    Text(
        text, style = ChordType.CardSub, color = ChordTheme.textDim,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.08f))
            .padding(horizontal = 9.dp, vertical = 3.dp),
    )
}

@Composable
private fun Bar(fraction: Float, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.12f))) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().background(Color.White))
    }
}
