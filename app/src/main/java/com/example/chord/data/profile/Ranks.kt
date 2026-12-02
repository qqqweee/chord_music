package com.example.chord.data.profile

/**
 * Six creature ranks. Each has a badge avatar and a metal card (ui/profile/RankAvatars.kt, CreatureCard.kt).
 * Avatar picture index: Fenrir 30, Griffin 31, Cerberus 32, Phoenix 33, Dragon 34, Anubis 35. Id shape stays "c.k".
 * A person with rank N can wear creature 1..N. Only the owner can give a rank. The owner always has all six.
 * Anubis can not be given: it is the owner's alone. The Blend server checks this too (input.js, allowedAvatar).
 */
object Ranks {
    const val FIRST = 30
    const val MAX = 6
    /** Highest rank a friend can get by code. The one above it (Anubis) is only for the owner. */
    const val GIFT_MAX = MAX - 1

    val names = listOf("Fenrir", "Griffin", "Cerberus", "Phoenix", "Dragon", "Anubis")

    /** One line per rank, shown on the locked tiles so people know what they would get. */
    val looks = listOf(
        "White wolf under a blood moon, silver card",
        "Eagle-headed lion on old parchment, bronze card",
        "Three-headed hound in chains, dark steel card",
        "Firebird with a long flame tail, copper card",
        "Black and gold dragon in cloud mist, gold card",
        "Jackal god with a sun disc, royal gold card",
    )

    /** Main colour of each rank. Used for tags and Blend colours. */
    val accents = listOf(0xFFE5555C, 0xFFE39A4A, 0xFFC9CBD3, 0xFFFF7A29, 0xFFE8BC50, 0xFF35BFB0)

    fun avatarIndex(rank: Int): Int = FIRST + rank.coerceIn(1, MAX) - 1

    /** 0 = a normal sticker, 1..6 = a creature avatar. */
    fun rankOfAvatar(index: Int): Int = if (index in FIRST until FIRST + MAX) index - FIRST + 1 else 0

    fun name(rank: Int): String = names.getOrElse(rank - 1) { "" }
}
