package com.example.chord.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Full-screen pages that can be opened from anywhere (Home menu, a deep link, Settings).
 * MainActivity draws them above the app. Set a flag to open, clear it to close.
 */
object AppOverlays {
    /** Asks MainActivity to switch to the Blend tab. It clears the flag once done. */
    var openBlend by mutableStateOf(false)
    var showProfile by mutableStateOf(false)

    /** Blend whose story is playing full screen. */
    var storyBlendId by mutableStateOf<String?>(null)

    /** Invite code from a link the user tapped. The Blend screen picks it up and asks to join. */
    var pendingJoin by mutableStateOf<String?>(null)
}
