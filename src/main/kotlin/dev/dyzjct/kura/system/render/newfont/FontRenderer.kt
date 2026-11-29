package dev.dyzjct.kura.system.render.newfont

import dev.dyzjct.kura.Kura
import dev.dyzjct.kura.module.modules.client.UiSetting
import dev.dyzjct.kura.util.math.MathUtils.roundToDecimal
import org.joml.Matrix3x2fStack
import dev.dyzjct.kura.system.render.graphic.Render2DEngine
import net.minecraft.util.Util
import java.awt.Color
import java.awt.Font
import java.awt.font.FontRenderContext
import java.awt.geom.AffineTransform
import java.util.*
import java.util.concurrent.ConcurrentHashMap

class FontRenderer(val f: Font, val size: Int) {
    //TODO Find A Better Font To Replace Current Candy-Mono Font
    private val fallbackFont = Font.createFont(
        Font.TRUETYPE_FONT, Objects.requireNonNull(
            Kura::class.java.classLoader.getResourceAsStream("chinese.ttf")
        )
    ).deriveFont(Font.PLAIN, size.toFloat())
    private val glyphMap: MutableMap<Char, Glyph> = ConcurrentHashMap()
    val fontHeight: Float
    val visualHeight: Float

    init {
        init()
        fontHeight = glyphMap.values
            .stream()
            .max(Comparator.comparingDouble { it.dimensions.height })
            .orElseThrow().dimensions.height.toFloat() * 0.25f
        val lineMetrics = f.getLineMetrics("ABCabc中", FontRenderContext(AffineTransform(), true, true))
        val metricsHeight = (lineMetrics.ascent + lineMetrics.descent) * 0.25f
        visualHeight = if (metricsHeight > 0f) metricsHeight else fontHeight
    }

    fun init() {
        val chars = "ABCabc 123+-".toCharArray()
        for (aChar in chars) {
            val glyph = Glyph(aChar, f, fallbackFont)
            glyphMap[aChar] = glyph
        }
    }

    fun drawString(matrices: Matrix3x2fStack, s: String, x: Float, y: Float, r: Float, g: Float, b: Float, a: Float) {
        val roundedX = roundToDecimal(x.toDouble(), 1).toFloat()
        val roundedY = roundToDecimal(y.toDouble(), 1).toFloat()
        var r1 = r
        var g1 = g
        var b1 = b
        var isInSelector = false
        if (s.isEmpty()) return
        matrices.pushMatrix()
        try {
            matrices.translate(roundedX, roundedY)
            matrices.scale(0.25f, 0.25f)
            for (c in s.toCharArray()) {
                if (isInSelector) {
                    val upper = c.uppercaseChar()
                    val color = colorMap[upper]
                    if (upper == 'R') {
                        r1 = r
                        g1 = g
                        b1 = b
                    } else if (color != null) {
                        r1 = (color shr 16 and 255) / 255f
                        g1 = (color shr 8 and 255) / 255f
                        b1 = (color and 255) / 255f
                    }
                    isInSelector = false
                    continue
                }
                if (c == '§') {
                    isInSelector = true
                    continue
                }
                val prevWidth = drawChar(matrices, c, Color(r1, g1, b1, a).rgb)
                matrices.translate(prevWidth.toFloat(), 0f)
            }
        } finally {
            matrices.popMatrix()
        }
    }

    fun drawGradientString(matrices: Matrix3x2fStack, s: String, x: Float, y: Float, offset: Int) {
        val roundedX = roundToDecimal(x.toDouble(), 1).toFloat()
        val roundedY = roundToDecimal(y.toDouble(), 1).toFloat()
        if (s.isEmpty()) return
        matrices.pushMatrix()
        try {
            matrices.translate(roundedX, roundedY)
            matrices.scale(0.25f, 0.25f)
            for ((num, c) in stripControlCodes(s).withIndex()) {
                val color = UiSetting.getAccentColor(num * offset).rgb
                val prevWidth = drawChar(matrices, c, color or 0xFF000000.toInt())
                matrices.translate(prevWidth.toFloat(), 0f)
            }
        } finally {
            matrices.popMatrix()
        }
    }

    private fun stripControlCodes(`in`: String): String {
        val s = `in`.toCharArray()
        val out = StringBuilder()
        var i = 0
        while (i < s.size) {
            val current = s[i]
            if (current == '§') {
                i++
                i++
                continue
            }
            out.append(current)
            i++
        }
        return out.toString()
    }

    fun getStringWidth(text: String): Float {
        var wid = 0f
        for (c in stripControlCodes(text).toCharArray()) {
            val g = glyphMap.computeIfAbsent(c) { Glyph(it, f, fallbackFont) }
            wid += g.dimensions.width.toFloat()
        }
        return wid * 0.25f
    }

    fun trimStringToWidth(t: String, maxWidth: Float): String {
        val sb = StringBuilder()
        for (c in t.toCharArray()) {
            if (getStringWidth(sb.toString() + c) > maxWidth) {
                return sb.toString()
            }
            sb.append(c)
        }
        return sb.toString()
    }

    fun drawCenteredString(
        matrices: Matrix3x2fStack,
        s: String,
        x: Float,
        y: Float,
        r: Float,
        g: Float,
        b: Float,
        a: Float
    ) {
        drawString(matrices, s, x - getStringWidth(s) / 2f, y, r, g, b, a)
    }

    private fun drawChar(
        matrices: Matrix3x2fStack,
        c: Char,
        color: Int
    ): Double {
        val glyph = glyphMap.computeIfAbsent(c) { character: Char -> Glyph(character, f, fallbackFont) }
        val height = glyph.dimensions.height.toFloat()
        val width = glyph.dimensions.width.toFloat()
        if (!c.isWhitespace() && width > 0f && height > 0f) {
            Render2DEngine.renderTextureRect(
                matrices, glyph.imageTex, 0f, 0f, width, height, 0f, 0f,
                1f, 1f, 1f, 1f, color, color, color, color
            )
        }
        return width.toDouble()
    }

    companion object {
        private val colorMap = Util.make<Map<Char, Int>> {
            val ci: MutableMap<Char, Int> = HashMap()
            ci['0'] = 0x000000
            ci['1'] = 0x0000AA
            ci['2'] = 0x00AA00
            ci['3'] = 0x00AAAA
            ci['4'] = 0xAA0000
            ci['5'] = 0xAA00AA
            ci['6'] = 0xFFAA00
            ci['7'] = 0xAAAAAA
            ci['8'] = 0x555555
            ci['9'] = 0x5555FF
            ci['A'] = 0x55FF55
            ci['B'] = 0x55FFFF
            ci['C'] = 0xFF5555
            ci['D'] = 0xFF55FF
            ci['E'] = 0xFFFF55
            ci['F'] = 0xFFFFFF
            ci
        }
    }
}
