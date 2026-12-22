package com.quillandcell.den64.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quillandcell.den64.data.Game
import com.quillandcell.den64.data.crcKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Short region badge from the header's region code. */
fun regionBadge(code: String): String = when (code.firstOrNull()) {
    'E', 'N' -> "USA"
    'J' -> "JPN"
    'P', 'D', 'F', 'H', 'I', 'S', 'U', 'W', 'X', 'Y', 'Z', 'L' -> "EUR"
    'A' -> "ALL"
    'B' -> "BRA"
    'C' -> "CHN"
    'K' -> "KOR"
    else -> ""
}

/**
 * A game's cover: the picture the player chose, one of their own pictures matched by file
 * name (see CoverMatcher), a cover downloaded on request (see OnlineCovers), or an original
 * generated tile (colours derived from the ROM's CRC, so every game gets its own stable look).
 * We never ship box art inside the app.
 */
@Composable
fun GameCover(game: Game, modifier: Modifier = Modifier, titleSize: Int = 16, showBadge: Boolean = true) {
    val context = LocalContext.current
    // The picture the player chose wins; else one found in their cover folder / next to the ROM;
    // else a cover downloaded from libretro-thumbnails (if "Download cover art" is on).
    val coverVersion by OnlineCovers.version.collectAsState()
    val art by produceState<Bitmap?>(null, game.customArtUri, game.autoArtUri, game.crcKey, coverVersion) {
        value = withContext(Dispatchers.IO) {
            val uri = game.customArtUri ?: game.autoArtUri ?: OnlineCovers.uriFor(context, game)
            uri?.let { loadScaled(context, Uri.parse(it), 600) }
        }
    }
    Box(modifier.clip(RoundedCornerShape(12.dp))) {
        val bmp = art
        if (bmp != null) {
            Image(bmp.asImageBitmap(), contentDescription = game.displayTitle, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize())
        } else {
            val (a, b) = tileColors(game.crc1 xor game.crc2)
            Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(a, b)))) {
                Text(
                    game.displayTitle,
                    color = Color.White,
                    fontWeight = FontWeight.Black,
                    fontSize = titleSize.sp,
                    lineHeight = (titleSize + 3).sp,
                    textAlign = TextAlign.Center,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.Center).padding(12.dp),
                )
            }
        }
        val badge = regionBadge(game.regionCode)
        if (showBadge && badge.isNotEmpty()) {
            Text(
                badge, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                    .background(Color(0x99000000), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

private fun tileColors(seed: Long): Pair<Color, Color> {
    val hue = ((seed ushr 3) % 360).toFloat()
    val hue2 = (hue + 40f + ((seed ushr 11) % 60)) % 360f
    return Color.hsv(hue, 0.55f, 0.55f) to Color.hsv(hue2, 0.65f, 0.28f)
}

/** Decodes a picture at roughly [maxPx] on its long side (covers can be huge camera photos). */
private fun loadScaled(context: Context, uri: Uri, maxPx: Int): Bitmap? = runCatching {
    val r = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    r.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxPx) sample *= 2
    r.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
}.getOrNull()
