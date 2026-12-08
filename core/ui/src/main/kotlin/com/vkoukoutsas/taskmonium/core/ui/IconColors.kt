package com.vkoukoutsas.taskmonium.core.ui

import android.content.pm.PackageManager
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * TODAY-06: the colour of an app's slice, worked out on the device from its launcher icon and cached per package.
 * Null while loading, and for an uninstalled app or an icon without a clear colour (the chart then uses a neutral).
 */
@Composable
fun rememberAppIconColor(packageName: String): Int? {
    val context = LocalContext.current
    val inPreview = LocalInspectionMode.current
    val color by produceState(initialValue = IconColorCache[packageName]?.takeIf { it != NO_COLOR }, packageName) {
        if (inPreview) return@produceState
        val cached = IconColorCache[packageName]
        value = if (cached != null) {
            cached.takeIf { it != NO_COLOR }
        } else {
            withContext(Dispatchers.Default) {
                val pixels = try {
                    val bitmap = context.packageManager.getApplicationIcon(packageName).toBitmap(SAMPLE_PX, SAMPLE_PX)
                    IntArray(SAMPLE_PX * SAMPLE_PX).also {
                        bitmap.getPixels(it, 0, SAMPLE_PX, 0, 0, SAMPLE_PX, SAMPLE_PX)
                    }
                } catch (_: PackageManager.NameNotFoundException) {
                    null
                }
                val derived = pixels?.let(IconColors::dominant)
                IconColorCache.put(packageName, derived ?: NO_COLOR)
                derived
            }
        }
    }
    return color
}

/** Pure colour maths for TODAY-06 (no Android types, so it runs in plain JVM tests). Colours are ARGB ints. */
@Suppress("MagicNumber", "TooManyFunctions", "LoopWithTooManyJumpStatements") // bit-level ARGB and HSV maths
object IconColors {
    /**
     * The icon's dominant colour: opaque, clearly coloured pixels are binned by hue (weighted by saturation) and the
     * strongest bin is averaged. Icons with no coloured pixels (black, white or grey) fall back to the average of
     * their opaque pixels; fully transparent input gives null.
     */
    fun dominant(pixels: IntArray): Int? {
        val bins = Array(HUE_BINS) { DoubleArray(BIN_FIELDS) }
        var opaque = 0
        var sumR = 0L
        var sumG = 0L
        var sumB = 0L
        for (p in pixels) {
            if (alpha(p) < MIN_ALPHA) continue
            val r = red(p)
            val g = green(p)
            val b = blue(p)
            opaque++
            sumR += r
            sumG += g
            sumB += b
            val maxC = max(r, max(g, b))
            val minC = min(r, min(g, b))
            val value = maxC / CHANNEL
            val saturation = if (maxC == 0) 0.0 else (maxC - minC).toDouble() / maxC
            if (saturation < MIN_SATURATION || value < MIN_VALUE) continue
            val bin = bins[(hue(r, g, b, maxC, minC) / DEGREES * HUE_BINS).toInt().coerceIn(0, HUE_BINS - 1)]
            bin[0] += saturation
            bin[1] += r * saturation
            bin[2] += g * saturation
            bin[3] += b * saturation
        }
        if (opaque == 0) return null
        val best = bins.maxBy { it[0] }
        return if (best[0] > 0) {
            argb(best[1] / best[0], best[2] / best[0], best[3] / best[0])
        } else {
            argb(sumR.toDouble() / opaque, sumG.toDouble() / opaque, sumB.toDouble() / opaque)
        }
    }

    /** WCAG 2 relative luminance (0 black … 1 white). */
    fun luminance(color: Int): Double {
        fun channel(c: Int): Double {
            val s = c / CHANNEL
            return if (s <=
                SRGB_LINEAR_LIMIT
            ) {
                s / SRGB_LINEAR_DIVISOR
            } else {
                ((s + SRGB_OFFSET) / SRGB_SCALE).pow(SRGB_GAMMA)
            }
        }
        return RED_WEIGHT * channel(red(color)) + GREEN_WEIGHT * channel(green(color)) +
            BLUE_WEIGHT * channel(blue(color))
    }

    /** WCAG 2 contrast ratio (1 … 21). */
    fun contrast(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + CONTRAST_OFFSET) / (min(la, lb) + CONTRAST_OFFSET)
    }

    /**
     * [color] moved towards black (on a light [background]) or white (on a dark one) in small steps until it has at
     * least [minContrast] against [background]: WCAG 1.4.11 asks 3:1 for chart graphics. The hue stays.
     */
    fun readableOn(color: Int, background: Int, minContrast: Double = MIN_GRAPHIC_CONTRAST): Int {
        val target = if (luminance(background) > HALF) BLACK else WHITE
        var current = opaque(color)
        var step = 0
        while (contrast(current, background) < minContrast && step < MAX_STEPS) {
            step++
            current = blend(opaque(color), target, step / MAX_STEPS.toDouble())
        }
        return current
    }

    private fun blend(from: Int, to: Int, amount: Double): Int = argb(
        red(from) + (red(to) - red(from)) * amount,
        green(from) + (green(to) - green(from)) * amount,
        blue(from) + (blue(to) - blue(from)) * amount,
    )

    private fun hue(r: Int, g: Int, b: Int, maxC: Int, minC: Int): Double {
        val d = (maxC - minC).toDouble()
        if (d == 0.0) return 0.0
        val h = when (maxC) {
            r -> ((g - b) / d).mod(HUE_SECTORS)
            g -> (b - r) / d + 2
            else -> (r - g) / d + 4
        }
        return h * SECTOR_DEGREES
    }

    private fun opaque(color: Int): Int = color or OPAQUE

    private fun argb(r: Double, g: Double, b: Double): Int =
        OPAQUE or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)

    private fun channel(value: Double): Int = value.roundToInt().coerceIn(0, 255)

    private fun alpha(c: Int) = (c ushr 24) and 0xFF
    private fun red(c: Int) = (c shr 16) and 0xFF
    private fun green(c: Int) = (c shr 8) and 0xFF
    private fun blue(c: Int) = c and 0xFF

    private const val HUE_BINS = 12
    private const val BIN_FIELDS = 4
    private const val MIN_ALPHA = 128
    private const val MIN_SATURATION = 0.25
    private const val MIN_VALUE = 0.2
    private const val CHANNEL = 255.0
    private const val DEGREES = 360.0
    private const val HUE_SECTORS = 6.0
    private const val SECTOR_DEGREES = 60.0
    private const val SRGB_LINEAR_LIMIT = 0.03928
    private const val SRGB_LINEAR_DIVISOR = 12.92
    private const val SRGB_OFFSET = 0.055
    private const val SRGB_SCALE = 1.055
    private const val SRGB_GAMMA = 2.4
    private const val RED_WEIGHT = 0.2126
    private const val GREEN_WEIGHT = 0.7152
    private const val BLUE_WEIGHT = 0.0722
    private const val CONTRAST_OFFSET = 0.05
    private const val HALF = 0.5
    private const val MAX_STEPS = 20
    const val MIN_GRAPHIC_CONTRAST = 3.0
    private const val OPAQUE = -0x1000000
    private const val BLACK = -0x1000000
    private const val WHITE = -0x1
}

/** Derived colours by package; [NO_COLOR] remembers "nothing usable" so it isn't decoded again. */
private object IconColorCache : LruCache<String, Int>(ICON_COLOR_CACHE_ENTRIES)

private const val NO_COLOR = 0
private const val SAMPLE_PX = 48
private const val ICON_COLOR_CACHE_ENTRIES = 512
