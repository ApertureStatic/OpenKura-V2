package dev.dyzjct.kura.gui.clickgui.animation.impl

import dev.dyzjct.kura.gui.clickgui.animation.AnimationStrategy
import dev.dyzjct.kura.gui.clickgui.component.Component
import dev.dyzjct.kura.system.render.m3.M3Shapes
import dev.dyzjct.kura.system.render.m3.SpringSpec
import dev.dyzjct.kura.system.render.m3.SpringValue
import dev.dyzjct.kura.util.interfaces.MinecraftWrapper
import net.minecraft.client.gui.GuiGraphicsExtractor
import org.joml.Vector2f

/**
 * Material 3 Expressive spring scale + vertical glide + opacity entrance & exit animation.
 */
class SpringAnimationStrategy : AnimationStrategy {
    private val scaleSpring = SpringValue(0.90f, { SpringSpec.spatialDefault() }, epsilon = 0.0015f)
    private val slideYSpring = SpringValue(10f, { SpringSpec.spatialDefault() }, epsilon = 0.05f)
    private val alphaSpring = SpringValue(0f, { SpringSpec.effectsDefault() }, epsilon = 0.004f)
    private var closing = false
    private var renderedScale = 0.90f
    private var renderedSlideY = 10f

    val currentAlpha: Float
        get() = alphaSpring.value.coerceIn(0f, 1f)

    override fun onBind(component: Component) {}

    override fun onUnbind(component: Component) {}

    override fun onOpen() {
        if (!closing || playFinished()) reset()
        closing = false
        scaleSpring.animateTo(1f)
        slideYSpring.animateTo(0f)
        alphaSpring.animateTo(1f)
    }

    override fun onClose() {
        closing = true
        scaleSpring.animateTo(0.92f)
        slideYSpring.animateTo(8f)
        alphaSpring.animateTo(0f)
    }

    override fun onRender(drawContext: GuiGraphicsExtractor, mouseX: Float, mouseY: Float, component: Component) {
        val targetScale = if (closing) 0.92f else 1f
        val targetSlide = if (closing) 8f else 0f
        val targetAlpha = if (closing) 0f else 1f

        renderedScale = scaleSpring.animateTo(targetScale).coerceIn(0.65f, 1.14f)
        renderedSlideY = slideYSpring.animateTo(targetSlide)
        val renderedAlpha = alphaSpring.animateTo(targetAlpha).coerceIn(0f, 1f)
        if (playFinished() || renderedAlpha <= 0.008f) return

        val win = MinecraftWrapper.minecraft.window
        val cx = win.guiScaledWidth * 0.5f
        val cy = win.guiScaledHeight * 0.5f
        val mouse = unprojectMouse(mouseX, mouseY)

        drawContext.pose().pushMatrix()
        try {
            drawContext.pose().translate(cx, cy + renderedSlideY)
            drawContext.pose().scale(renderedScale, renderedScale)
            drawContext.pose().translate(-cx, -cy)
            M3Shapes.withGlobalAlpha(renderedAlpha) {
                component.renderDelegate(drawContext, mouse.x, mouse.y)
            }
        } finally {
            drawContext.pose().popMatrix()
        }
    }

    internal fun unprojectMouse(mouseX: Float, mouseY: Float): Vector2f {
        val win = MinecraftWrapper.minecraft.window
        val centerX = win.guiScaledWidth * 0.5f
        val centerY = win.guiScaledHeight * 0.5f
        return Vector2f(
            centerX + (mouseX - centerX) / renderedScale,
            centerY + (mouseY - renderedSlideY - centerY) / renderedScale
        )
    }

    override fun reset() {
        closing = false
        renderedScale = 0.90f
        renderedSlideY = 10f
        scaleSpring.snapTo(0.90f)
        slideYSpring.snapTo(10f)
        alphaSpring.snapTo(0f)
    }

    override fun playFinished(): Boolean {
        return closing && alphaSpring.value <= 0.025f
    }
}
