package dev.dyzjct.kura.gui.clickgui.component

import dev.dyzjct.kura.gui.clickgui.GuiScreen
import dev.dyzjct.kura.gui.clickgui.render.Alignment
import dev.dyzjct.kura.gui.clickgui.render.DrawDelegate
import dev.dyzjct.kura.gui.clickgui.render.DrawScope
import dev.dyzjct.kura.module.modules.client.UiSetting
import dev.dyzjct.kura.setting.StringSetting
import dev.dyzjct.kura.system.render.m3.M3Shapes
import dev.dyzjct.kura.system.render.m3.SpringSpec
import dev.dyzjct.kura.system.render.m3.SpringValue
import com.mojang.blaze3d.platform.InputConstants
import kotlin.math.sin

class TextFieldComponent(
    val stringSetting: StringSetting,
    private val screen: GuiScreen,
    override var x: Float,
    override var y: Float,
    override var width: Float,
    override var height: Float,
    override var drawDelegate: DrawDelegate
) : Component, Visible {
    private val waitingForInput get() = screen.textInputOwner === this
    private var buffer = ""
    private val hoverSpring = SpringValue(0f, { SpringSpec.effectsFast() })
    private val focusSpring = SpringValue(0f, { SpringSpec.spatialFast() })

    override fun isVisible(): Boolean {
        return stringSetting.isVisible()
    }

    override fun DrawScope.render(mouseX: Float, mouseY: Float) {
        val scheme = UiSetting.getM3Scheme()
        val hover = hoverSpring.animateTo(if (isHovering(mouseX, mouseY)) 1f else 0f).coerceIn(0f, 1f)
        val focus = focusSpring.animateTo(if (waitingForInput) 1f else 0f).coerceIn(0f, 1f)

        if (waitingForInput || focus > 0.04f) {
            drawThemedRect(
                x,
                y + 1f,
                width,
                height - 2f,
                M3Shapes.scaleAlpha(scheme.surfaceContainerHighest, focus),
                maxRadius = 3.5f
            )
            drawPill(
                x + width * 0.5f * (1f - focus),
                y + height - 1.6f,
                width * focus,
                1.2f,
                M3Shapes.scaleAlpha(scheme.primary, focus)
            )
            if (waitingForInput) {
                val caretPulse = ((sin(System.currentTimeMillis() * 0.01) + 1.0) * 0.5).toFloat()
                val display = clipText(buffer.ifEmpty { "Type..." }, width - 8f)
                drawText(
                    display,
                    x + 3f,
                    y,
                    if (buffer.isEmpty()) scheme.onSurfaceVariant else scheme.onSurface,
                    horizontalAlignment = Alignment.START,
                    verticalAlignment = Alignment.CENTER,
                    containerWidth = width - 8f,
                    containerHeight = height
                )
                if (buffer.isNotEmpty()) {
                    val caretX = (x + 3.5f + getTextWidth(display)).coerceAtMost(x + width - 3f)
                    drawPill(caretX, y + 3.2f, 1.1f, height - 6.4f, M3Shapes.scaleAlpha(scheme.primary, 0.25f + 0.75f * caretPulse))
                }
                return
            }
        }

        if (hover > 0.02f) {
            drawThemedRect(x - 1f, y + 0.5f, width + 2f, height - 1f, M3Shapes.withAlpha(scheme.onSurface, (14 * hover).toInt()), maxRadius = 4f)
        }

        val maxValW = (width * 0.52f).coerceAtLeast(20f)
        val clippedVal = clipText(stringSetting.value.ifEmpty { "-" }, maxValW)
        val valW = getTextWidth(clippedVal)
        drawText(
            clippedVal,
            x + width - valW - 0.5f,
            y,
            M3Shapes.lerpColor(scheme.onSurfaceVariant, scheme.onSurface, hover * 0.5f),
            horizontalAlignment = Alignment.START,
            verticalAlignment = Alignment.CENTER,
            containerWidth = valW,
            containerHeight = height
        )

        val maxNameW = (width - valW - 4f).coerceAtLeast(16f)
        drawText(
            clipText(stringSetting.name, maxNameW),
            x + 0.5f + hover * 1.0f,
            y,
            scheme.onSurface,
            horizontalAlignment = Alignment.START,
            verticalAlignment = Alignment.CENTER,
            containerWidth = maxNameW,
            containerHeight = height
        )
    }

    override fun mouseClicked(mouseX: Float, mouseY: Float, button: Int): Boolean {
        if (!isHovering(mouseX, mouseY) || button !in 0..1) return false
        buffer = stringSetting.value
        screen.textInputOwner = this
        return true
    }

    override fun keyTyped(keyCode: Int): Boolean {
        if (!waitingForInput) return false

        when (keyCode) {
            InputConstants.KEY_ESCAPE -> screen.textInputOwner = null
            InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> {
                stringSetting.value = buffer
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
        if (!Character.isISOControl(chr)) {
            buffer += chr
        }
        return true
    }
}
