package dev.dyzjct.kura.gui.clickgui.component

import dev.dyzjct.kura.gui.clickgui.GuiScreen
import dev.dyzjct.kura.gui.clickgui.render.Alignment
import dev.dyzjct.kura.gui.clickgui.render.DrawDelegate
import dev.dyzjct.kura.gui.clickgui.render.DrawScope
import dev.dyzjct.kura.module.modules.client.UiSetting
import dev.dyzjct.kura.setting.DoubleSetting
import dev.dyzjct.kura.setting.FloatSetting
import dev.dyzjct.kura.setting.IntegerSetting
import dev.dyzjct.kura.setting.NumberSetting
import dev.dyzjct.kura.system.render.m3.M3Shapes
import dev.dyzjct.kura.system.render.m3.SpringSpec
import dev.dyzjct.kura.system.render.m3.SpringValue
import dev.dyzjct.kura.util.math.MathUtils
import com.mojang.blaze3d.platform.InputConstants

class NumberSlider<T : Number>(
    val numberSetting: NumberSetting<T>,
    private val screen: GuiScreen,
    override var x: Float,
    override var y: Float,
    override var width: Float,
    override var height: Float,
    override var drawDelegate: DrawDelegate
) : Component, Visible {
    private var dragging = false
    private val waitingForInput get() = screen.textInputOwner === this
    private var buffer = ""

    private val progressSpring = SpringValue(numberSetting.percent, { SpringSpec.spatialFast() }, epsilon = 0.0008f)
    private val dragSpring = SpringValue(0f, { SpringSpec.spatialBounce() }, epsilon = 0.002f)

    override fun isVisible(): Boolean {
        return numberSetting.isVisible()
    }

    override fun DrawScope.render(mouseX: Float, mouseY: Float) {
        val scheme = UiSetting.getM3Scheme()
        val hovering = isHovering(mouseX, mouseY)

        if (dragging) {
            val percent = ((mouseX - (x + 1.5f)) / (width - 3f).coerceAtLeast(1f)).coerceIn(0f, 1f)
            numberSetting.percent = percent
        }

        // Smooth spring chase even while clicking/dragging along the track
        val progress = progressSpring.animateTo(numberSetting.percent).coerceIn(0f, 1f)
        val activeLift = dragSpring.animateTo(if (dragging) 1f else if (hovering) 0.42f else 0f).coerceIn(0f, 1.25f)

        val topH = 11f
        val valueStr = when {
            waitingForInput -> "[${buffer.ifEmpty { "..." }}]"
            numberSetting is IntegerSetting -> numberSetting.value.toString()
            else -> MathUtils.round(numberSetting.value.toDouble(), 2).toString()
        }
        val valW = getTextWidth(valueStr)
        val valColor = M3Shapes.lerpColor(
            scheme.onSurfaceVariant,
            scheme.primary,
            if (waitingForInput) 1f else activeLift.coerceIn(0f, 1f)
        )

        drawText(
            valueStr,
            x + width - valW - 0.5f,
            y,
            valColor,
            horizontalAlignment = Alignment.START,
            verticalAlignment = Alignment.CENTER,
            containerWidth = valW,
            containerHeight = topH
        )

        val maxNameW = (width - valW - 4f).coerceAtLeast(16f)
        drawText(
            clipText(numberSetting.name, maxNameW),
            x + 0.5f,
            y,
            scheme.onSurface,
            horizontalAlignment = Alignment.START,
            verticalAlignment = Alignment.CENTER,
            containerWidth = maxNameW,
            containerHeight = topH
        )

        // Minimalist continuous hairline track + spring-blooming thumb
        val trackX = x + 2f
        val trackW = (width - 4f).coerceAtLeast(10f)
        val trackH = 2.4f + 0.5f * activeLift.coerceIn(0f, 1f)
        val trackCy = y + height - 4.2f
        val trackY = trackCy - trackH * 0.5f
        val thumbCx = trackX + trackW * progress

        drawPill(trackX, trackY, trackW, trackH, M3Shapes.withAlpha(scheme.surfaceContainerHighest, 200))

        val activeW = (thumbCx - trackX).coerceIn(0f, trackW)
        if (activeW > 0.8f) {
            drawPill(trackX, trackY, activeW, trackH, scheme.primary)
        }

        if (activeLift > 0.05f) {
            val haloR = 3.2f + 2.6f * activeLift
            drawCircle(thumbCx, trackCy, haloR, M3Shapes.withAlpha(scheme.primary, (46 * activeLift.coerceIn(0f, 1f)).toInt()))
        }
        val thumbR = (2.4f + 1.0f * activeLift).coerceIn(2.1f, 3.8f)
        drawCircle(thumbCx, trackCy, thumbR, scheme.primary)
    }

    override fun mouseClicked(mouseX: Float, mouseY: Float, button: Int): Boolean {
        if (!isHovering(mouseX, mouseY)) return false
        when (button) {
            0 -> dragging = true
            1 -> {
                dragging = false
                buffer = ""
                screen.textInputOwner = this
            }
            else -> return false
        }
        return true
    }

    override fun mouseReleased(mouseX: Float, mouseY: Float, button: Int): Boolean {
        if (dragging && button == 0) {
            dragging = false
            return true
        }
        return false
    }

    override fun keyTyped(keyCode: Int): Boolean {
        if (!waitingForInput) return false

        when (keyCode) {
            InputConstants.KEY_ESCAPE -> screen.textInputOwner = null
            InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> {
                when (val setting = numberSetting) {
                    is IntegerSetting -> setting.value = buffer.toIntOrNull()?.coerceIn(setting.min, setting.max) ?: return true
                    is FloatSetting -> setting.value = buffer.toFloatOrNull()?.takeIf(Float::isFinite)
                        ?.coerceIn(setting.min, setting.max) ?: return true
                    is DoubleSetting -> setting.value = buffer.toDoubleOrNull()?.takeIf(Double::isFinite)
                        ?.coerceIn(setting.min, setting.max) ?: return true
                }
                screen.textInputOwner = null
            }
            InputConstants.KEY_BACKSPACE -> {
                if (buffer.isNotEmpty()) {
                    buffer = buffer.dropLast(1)
                }
            }
        }
        return true
    }

    override fun charTyped(chr: Char, modifiers: Int): Boolean {
        if (!waitingForInput) return false
        when {
            chr == '-' && buffer.isEmpty() -> buffer += chr
            chr == '.' && numberSetting !is IntegerSetting && '.' !in buffer -> buffer += chr
            chr in '0'..'9' -> buffer += chr
        }
        return true
    }

    override fun guiClosed() {
        dragging = false
        buffer = ""
    }
}
