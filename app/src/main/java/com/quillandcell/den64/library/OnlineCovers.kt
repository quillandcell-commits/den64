package com.quillandcell.den64.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import com.quillandcell.den64.data.Game
import com.quillandcell.den64.data.crcKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Optional cover art from the libretro-thumbnails collection (the same open box-art set RetroArch
 * uses), fetched only when the player has "Download cover art" on.
 *
 * Matching: the cartridge's own ID code and revision from its header (e.g. "NSME", rev 0) are looked
 * up in assets/covernames.tsv, a table built from the No-Intro name list in libretro-database
 * (tools/gen_covernames.py). If that misses, a cleaned-up file name is tried.
 *
 * Privacy: the only thing that leaves the phone is the game's name inside an HTTPS image URL on
 * GitHub's servers (raw.githubusercontent.com). No accounts, no IDs, no analytics. Each picture is
 * saved in the app's own storage, so it downloads once and the library works offline afterwards.
 * Nothing else in Den64 uses the network (the Play licence check runs inside the Play Store app).
 */
object OnlineCovers {
    private const val BASE =
        "https://raw.githubusercontent.com/libretro-thumbnails/Nintendo_-_Nintendo_64/master/Named_Boxarts/"
    private const val MAX_BYTES = 3 * 1024 * 1024
    private const val MAX_PX = 640

    private val _version = MutableStateFlow(0)
    /** Bumped whenever covers are downloaded or cleared, so cover tiles reload. */
    val version: StateFlow<Int> = _version

    @Volatile private var names: Map<String, String>? = null

    private fun dir(context: Context) = File(context.filesDir, "covers").apply { mkdirs() }
    fun file(context: Context, game: Game) = File(dir(context), "${game.crcKey}.png")
    private fun missFile(context: Context, game: Game) = File(dir(context), "${game.crcKey}.miss")

    /** The downloaded cover for [game], if there is one. */
    fun uriFor(context: Context, game: Game): String? =
        file(context, game).takeIf { it.isFile && it.length() > 0 }?.let { Uri.fromFile(it).toString() }

    private fun names(context: Context): Map<String, String> = names ?: synchronized(this) {
        names ?: runCatching {
            context.assets.open("covernames.tsv").bufferedReader().useLines { lines ->
                lines.filter { it.isNotBlank() && !it.startsWith("#") }.mapNotNull { line ->
                    val p = line.split('\t')
                    if (p.size >= 3) "${p[0]}:${p[1]}" to p[2] else null
                }.toMap()
            }
        }.getOrDefault(emptyMap()).also { names = it }
    }

    /** No-Intro style names to try, best first (at most 3 requests per game). */
    fun candidates(context: Context, game: Game): List<String> {
        val table = names(context)
        val out = LinkedHashSet<String>()
        table["${game.gameCode}:${game.revision}"]?.let(out::add)
        table["${game.gameCode}:0"]?.let(out::add)
        val base = game.fileName.substringAfterLast('/').substringBeforeLast('.').trim()
        if (base.contains('(')) out.add(base) // already looks like a No-Intro name
        val clean = base.replace(Regex("""\([^)]*\)|\[[^\]]*]"""), "").replace('_', ' ').trim()
        val region = when (regionBadge(game.regionCode)) { "USA" -> "USA"; "EUR" -> "Europe"; "JPN" -> "Japan"; else -> null }
        if (clean.isNotEmpty() && region != null) out.add("$clean ($region)")
        return out.filter { it.isNotBlank() }.take(3)
    }

    /** libretro-thumbnails replaces these characters with '_' in file names. */
    private fun thumbName(name: String) = name.replace(Regex("""[&*/:`<>?\\|"]"""), "_")

    fun url(name: String): String =
        BASE + URLEncoder.encode(thumbName(name), "UTF-8").replace("+", "%20") + ".png"

    /** True if a download is sensible now: online, and Data Saver isn't blocking background data on a metered link. */
    fun networkOk(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false
        val metered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        return !(metered && cm.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED)
    }

    /**
     * Downloads covers for [games] that don't have one yet (skipping games with a picture the player
     * chose or one found in their own folders). [force] retries games that missed before.
     * @return number of new covers.
     */
    fun downloadMissing(
        context: Context,
        games: List<Game>,
        force: Boolean = false,
        shouldContinue: () -> Boolean = { true },
    ): Int {
        var got = 0
        for (game in games) {
            if (!shouldContinue()) break
            if (game.customArtUri != null || game.autoArtUri != null) continue
            val target = file(context, game)
            if (target.isFile && target.length() > 0) continue
            val miss = missFile(context, game)
            if (miss.exists() && !force) continue
            if (!networkOk(context)) break
            var found = false
            try {
                for (name in candidates(context, game)) {
                    if (!shouldContinue()) break
                    val bmp = fetch(url(name)) ?: continue
                    if (!shouldContinue()) { bmp.recycle(); break }
                    val tmp = File(target.parentFile, target.name + ".tmp")
                    tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    bmp.recycle()
                    tmp.renameTo(target)
                    miss.delete()
                    found = true; got++
                    _version.update { it + 1 }
                    break
                }
            } catch (e: IOException) {
                break // offline or server trouble: stop quietly, try again next time
            }
            if (!shouldContinue()) break
            if (!found) miss.writeText("")
        }
        return got
    }

    /** @return the picture, or null if there is none under that name (404). Throws on network errors. */
    private fun fetch(url: String): Bitmap? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000; readTimeout = 15_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Den64")
        }
        try {
            if (conn.responseCode == 404) return null
            if (conn.responseCode != 200) throw IOException("HTTP ${conn.responseCode}")
            val bytes = conn.inputStream.use { it.readNBytesCompat(MAX_BYTES) } ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0) return null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_PX) sample *= 2
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        } finally {
            conn.disconnect()
        }
    }

    private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray? {
        val buf = java.io.ByteArrayOutputStream()
        val chunk = ByteArray(16 * 1024)
        while (true) {
            val n = read(chunk)
            if (n < 0) break
            buf.write(chunk, 0, n)
            if (buf.size() > max) return null
        }
        return buf.toByteArray()
    }

    /** Deletes every downloaded cover (and the "nothing found" notes). */
    fun clear(context: Context): Int {
        val files = dir(context).listFiles().orEmpty()
        val n = files.count { it.name.endsWith(".png") }
        files.forEach { it.delete() }
        _version.update { it + 1 }
        return n
    }
}
