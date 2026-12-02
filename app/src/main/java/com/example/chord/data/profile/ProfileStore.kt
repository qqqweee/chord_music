package com.example.chord.data.profile

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Who you are inside Chord: a name and an avatar. Shown on Home and to friends in a Blend.
 * Same idea as Discord's profile picture, but no photo upload: the avatar is a character on a colour.
 *
 * [uid] + [key] are a private identity for Blend. [key] is a secret, never shown, never sent
 * anywhere except to the Blend server over HTTPS. Both ride along in the backup file, so after a
 * reinstall your Blends still know it is you.
 */
object ProfileStore {
    private const val FILE = "chord_profile"   // listed in BackupManager.PREFS. Rename there too.
    private const val K_NAME = "name"
    private const val K_AVATAR = "avatar"
    private const val K_UID = "uid"
    private const val K_KEY = "key"
    private const val K_ADMIN = "admin"   // "" | "owner" | "rank:N" (older builds wrote "gift")

    private var prefs: SharedPreferences? = null

    private var nameState by mutableStateOf("")
    private var avatarState by mutableStateOf("")
    private var ownerState by mutableStateOf(false)
    private var rankState by mutableStateOf(0)

    /** Display name. Blank until the user picks one. */
    val name: String get() = nameState
    /** "emoji.colour" id, e.g. "3.7". See [Avatars]. */
    val avatar: String get() = avatarState.ifBlank { Avatars.default }
    val isSet: Boolean get() = nameState.isNotBlank()

    /** You made the app. You always have every creature and can give them to friends. */
    val isOwner: Boolean get() = ownerState
    /** 0 = no rank, 1 Fenrir ... 6 Anubis (owner only). A rank lets you wear that creature and every one before it. */
    val rank: Int get() = if (ownerState) Ranks.MAX else rankState
    val hasRank: Boolean get() = rank > 0
    /** Short, safe-to-share ID. A friend sends this to the owner to get a code. Not the secret key. */
    val friendId: String get() = uid.take(8).uppercase().chunked(4).joinToString("-")

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        prefs = p
        nameState = p.getString(K_NAME, "") ?: ""
        avatarState = p.getString(K_AVATAR, "") ?: ""
        val admin = p.getString(K_ADMIN, "") ?: ""
        ownerState = admin == "owner"
        rankState = when {
            admin.startsWith("rank:") -> admin.removePrefix("rank:").toIntOrNull()?.coerceIn(0, Ranks.GIFT_MAX) ?: 0
            admin == "gift" -> 1   // older builds
            else -> 0
        }
        // An old or restored file may hold a creature this rank does not reach.
        if (Avatars.rankOf(avatarState) > rank) avatarState = ""
        if (p.getString(K_UID, null).isNullOrBlank() || p.getString(K_KEY, null).isNullOrBlank()) {
            p.edit().putString(K_UID, token(12)).putString(K_KEY, token(24)).apply()
        }
    }

    val uid: String get() = prefs?.getString(K_UID, "").orEmpty()
    val key: String get() = prefs?.getString(K_KEY, "").orEmpty()

    /**
     * What the Blend server needs to know you as admin: sha256 of your key (secret ADMIN_KEY_HASHES).
     * It can not be turned back into the key. Owner only, else blank.
     */
    val serverAdminId: String
        get() = if (!ownerState) "" else
            MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }

    fun save(name: String, avatar: String) {
        val clean = name.trim().replace(Regex("\\s+"), " ").take(NAME_MAX)
        nameState = clean
        // A rank avatar only sticks for people whose rank reaches it.
        avatarState = if (Avatars.valid(avatar) && Avatars.rankOf(avatar) <= rank) avatar else Avatars.default
        prefs?.edit()?.putString(K_NAME, nameState)?.putString(K_AVATAR, avatarState)?.apply()
    }

    private fun store(value: String) {
        prefs?.edit()?.putString(K_ADMIN, value)?.apply()
    }

    /** Owner passphrase. True = unlocked. */
    fun unlockOwner(pass: String): Boolean {
        if (!AdminKeys.checkOwner(pass)) return false
        ownerState = true
        store("owner")
        return true
    }

    /** Gift code from the owner. Returns the rank it gave (1..5), 0 if it does not work on this phone. */
    fun redeem(code: String): Int {
        val got = AdminKeys.checkGift(code, friendId)
        if (got == 0) return 0
        if (!ownerState && got > rankState) {
            rankState = got           // a higher code upgrades, a lower one changes nothing
            store("rank:$got")
        }
        return got
    }

    /** Owner only: code for a friend's ID at a rank. Null if you are not the owner or the ID looks wrong. */
    fun giftFor(friend: String, rank: Int): String? {
        if (!ownerState) return null
        if (AdminKeys.clean(friend).length != 8) return null
        if (rank !in 1..Ranks.GIFT_MAX) return null
        return AdminKeys.gift(friend, rank)
    }

    /** Name to show when the user never set one. */
    fun displayName(): String = nameState.ifBlank { "Me" }

    private fun token(bytes: Int): String {
        val b = ByteArray(bytes).also { SecureRandom().nextBytes(it) }
        return b.joinToString("") { "%02x".format(it) }
    }

    const val NAME_MAX = 20
}

