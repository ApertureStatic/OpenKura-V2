package dev.dyzjct.kura.gui.clickgui.component

import dev.dyzjct.kura.gui.clickgui.render.Alignment
import dev.dyzjct.kura.gui.clickgui.render.DrawDelegate
import dev.dyzjct.kura.gui.clickgui.render.DrawScope
import dev.dyzjct.kura.module.AbstractModule
import dev.dyzjct.kura.gui.clickgui.GuiScreen
import dev.dyzjct.kura.module.modules.client.UiSetting
import dev.dyzjct.kura.setting.KeySetting
import dev.dyzjct.kura.system.render.m3.M3Shapes
import dev.dyzjct.kura.system.render.m3.SpringSpec
import dev.dyzjct.kura.system.render.m3.SpringValue
import kotlin.math.sin

class BindComponent(
    private val module: AbstractModule,
    private val screen: GuiScreen,
    override var x: Float,
    override var y: Float,
    override var width: Float,
    override var height: Float,
    override var drawDelegate: DrawDelegate,
    private val setting: KeySetting? = null
) : Component, Visible {
    private val hoverSpring = SpringValue(0f, { SpringSpec.effectsFast() })
    private val listenSpring = SpringValue(0f, { SpringSpec.spatialFast() })

    internal fun setBind(bind: Int) {
        if (setting == null) module.bind = bind else setting.value = bind
    }

    override fun isVisible(): Boolean {
        return setting?.isVisible() ?: true
    }

    override fun DrawScope.render(mouseX: Float, mouseY: Float) {
        val scheme = UiSetting.getM3Scheme()
        val hover = hoverSpring.animateTo(if (isHovering(mouseX, mouseY)) 1f else 0f).coerceIn(0f, 1f)
        val waitingForBinding = screen.binding === this@BindComponent
        val listen = listenSpring.animateTo(if (waitingForBinding) 1f else 0f).coerceIn(0f, 1f)

        if (hover > 0.02f || listen > 0.02f) {
            val highlight = M3Shapes.lerpColor(
                M3Shapes.withAlpha(scheme.onSurface, (14 * hover).toInt()),
                M3Shapes.withAlpha(scheme.primary, (34 * listen).toInt()),
                listen
            )
            drawThemedRect(x - 1f, y + 0.5f, width + 2f, height - 1f, highlight, maxRadius = 4f)
        }

        val pulse = if (waitingForBinding) ((sin(System.currentTimeMillis() * 0.008) + 1.0) * 0.5).toFloat() else 1f
        val keyLabel = if (waitingForBinding) "Press key.." else setting?.getKeyName() ?: module.getBindName()
        val keyW = getTextWidth(keyLabel)
        val keyColor = if (waitingForBinding) {
            M3Shapes.scaleAlpha(scheme.primary, 0.55f + 0.45f * pulse)
        } else {
            M3Shapes.lerpColor(scheme.onSurfaceVariant, scheme.onSurface, hover * 0.5f)
        }

        drawText(
            keyLabel,
            x + width - keyW - 0.5f,
            y,
            keyColor,
            horizontalAlignment = Alignment.START,
            verticalAlignment = Alignment.CENTER,
            containerWidth = keyW,
            containerHeight = height
        )

        val maxNameW = (width - keyW - 4f).coerceAtLeast(16f)
        drawText(
            clipText(setting?.name ?: "Bind", maxNameW),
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
        if (!isHovering(mouseX, mouseY)) return false
        when (button) {
            0 -> screen.binding = this
            1 -> setBind(0)
            else -> return false
        }
        return true
    }
}
