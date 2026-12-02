package com.example.chord.data.profile

import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Checks for the admin avatar. Works fully offline.
 *
 *  - Owner: you type your private passphrase. Only its SHA-256 lives here, never the words.
 *  - Gift: the owner makes a code for ONE friend, from that friend's ID. The code only opens on that
 *    friend's phone, so it cannot be passed on.
 *
 * Change [OWNER_HASH] and [GIFT_SECRET] before you share the app. How: see ADMIN_AVATAR.md.
 * Honest limit: this lives in the app, so a person who takes the APK apart can get around it.
 * Real lock = also check the avatar on your Blend server.
 */
internal object AdminKeys {
    private const val SALT = "chord-owner-v1"
    private const val OWNER_HASH = "64128b91d0739d3c5f9d32d30feefae1a651e99fd66b7b5b4af8c8af3194a9ee"
    private const val GIFT_SECRET = "350bad0350a355847c4322030f4cd754cc91e728fe04b207"
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    fun checkOwner(pass: String): Boolean {
        val got = sha256Hex(pass.trim() + "|" + SALT)
        return MessageDigest.isEqual(got.toByteArray(), OWNER_HASH.toByteArray())
    }

    /** Code for a friend. Looks like AB3D-EF5G-HJ7K. */
    fun gift(friendId: String, rank: Int): String = encode(hmac("gift|" + clean(friendId) + "|" + rank))

    fun checkGift(code: String, myFriendId: String): Int {
        val got = code.uppercase().filter { it.isLetterOrDigit() }
        for (rank in 1..Ranks.GIFT_MAX) {
            val want = gift(myFriendId, rank).replace("-", "")
            if (got.length == want.length && MessageDigest.isEqual(got.toByteArray(), want.toByteArray())) return rank
        }
        return 0
    }

    /** Code that gives one owner achievement to one friend. */
    fun badge(friendId: String, badgeId: String): String = encode(hmac("badge|" + clean(friendId) + "|" + badgeId))

    fun checkBadge(code: String, myFriendId: String, badgeId: String): Boolean {
        val got = code.uppercase().filter { it.isLetterOrDigit() }
        val want = badge(myFriendId, badgeId).replace("-", "")
        return got.length == want.length && MessageDigest.isEqual(got.toByteArray(), want.toByteArray())
    }

    fun clean(id: String): String = id.uppercase().filter { it.isLetterOrDigit() }

    private fun sha256Hex(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun hmac(text: String): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(GIFT_SECRET.toByteArray(), "HmacSHA256"))
        return mac.doFinal(text.toByteArray())
    }

    private fun encode(bytes: ByteArray): String {
        var acc = 0L
        var bits = 0
        val sb = StringBuilder()
        for (b in bytes.take(8)) {
            acc = (acc shl 8) or (b.toLong() and 0xFF)
            bits += 8
            while (bits >= 5 && sb.length < 12) {
                sb.append(ALPHABET[((acc shr (bits - 5)) and 31).toInt()])
                bits -= 5
            }
        }
        return sb.toString().chunked(4).joinToString("-")
    }
}
