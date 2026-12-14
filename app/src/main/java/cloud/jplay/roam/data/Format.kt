package cloud.jplay.roam.data

/** m:ss or h:mm:ss from milliseconds. */
fun formatTime(ms: Double): String {
    val s = (ms.coerceAtLeast(0.0) / 1000).toLong()
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = (s % 60).toString().padStart(2, '0')
    return if (h > 0) "$h:${m.toString().padStart(2, '0')}:$sec" else "$m:$sec"
}

fun formatSeconds(s: Double) = formatTime(s * 1000)

fun lengthLabel(min: Int): String = when {
    min < 60 -> "$min minutes"
    min == 60 -> "1 hour"
    else -> {
        val h = min / 60.0
        val txt = if (h % 1.0 == 0.0) h.toInt().toString() else String.format(java.util.Locale.US, "%.1f", h)
        "$txt hours"
    }
}

private fun list(xs: List<String>) = when {
    xs.size <= 1 -> xs.firstOrNull() ?: ""
    else -> xs.dropLast(1).joinToString(", ") + " and " + xs.last()
}

private fun orList(xs: List<String>) = when {
    xs.size <= 1 -> xs.firstOrNull() ?: ""
    else -> xs.dropLast(1).joinToString(", ") + " or " + xs.last()
}

/** The mix rules in one plain sentence (same wording as the web builder). */
fun describeRules(r: MixRules, seedName: String = ""): String {
    val what = when {
        r.start == "artists" && r.artists.isNotEmpty() ->
            list(r.artists.map { it.name }) + if (r.adventure == "familiar") "" else " and similar artists"
        r.start == "genres" && r.genres.isNotEmpty() -> orList(r.genres)
        r.start == "moods" && r.moods.isNotEmpty() -> orList(r.moods).lowercase() + " songs"
        r.start == "favourites" -> "your favourites"
        r.start == "track" -> "songs like ${seedName.ifEmpty { "one song" }}"
        r.start == "album" -> "music like ${seedName.ifEmpty { "one album" }}"
        else -> "anything in your library"
    }
    val era = if (r.decades.isNotEmpty()) ", from the " + list(r.decades.sorted().map { "${it}s" }) else ""
    val how = when (r.adventure) {
        "familiar" -> "mostly songs you know"
        "discover" -> "mostly songs new to you"
        else -> "a mix of known and new"
    }
    val extra = listOfNotNull(
        if (r.favouritesOnly) "only 4★ and up" else null,
        if (r.skipRecentDays > 0) "nothing you played in the last " + when (r.skipRecentDays) {
            1 -> "day"; 7 -> "week"; 30 -> "month"; else -> "${r.skipRecentDays} days"
        } else null,
        when (r.order) { "oldest" -> "oldest first"; "newest" -> "newest first"; else -> null },
    )
    return "About ${lengthLabel(r.minutes)} of $what$era: $how${if (extra.isNotEmpty()) ", " + extra.joinToString(", ") else ""}."
}

data class Preset(val id: String, val name: String, val blurb: String, val rules: MixRules)

val PRESETS = listOf(
    Preset("surprise", "Surprise me", "Anything from your library", MixRules(start = "surprise", adventure = "mix")),
    Preset("favourites", "Your favourites", "What you play and rate most", MixRules(start = "favourites", adventure = "familiar")),
    Preset("new", "Something new", "Songs you haven't played yet", MixRules(start = "surprise", adventure = "discover", skipRecentDays = 30)),
    Preset("timemachine", "Time machine", "Two hours, oldest to newest", MixRules(start = "surprise", order = "oldest", minutes = 120, perArtist = 2)),
)