/**
 * Avatar id = "c.k", kept in this shape because the Blend server checks it.
 *   c  0..29  : sticker picture (res/drawable-nodpi/avatar_00 .. avatar_29)
 *   c  30..35 : creature avatars: Fenrir, Griffin, Cerberus, Phoenix, Dragon, Anubis.
 *               You can only pick one if your rank reaches it. See [Ranks].
 *   k  unused (old saved ids had a colour here; it is ignored now)
 * Old emoji avatars ("3.7") still load: they land on sticker 3.
 */
object Avatars {
    const val COUNT = 30

    /** Background colour of each sticker, sampled from the art. Used for the round frame and Blend colours. */
    val tints = listOf(
        0xFFA067FC, 0xFFFED729, 0xFF83E540, 0xFF23B4FD, 0xFFFC6EAC,
        0xFF1BBEFD, 0xFFA86BFC, 0xFF97E047, 0xFFFC9529, 0xFF05DAFD,
        0xFF74EB50, 0xFFFDD01B, 0xFF9467EC, 0xFF0DCDCC, 0xFFFD922B,
        0xFFFC66A1, 0xFF23AFFD, 0xFF82E53D, 0xFF9952FB, 0xFF88E742,
        0xFFFDD816, 0xFF09D2FD, 0xFFFC69A8, 0xFF7CF635, 0xFFFD9528,
        0xFF9660FC, 0xFF80E739, 0xFF25AEFD, 0xFFFDD715, 0xFFA668FB,
    )

    /** Kept for old callers. */
    val colours = listOf(
        0xFF5865F2 to 0xFF3B45C4, 0xFF3BA55D to 0xFF1F7A3E, 0xFFED4245 to 0xFFB02A2D, 0xFFFAA61A to 0xFFD17F00,
        0xFFEB459E to 0xFFB02A78, 0xFF00B0F4 to 0xFF0078B0, 0xFF9B59B6 to 0xFF6C3483, 0xFF1ABC9C to 0xFF0E806A,
        0xFFFF7A59 to 0xFFD04A2A, 0xFF57F287 to 0xFF2BAA55, 0xFF99AAB5 to 0xFF5E6E7A, 0xFFF1C40F to 0xFFB89200,
    )

    val default: String get() = "0.0"

    /** (picture index, old colour index). The colour part is only for old ids. */
    fun parse(id: String): Pair<Int, Int> {
        val parts = id.split('.')
        val c = parts.getOrNull(0)?.toIntOrNull()?.takeIf { it in 0 until Ranks.FIRST + Ranks.MAX } ?: 0
        val k = parts.getOrNull(1)?.toIntOrNull()?.takeIf { it in colours.indices } ?: 0
        return c to k
    }

    /** 0 = sticker, 1..6 = creature avatar. */
    fun rankOf(id: String): Int = Ranks.rankOfAvatar(parse(id).first)

    /** Main colour of an avatar, as ARGB. */
    fun tint(id: String): Long {
        val c = parse(id).first
        val r = Ranks.rankOfAvatar(c)
        return if (r > 0) Ranks.accents[r - 1] else tints[c]
    }

    fun valid(id: String): Boolean = Regex("\\d{1,2}\\.\\d{1,2}").matches(id)

    fun id(character: Int, colour: Int = 0) = "$character.$colour"
}