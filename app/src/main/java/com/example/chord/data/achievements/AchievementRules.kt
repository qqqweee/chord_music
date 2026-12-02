package com.example.chord.data.achievements

import java.util.GregorianCalendar
import java.util.TimeZone

/**
 * The achievement list and its rules. No Android code here, so rules are easy to test.
 *
 * To add one: add a line in [AchievementRules.all]. Keep ids stable: saved unlocks use them.
 */
enum class AchievementGroup(val title: String) {
    Listening("Listening"), Streak("Streak"), Time("Time"), Discovery("Discovery"), Loyalty("Loyalty"),
    Library("Library"), Social("Social"), Secret("Secret"), Rare("Rare")
}

/** Auto = the app unlocks it. Owner = only the owner can give it, by code. Soon = the app has no data for it yet. */
enum class AchievementKind { Auto, Owner, Soon }

/** How the progress numbers are written. */
enum class AchievementUnit { Count, Hours }

/** Everything the rules need, read from the phone. All defaults mean "nothing yet". */
data class Facts(
    val plays: Long = 0,
    /** "yyyy-MM-dd" to listened ms. */
    val dayMs: Map<String, Long> = emptyMap(),
    /** Hour of day (0..23) to listened ms, all time. */
    val hourMs: Map<Int, Long> = emptyMap(),
    val artists: Long = 0,
    val topArtistPlays: Long = 0,
    val topSongPlays: Long = 0,
    /** Longest gap, in days, between two plays of the same song. */
    val longestReplayGapDays: Long = 0,
    val favourites: Long = 0,
    val ownPlaylists: Long = 0,
    val importedPlaylists: Long = 0,
    val localSongsPlayed: Long = 0,
    val sharedSong: Boolean = false,
    /** Most people in one Blend you are in. */
    val blendMembers: Long = 0,
    /** Best match score between you and a friend, 0..100. Early scores are left out. */
    val bestMatch: Long = 0,
) {
    val listenMs: Long = dayMs.values.sum()

    /** Listen days as day numbers, oldest first. */
    private val days: List<Pair<Long, String>> =
        dayMs.filterValues { it > 0 }.keys.mapNotNull { d -> epochDay(d)?.let { it to d } }.sortedBy { it.first }

    val totalDays: Long = days.size.toLong()

    val longestStreak: Long = run {
        var best = 0L
        var run = 0L
        var last = Long.MIN_VALUE
        for ((n, _) in days) {
            run = if (n == last + 1) run + 1 else 1
            last = n
            best = maxOf(best, run)
        }
        best
    }

    /** Biggest jump between two listen days. 30 = you came back after 30 days. */
    val longestBreakDays: Long = days.zipWithNext { a, b -> b.first - a.first }.maxOrNull() ?: 0L

    /** Most listening in one Saturday + Sunday. */
    val bestWeekendMs: Long = run {
        val sums = HashMap<Long, Long>()
        for ((n, d) in days) {
            // Day 0 (1 Jan 1970) was a Thursday. 0 = Monday ... 5 = Saturday, 6 = Sunday.
            val weekday = Math.floorMod(n + 3, 7L)
            if (weekday >= 5) {
                val saturday = n - (weekday - 5)
                sums[saturday] = (sums[saturday] ?: 0L) + (dayMs[d] ?: 0L)
            }
        }
        sums.values.maxOrNull() ?: 0L
    }

    val listenedNewYear: Boolean = days.any { it.second.endsWith("-01-01") }

    /** Listened on the same date as your first listen day, in a later year. */
    val listenedAnniversary: Boolean = days.firstOrNull()?.second?.let { first ->
        days.any { it.second.substring(4) == first.substring(4) && it.second.substring(0, 4) > first.substring(0, 4) }
    } ?: false

    fun hours(range: IntRange): Long = range.sumOf { hourMs[it] ?: 0L }

    companion object {
        fun epochDay(day: String): Long? {
            val p = day.split('-').mapNotNull { it.toIntOrNull() }
            if (p.size != 3) return null
            val c = GregorianCalendar(TimeZone.getTimeZone("UTC"))
            c.clear()
            c.set(p[0], p[1] - 1, p[2])
            return Math.floorDiv(c.timeInMillis, 86_400_000L)
        }
    }
}

class Achievement(
    val id: String,
    val title: String,
    val how: String,
    val group: AchievementGroup,
    val target: Long = 1,
    val kind: AchievementKind = AchievementKind.Auto,
    val unit: AchievementUnit = AchievementUnit.Count,
    val value: (Facts) -> Long = { 0L },
)

object AchievementRules {
    const val COMPLETIONIST = "completionist"
    private const val HOUR = 3_600_000L
    private const val MINUTE = 60_000L

    private fun yes(b: Boolean) = if (b) 1L else 0L

    private fun count(id: String, title: String, how: String, group: AchievementGroup, target: Long, value: (Facts) -> Long) =
        Achievement(id, title, how, group, target, value = value)

    private fun hours(id: String, title: String, how: String, group: AchievementGroup, h: Long, value: (Facts) -> Long) =
        Achievement(id, title, how, group, h * HOUR, unit = AchievementUnit.Hours, value = value)

    private fun once(id: String, title: String, how: String, group: AchievementGroup, done: (Facts) -> Boolean) =
        Achievement(id, title, how, group, value = { yes(done(it)) })

    private fun soon(id: String, title: String, how: String, group: AchievementGroup) =
        Achievement(id, title, how, group, kind = AchievementKind.Soon)

    private fun owner(id: String, title: String, how: String) =
        Achievement(id, title, how, AchievementGroup.Rare, kind = AchievementKind.Owner)

