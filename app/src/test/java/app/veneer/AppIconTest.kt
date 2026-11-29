package app.veneer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/** The Lily Island app icon: a full-color adaptive icon, and a one-color version for themed icons. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "xxhdpi")
class AppIconTest {

    private val app: VeneerApp = ApplicationProvider.getApplicationContext()

    private fun save(bitmap: Bitmap, name: String) {
        val dir = System.getProperty("screenshots.dir") ?: return
        File(dir).mkdirs()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun pixels(b: Bitmap) = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }

    @Test
    fun theIconIsTheLilyIslandAdaptiveIcon() {
        for (res in listOf(R.mipmap.ic_launcher, R.mipmap.ic_launcher_round)) {
            val icon = ContextCompat.getDrawable(app, res)
            assertTrue("adaptive icon", icon is AdaptiveIconDrawable)
            icon as AdaptiveIconDrawable
            assertNotNull("a one-color layer for themed icons", icon.monochrome)
        }
        val icon = ContextCompat.getDrawable(app, R.mipmap.ic_launcher) as AdaptiveIconDrawable
        val size = 432
        val full = createBitmap(size, size)
        icon.setBounds(0, 0, size, size)
        icon.draw(Canvas(full))
        save(full, "app-icon")
        val px = pixels(full)
        // The dark background, the red lily and the black pill are all there.
        assertTrue(px.any { Color.red(it) > 230 && Color.green(it) in 50..110 && Color.blue(it) in 50..110 && Color.alpha(it) > 200 })
        assertTrue(px.any { Color.red(it) in 15..30 && Color.green(it) in 15..30 && Color.blue(it) in 20..40 })
        assertTrue(px.any { Color.red(it) < 8 && Color.green(it) < 8 && Color.blue(it) < 8 && Color.alpha(it) > 250 })

        // Themed icons: the one-color layer, tinted, on a soft background, as Android draws them.
        val themed = createBitmap(size, size)
        val canvas = Canvas(themed)
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE3DDFF.toInt() })
        val mono = icon.monochrome!!.mutate()
        mono.colorFilter = PorterDuffColorFilter(0xFF2A1F5C.toInt(), PorterDuff.Mode.SRC_IN)
        // Adaptive layers are 108 dp with the middle 72 dp showing, so draw them a quarter larger on each side.
        mono.setBounds(-size / 4, -size / 4, size + size / 4, size + size / 4)
        mono.draw(canvas)
        save(themed, "app-icon-themed")
        val tinted = pixels(themed).count { it == 0xFF2A1F5C.toInt() || (Color.red(it) < 70 && Color.blue(it) in 60..120) }
        assertTrue("the lily and the pill in one color", tinted > 2_000)
    }
}
