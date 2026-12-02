package com.example.chord.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.chord.data.lastfm.Scrobbler
import com.example.chord.data.listenbrainz.ListenBrainzApi
import com.example.chord.data.settings.AppSettings
import com.example.chord.ui.theme.ChordType
import kotlinx.coroutines.launch

private const val LB_STEPS =
    "1. Tap \"Open token page\" and sign in (or sign up) on ListenBrainz. It is free.\n" +
            "2. Copy your \"User token\" from the settings page.\n" +
            "3. Paste it here and tap \"Save and test\"."

/** ListenBrainz scrobbling. Replaces the old Last.fm sign-in: no signer server, just a token. */
@Composable
fun ListenBrainzSection() {
    val ctx = LocalContext.current
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val pending by Scrobbler.pending.collectAsState()
    val expired by Scrobbler.expired.collectAsState()
    val progress by Scrobbler.progress.collectAsState()
    val lastSend by Scrobbler.status.collectAsState()
    var input by rememberSaveable { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    val on = AppSettings.lbOn

    remember { Scrobbler.init(ctx) }

    SettingsSection("ListenBrainz") {
        InfoRow(
            "Status",
            when {
                on -> "Connected as ${AppSettings.lbUser}"
                expired -> "Token refused. Paste it again"
                else -> "Not connected"
            },
        )
        if (on || expired) InfoRow("Waiting to send", "$pending")
        if (on) {
            InfoRow("This song", progress)
            InfoRow("Last scrobble", lastSend)
        }

        if (!on) {
            Text(
                "Scrobbles what you play to your free ListenBrainz account, so your listening history keeps building.",
                style = ChordType.CardSub,
                color = Color.White.copy(alpha = 0.6f),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            Text(
                LB_STEPS,
                style = ChordType.CardSub.copy(lineHeight = 17.sp),
                color = Color.White.copy(alpha = 0.8f),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
            ActionRow("Token page", "listenbrainz.org/settings", "Open token page") {
                runCatching { uri.openUri(ListenBrainzApi.TOKEN_URL) }
                    .onFailure { status = "Could not open ListenBrainz. Check your browser." }
            }

            Box(
                Modifier
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                if (input.isBlank()) Text("Paste user token", color = Color.White.copy(alpha = 0.4f), fontSize = 14.sp)
                BasicTextField(
                    value = input,
                    onValueChange = { input = it.trim(); status = null },
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                    cursorBrush = SolidColor(Color.White),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            ActionRow(
                "Connect",
                if (testing) "Checking token…" else "Checks the token, then starts scrobbling",
                "Save and test",
            ) {
                if (testing) return@ActionRow
                if (input.isBlank()) { status = "Paste your ListenBrainz token first."; return@ActionRow }
                testing = true
                status = null
                scope.launch {
                    try {
                        val name = ListenBrainzApi.validate(input)
                        AppSettings.setListenBrainz(input, name)
                        Scrobbler.signedIn()
                        input = ""
                        status = "Connected as $name"
                    } catch (e: ListenBrainzApi.ApiError) {
                        status = if (e.code == 401) "That token is not valid." else (e.message ?: "ListenBrainz said no.")
                    } catch (e: Exception) {
                        status = "Can't reach ListenBrainz. Check your internet."
                    } finally {
                        testing = false
                    }
                }
            }
        } else {
            Text(
                "Your plays are being scrobbled to ListenBrainz.",
                style = ChordType.CardSub,
                color = Color.White.copy(alpha = 0.6f),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            ActionRow("Send now", "Send anything still waiting", "Send") { Scrobbler.flush() }
            ActionRow("Disconnect", "Stops scrobbling and forgets the token", "Disconnect") {
                Scrobbler.signOut()
                status = null
            }
        }

        status?.let {
            Text(
                it,
                style = ChordType.CardSub,
                color = if (it.startsWith("Connected")) Color(0xFF7CE38B) else Color(0xFFFF8A80),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
            )
        }
    }
}
