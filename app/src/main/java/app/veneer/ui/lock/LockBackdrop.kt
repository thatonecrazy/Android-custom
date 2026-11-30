package app.veneer.ui.lock

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.view.WindowManager
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.scale
import app.veneer.system.WidgetPhotos
import kotlin.math.roundToInt

/**
 * What's behind the lock screen player. [transparency] runs from 0 (solid dark, nothing behind
 * shows) to 1 (the background fully visible). [picture] is a picture picked in Veneer, already
 * blurred when blur is on; without one, the wallpaper Android shows behind the window is the
 * background.
 */
data class LockBackdrop(val transparency: Float = 0f, val picture: ImageBitmap? = null)

object LockBackdrops {

    /** Whether this phone can blur the wallpaper behind a window right now (Android 12 and newer, not in power saving). */
    fun windowBlurAvailable(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 31 && runCatching { context.getSystemService(WindowManager::class.java)?.isCrossWindowBlurEnabled == true }.getOrDefault(false)

    /** The picked picture, sharp or blurred, sized for the screen. */
    fun load(context: Context, name: String, blur: Boolean): ImageBitmap? {
        val picture = WidgetPhotos.load(context, name, if (blur) 640 else 1600) ?: return null
        if (!blur) return picture
        return softBlur(picture.asAndroidBitmap()).asImageBitmap()
    }

    /**
     * A soft, blurred copy of [source]: scaled down, then box-blurred three times each way (which
     * comes out close to a Gaussian blur). Plain pixel math, so it looks the same on every phone.
     */
    fun softBlur(source: Bitmap, width: Int = 160, radius: Int = 4, passes: Int = 3): Bitmap {
        val w = width.coerceAtMost(source.width).coerceAtLeast(1)
        val h = (source.height * w.toFloat() / source.width).roundToInt().coerceAtLeast(1)
        val small = source.scale(w, h, filter = true).let { if (it.config == Bitmap.Config.ARGB_8888 && it.isMutable) it else it.copy(Bitmap.Config.ARGB_8888, true) }
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        val spare = IntArray(w * h)
        repeat(passes) {
            boxPass(pixels, spare, w, h, radius, horizontal = true)
            boxPass(spare, pixels, w, h, radius, horizontal = false)
        }
        small.setPixels(pixels, 0, w, 0, 0, w, h)
        return small
    }

    /** One pass of a moving-average blur along every row (or column), with the edges held. */
    private fun boxPass(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val lines = if (horizontal) h else w
        val length = if (horizontal) w else h
        val size = 2 * r + 1
        for (line in 0 until lines) {
            fun at(i: Int): Int {
                val c = i.coerceIn(0, length - 1)
                return if (horizontal) src[line * w + c] else src[c * w + line]
            }
            var a = 0
            var red = 0
            var green = 0
            var blue = 0
            for (i in -r..r) {
                val p = at(i)
                a += p ushr 24
                red += (p shr 16) and 0xFF
                green += (p shr 8) and 0xFF
                blue += p and 0xFF
            }
            for (i in 0 until length) {
                val index = if (horizontal) line * w + i else i * w + line
                dst[index] = ((a / size) shl 24) or ((red / size) shl 16) or ((green / size) shl 8) or (blue / size)
                val out = at(i - r)
                val next = at(i + r + 1)
                a += (next ushr 24) - (out ushr 24)
                red += ((next shr 16) and 0xFF) - ((out shr 16) and 0xFF)
                green += ((next shr 8) and 0xFF) - ((out shr 8) and 0xFF)
                blue += (next and 0xFF) - (out and 0xFF)
            }
        }
    }
}
