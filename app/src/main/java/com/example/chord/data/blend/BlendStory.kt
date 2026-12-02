package com.example.chord.data.blend

/**
 * Short label for a match score.
 * The story pages themselves live in ui/blend/BlendStoryViewer.kt.
 */
fun blendTier(score: Int?): String = when {
    score == null -> "Waiting for friends"
    score >= 85 -> "Taste twins"
    score >= 65 -> "In sync"
    score >= 40 -> "Common ground"
    else -> "Opposites attract"
}
