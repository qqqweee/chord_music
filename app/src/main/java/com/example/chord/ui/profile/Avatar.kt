package com.example.chord.ui.profile

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.chord.data.profile.Avatars
import com.example.chord.data.profile.Ranks

/**
 * Round avatar. [id] is "c.k" from [Avatars].
 * 0..29 = sticker picture from res/drawable-nodpi/avatar_NN. 30..35 = creature avatars (RankAvatars.kt).
 * The picture is found by name, so the app still builds if the pictures are not copied in yet.
 */
@Composable
fun Avatar(id: String, size: Dp, modifier: Modifier = Modifier) {
    val character = remember(id) { Avatars.parse(id).first }
    val rank = Ranks.rankOfAvatar(character)
    if (rank > 0) {
        RankAvatar(rank, size, modifier)
        return
    }
    val context = LocalContext.current
    val res = remember(character) {
        context.resources.getIdentifier("avatar_%02d".format(character), "drawable", context.packageName)
    }
    Box(
        modifier.size(size).clip(CircleShape).background(Color(Avatars.tints[character])),
        contentAlignment = Alignment.Center,
    ) {
        if (res != 0) {
            // 90% so the whole sticker sits inside the circle, no cut ears
            Image(painterResource(res), contentDescription = null, modifier = Modifier.fillMaxSize(0.9f))
        } else {
            Text("♪", fontSize = (size.value * 0.5f).sp, color = Color.White)
        }
    }
}