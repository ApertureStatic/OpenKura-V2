package dev.dyzjct.kura.gui.clickgui.animation.impl

import dev.dyzjct.kura.gui.clickgui.animation.AnimationStrategy
import dev.dyzjct.kura.gui.clickgui.component.Component
import dev.dyzjct.kura.gui.clickgui.render.DrawDelegate
import dev.dyzjct.kura.system.render.m3.M3Shapes
import net.minecraft.client.gui.GuiGraphicsExtractor

class AlphaAnimationStrategy(
    private val alphaAnimationDrawDelegate: dev.dyzjct.kura.gui.clickgui.AlphaAnimationDrawDelegate
) : AnimationStrategy {
    override fun onBind(component: Component) {
        component.changeDrawDelegate(alphaAnimationDrawDelegate)
    }

    override fun onUnbind(component: Component) {
        component.changeDrawDelegate(DrawDelegate.defaultDrawDelegate)
    }

    override fun onOpen() {
        alphaAnimationDrawDelegate.isReverse = false
        reset()
    }

    override fun onClose() {
        alphaAnimationDrawDelegate.isReverse = true
        reset()
    }

    override fun onRender(drawContext: GuiGraphicsExtractor, mouseX: Float, mouseY: Float, component: Component) {
        val prevAlpha = M3Shapes.globalAlpha
        M3Shapes.globalAlpha = prevAlpha * alphaAnimationDrawDelegate.currentAlphaFactor
        try {
            component.renderDelegate(drawContext, mouseX, mouseY)
        } finally {
            M3Shapes.globalAlpha = prevAlpha
        }
    }

    override fun reset() {
        alphaAnimationDrawDelegate.resetAnimation()
    }

    override fun playFinished(): Boolean {
        return alphaAnimationDrawDelegate.isAnimationFinished
    }
}