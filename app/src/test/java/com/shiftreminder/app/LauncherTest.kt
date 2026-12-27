package com.shiftreminder.app

import android.graphics.*
import android.graphics.drawable.AdaptiveIconDrawable
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class LauncherTest {
    @Test
    fun renderLauncherMasks() {
        val app = RuntimeEnvironment.getApplication()
        val icon = app.getDrawable(R.mipmap.ic_launcher) as AdaptiveIconDrawable
        val mono = checkNotNull(icon.monochrome)
        val output = File("build/screens/icons").apply { mkdirs() }
        fun render(size: Int, shape: String, dest: String) {
            val image = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(image)
            val factor = size / 72f
            val radius = if (shape == "round") 36f else 16f
            val inset = -size / 4
            val layers =
                if (shape == "mono") listOf(mono) else listOf(icon.background!!, icon.foreground!!)
            if (shape == "mono") canvas.drawColor(Color.rgb(206, 229, 255))
            layers.forEach { drawable ->
                drawable.setBounds(inset, inset, size - inset, size - inset)
                if (shape == "mono") drawable.setTint(Color.rgb(25, 55, 92))
                drawable.draw(canvas)
            }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.shader = BitmapShader(image, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val final = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            Canvas(final)
                .drawRoundRect(
                    0f,
                    0f,
                    size.toFloat(),
                    size.toFloat(),
                    radius * factor,
                    radius * factor,
                    paint,
                )
            File(output, dest + ".png").outputStream().use {
                final.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            check(final.getPixel(0, 0) == Color.TRANSPARENT)
            // The calendar body, dial cutout and hands must all survive launcher masking.
            val body = final.getPixel(size * 19 / 72, size * 40 / 72)
            val dial = final.getPixel(size * 29 / 72, size * 40 / 72)
            val hands = final.getPixel(size / 2, size * 36 / 72)
            check(Color.red(dial) - Color.red(body) > 75)
            check(Color.red(dial) - Color.red(hands) > 75)
        }
        for (shape in listOf("square", "round", "mono")) render(512, shape, shape)
        for ((dpi, size) in
            mapOf("mdpi" to 48, "hdpi" to 72, "xhdpi" to 96, "xxhdpi" to 144, "xxxhdpi" to 192)) {
            render(size, "square", dpi)
            render(size, "round", "round-" + dpi)
        }
    }
}
