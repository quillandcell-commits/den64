package com.quillandcell.den64.library

/**
 * Pairs games with cover pictures already on the player's device, by file name:
 * "Some Game (USA).z64" matches "Some Game (USA).png", and also "Some Game.jpg" (tags in
 * brackets ignored) or a picture named like the game's title. Works with ES-DE's
 * downloaded_media covers and with pictures kept next to the ROMs. Local only (downloads live in OnlineCovers).
 */
object CoverMatcher {
    val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp")

    data class GameKey(val id: Long, val fileName: String, val title: String)

    fun isImage(name: String) = name.substringAfterLast('.', "").lowercase() in IMAGE_EXTENSIONS

    /** "Some Game (USA) [!].z64" -> "some game (usa) [!]" (exact) */
    fun exactKey(fileName: String): String = fileName.substringBeforeLast('.').trim().lowercase()

    /** "Some Game (USA) [!].z64" -> "somegame" (loose: no brackets, no punctuation) */
    fun looseKey(name: String): String =
        name.substringBeforeLast('.').replace(Regex("""\([^)]*\)|\[[^\]]*]"""), "")
            .lowercase().filter { it.isLetterOrDigit() }

    /** @return game id -> image uri. Exact file-name matches win over loose ones. */
    fun match(games: List<GameKey>, images: List<Pair<String, String>>): Map<Long, String> {
        val exact = HashMap<String, String>()
        val loose = HashMap<String, String>()
        for ((name, uri) in images) {
            if (!isImage(name)) continue
            exact.putIfAbsent(exactKey(name), uri)
            looseKey(name).takeIf { it.isNotEmpty() }?.let { loose.putIfAbsent(it, uri) }
        }
        val out = HashMap<Long, String>()
        for (g in games) {
            val hit = exact[exactKey(g.fileName)]
                ?: loose[looseKey(g.fileName)]
                ?: looseKey(g.title).takeIf { it.isNotEmpty() }?.let { loose[it] }
            if (hit != null) out[g.id] = hit
        }
        return out
    }
}
