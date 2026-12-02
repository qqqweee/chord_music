package com.example.chord.ui.achievements

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp

/**
 * Gold coin of one achievement. Locked = flat grey coin.
 * Files: res/drawable-nodpi/ach_<id>.webp and ach_<id>_off.webp (example: ach_first_beat).
 * Found by name, so the app still builds if the pictures are not copied in yet.
 */
@Composable
fun AchievementAvatar(id: String, size: Dp, locked: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val res = remember(id, locked) {
        val name = if (locked) "ach_${id}_off" else "ach_$id"
        context.resources.getIdentifier(name, "drawable", context.packageName)
    }
    val label = if (locked) "Locked" else null
    if (res != 0) {
        Image(painterResource(res), contentDescription = label, modifier = modifier.size(size))
    } else {
        Box(modifier.size(size).clip(CircleShape).background(Color(if (locked) 0xFF4B4E54 else 0xFFE9A312)))
    }
}
