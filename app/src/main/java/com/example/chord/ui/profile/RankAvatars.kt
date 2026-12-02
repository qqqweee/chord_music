package com.example.chord.ui.profile

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import com.example.chord.R
import com.example.chord.data.profile.Ranks

/** Round badge of each creature, in [Ranks] order. Files: res/drawable-nodpi/creature_*.webp */
private val badges = intArrayOf(
    R.drawable.creature_fenrir, R.drawable.creature_griffin, R.drawable.creature_cerberus,
    R.drawable.creature_phoenix, R.drawable.creature_dragon, R.drawable.creature_anubis,
)

/** A creature badge with a soft shine that sweeps across now and then. */
@Composable
fun RankAvatar(rank: Int, size: Dp, modifier: Modifier = Modifier) {
    val r = rank.coerceIn(1, Ranks.MAX)
    val transition = rememberInfiniteTransition(label = "rank")
    val shine by transition.animateFloat(
        0f, 1f, infiniteRepeatable(tween(3800, easing = LinearEasing)), label = "shine",
    )
    Image(
        painterResource(badges[r - 1]),
        contentDescription = Ranks.name(r),
        modifier = modifier.size(size).clip(CircleShape).drawWithContent {
            drawContent()
            if (shine < 0.4f) {
                val w = this.size.width
                val x = -w * 0.6f + (shine / 0.4f) * w * 2.2f
                drawRect(
                    Brush.linearGradient(
                        listOf(Color.Transparent, Color.White.copy(alpha = 0.26f), Color.Transparent),
                        start = Offset(x, 0f), end = Offset(x + w * 0.35f, w * 0.18f),
                    ),
                )
            }
        },
    )
}
