package dev.dyzjct.kura.system.render.newfont

import dev.dyzjct.kura.Kura
import java.awt.Font
import java.awt.FontFormatException
import java.io.IOException

object FontRenderers {
    lateinit var default: FontAdapter
    lateinit var lexend: FontAdapter
    lateinit var jbMono: FontAdapter
    lateinit var icons: FontAdapter
    lateinit var never: FontAdapter
    lateinit var big_default: FontAdapter
    lateinit var mid_icons: FontAdapter
    lateinit var big_icons: FontAdapter
    lateinit var epsilon: FontAdapter

    val ui: FontAdapter
        get() = lexend

    fun createDefault(size: Float, name: String): RendererFontAdapter {
        return RendererFontAdapter(loadFont(name).deriveFont(Font.BOLD, size * 2), size * 2)
    }

    fun createIcons(size: Float): RendererFontAdapter {
        return RendererFontAdapter(loadFont("icons").deriveFont(Font.PLAIN, size * 2), size * 2)
    }

    private fun loadFont(name: String): Font {
        try {
            val stream = Kura::class.java.classLoader.getResourceAsStream("$name.ttf")
            if (stream != null) {
                return stream.use { Font.createFont(Font.TRUETYPE_FONT, it) }
            }
            Kura.logger.warn("Missing font $name.ttf, using system font")
        } catch (e: IOException) {
            Kura.logger.warn("Failed to read font $name.ttf, using system font", e)
        } catch (e: FontFormatException) {
            Kura.logger.warn("Invalid font $name.ttf, using system font", e)
        }
        return Font(Font.SANS_SERIF, Font.PLAIN, 1)
    }
}
