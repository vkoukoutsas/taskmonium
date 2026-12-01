package com.vkoukoutsas.taskmonium.core.ui

import android.content.pm.PackageManager
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The installed app's launcher icon, loaded off the main thread. Falls back to a generic icon for
 * uninstalled/invisible packages and in previews. Decoded icons are kept in a small process-wide cache (ARCH-11), so
 * rows scrolling back into view don't decode again or flash the generic icon.
 */
@Composable
fun AppIcon(packageName: String, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val context = LocalContext.current
    val inPreview = LocalInspectionMode.current
    val sizePx = with(androidx.compose.ui.platform.LocalDensity.current) { size.roundToPx() }
    val key = iconKey(packageName, sizePx)
    // The state outlives a key change, so the producer always sets the value for the current key.
    val icon by produceState(initialValue = IconCache[key], key) {
        if (inPreview) return@produceState
        value = IconCache[key] ?: withContext(Dispatchers.IO) {
            try {
                context.packageManager.getApplicationIcon(packageName).toBitmap(sizePx, sizePx).asImageBitmap()
                    .also { IconCache.put(key, it) }
            } catch (_: PackageManager.NameNotFoundException) {
                null
            }
        }
    }
    val bitmap = icon
    if (bitmap != null) {
        Image(bitmap = bitmap, contentDescription = null, modifier = modifier.size(size))
    } else {
        Icon(
            Icons.Filled.Android,
            contentDescription = null,
            modifier = modifier.size(size),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** ARCH-11: decoded launcher icons by package and pixel size, up to [ICON_CACHE_BYTES] (50–100 list icons). */
private object IconCache : LruCache<String, ImageBitmap>(ICON_CACHE_BYTES) {
    override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * BYTES_PER_PIXEL
}

private fun iconKey(packageName: String, sizePx: Int): String = "$packageName@$sizePx"

private const val ICON_CACHE_BYTES = 4 * 1024 * 1024
private const val BYTES_PER_PIXEL = 4