    val all: List<Achievement> = listOf(
            count("first_beat", "First Beat", "Play your first song", AchievementGroup.Listening, 1) { it.plays },
            hours("warm_up", "Warm Up", "Listen for 1 hour", AchievementGroup.Listening, 1) { it.listenMs },
            hours("music_addict", "Music Addict", "Listen for 100 hours", AchievementGroup.Listening, 100) { it.listenMs },
            hours("legend_ears", "Legend Ears", "Listen for 1,000 hours", AchievementGroup.Listening, 1000) { it.listenMs },
            count("century", "Century", "Play 100 songs", AchievementGroup.Listening, 100) { it.plays },
            soon("full_album", "Full Album", "Finish a whole album", AchievementGroup.Listening),

            count("week_vibe", "Week Vibe", "Listen 7 days in a row", AchievementGroup.Streak, 7) { it.longestStreak },
            count("monthly_groove", "Monthly Groove", "Listen 30 days in a row", AchievementGroup.Streak, 30) { it.longestStreak },
            count("year_of_sound", "Year of Sound", "Listen on 365 days in total", AchievementGroup.Streak, 365) { it.totalDays },
            once("welcome_back", "Welcome Back", "Return after 30 days away", AchievementGroup.Streak) { it.longestBreakDays >= 30 },

            once("night_owl", "Night Owl", "Listen after midnight", AchievementGroup.Time) { it.hours(0..3) >= MINUTE },
            once("early_bird", "Early Bird", "Listen between 4 and 6 am", AchievementGroup.Time) { it.hours(4..5) >= MINUTE },
            hours("weekend_warrior", "Weekend Warrior", "5 hours in one weekend", AchievementGroup.Time, 5) { it.bestWeekendMs },
            once("new_year_beat", "New Year Beat", "Play music on 1 January", AchievementGroup.Time) { it.listenedNewYear },

            count("explorer", "Explorer", "Play 10 different artists", AchievementGroup.Discovery, 10) { it.artists },
            soon("genre_hopper", "Genre Hopper", "5 genres in one day", AchievementGroup.Discovery),
            soon("hidden_gem", "Hidden Gem", "Play a little-known song", AchievementGroup.Discovery),
            soon("time_traveller", "Time Traveller", "Songs from 5 decades", AchievementGroup.Discovery),
            soon("world_tour", "World Tour", "Songs in 5 languages", AchievementGroup.Discovery),

            count("superfan", "Superfan", "50 plays of one artist", AchievementGroup.Loyalty, 50) { it.topArtistPlays },
            count("on_repeat", "On Repeat", "Play one song 10 times", AchievementGroup.Loyalty, 10) { it.topSongPlays },
            once("old_friend", "Old Friend", "Replay a song after 6 months", AchievementGroup.Loyalty) { it.longestReplayGapDays >= 180 },

            count("first_love", "First Love", "Like your first song", AchievementGroup.Library, 1) { it.favourites },
            count("heart_collector", "Heart Collector", "Like 100 songs", AchievementGroup.Library, 100) { it.favourites },
            count("curator", "Curator", "Make your first playlist", AchievementGroup.Library, 1) { it.ownPlaylists },
            count("playlist_master", "Playlist Master", "Make 10 playlists", AchievementGroup.Library, 10) { it.ownPlaylists },
            count("big_mover", "Big Mover", "Import a playlist", AchievementGroup.Library, 1) { it.importedPlaylists },
            count("offline_ready", "Offline Ready", "Play 50 songs from your phone", AchievementGroup.Library, 50) { it.localSongsPlayed },

            once("share_the_vibe", "Share the Vibe", "Share your first song", AchievementGroup.Social) { it.sharedSong },
            count("better_together", "Better Together", "Be in a Blend with a friend", AchievementGroup.Social, 2) { it.blendMembers },
            count("full_house", "Full House", "Blend with 8 members", AchievementGroup.Social, 8) { it.blendMembers },
            count("taste_twin", "Taste Twin", "Reach a 90% Blend match", AchievementGroup.Social, 90) { it.bestMatch },

            once("witching_hour", "Witching Hour", "Play a song at 3 am", AchievementGroup.Secret) { it.hours(3..3) >= MINUTE / 2 },
            once("birthday_tune", "Birthday Tune", "Listen on your Chord anniversary", AchievementGroup.Secret) { it.listenedAnniversary },
            soon("loop_master", "Loop Master", "One album 3 times in a day", AchievementGroup.Secret),

            owner("early_supporter", "Early Supporter", "Given by the owner to early users"),
            owner("bug_hunter", "Bug Hunter", "Given by the owner for a real bug report"),
            Achievement(COMPLETIONIST, "Completionist", "Unlock every achievement the app can track", AchievementGroup.Rare),
    )

    val byId: Map<String, Achievement> = all.associateBy { it.id }

    /** Everything Completionist asks for: not itself, not owner gifts, not "soon". */
    val trackable: List<Achievement> = all.filter { it.kind == AchievementKind.Auto && it.id != COMPLETIONIST }

    /** Progress now, 0..target. */
    fun progress(a: Achievement, facts: Facts, unlocked: Set<String>): Long = when {
        a.id == COMPLETIONIST -> trackable.count { it.id in unlocked }.toLong()
        else -> a.value(facts).coerceIn(0, a.target)
    }

    fun target(a: Achievement): Long = if (a.id == COMPLETIONIST) trackable.size.toLong() else a.target

    /** Ids that are earned now and were not unlocked before. */
    fun newlyEarned(facts: Facts, unlocked: Set<String>): List<String> {
        val fresh = trackable.filter { it.id !in unlocked && it.value(facts) >= it.target }.map { it.id }.toMutableList()
        val after = unlocked + fresh
        if (COMPLETIONIST !in after && trackable.all { it.id in after }) fresh += COMPLETIONIST
        return fresh
    }
}
