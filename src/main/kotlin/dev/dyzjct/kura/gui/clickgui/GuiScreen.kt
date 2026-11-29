package dev.dyzjct.kura.gui.clickgui

import com.mojang.blaze3d.platform.InputConstants
import dev.dyzjct.kura.gui.clickgui.animation.AnimationStrategy
import dev.dyzjct.kura.gui.clickgui.animation.NonAnimationStrategy
import dev.dyzjct.kura.gui.clickgui.animation.impl.SpringAnimationStrategy
import dev.dyzjct.kura.gui.clickgui.component.BindComponent
import dev.dyzjct.kura.gui.clickgui.component.Component
import dev.dyzjct.kura.gui.clickgui.component.ComponentContainer
import dev.dyzjct.kura.module.AbstractModule
import dev.dyzjct.kura.module.modules.client.ClickGui
import dev.dyzjct.kura.module.modules.client.HUDEditor
import dev.dyzjct.kura.util.player.KeyboardUtils
import dev.dyzjct.kura.module.modules.client.UiSetting
import dev.dyzjct.kura.system.render.graphic.Render2DEngine
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component as Text
import java.awt.Color

open class GuiScreen : Screen(Text.empty()) {
    internal var binding: BindComponent? = null
    internal var textInputOwner: Any? = null
        set(owner) {
            if (field === owner) return
            val input = Minecraft.getInstance().textInputManager()
            field?.let(input::stopTextInput)
            field = owner
            owner?.let(input::startTextInput)
        }
    private var ignoreBindText = false
    private val editorModule get() = if (this is ClickGuiScreen) ClickGui else HUDEditor

    internal fun captureBind(key: Int) {
        val target = binding ?: return
        ignoreBindText = key < KeyboardUtils.mouseBind(1)
        binding = null
        when (key) {
            InputConstants.KEY_ESCAPE -> return
            InputConstants.KEY_DELETE, InputConstants.KEY_BACKSPACE -> target.setBind(0)
            else -> target.setBind(key)
        }
    }

    override fun removed() {
        textInputOwner = null
        binding = null
        ignoreBindText = false
        container.guiClosed()
        super.removed()
        // Vanilla calls removed() before replacing the current screen.
        val mc = Minecraft.getInstance()
        mc.schedule { if (mc.gui.screen() !== this) editorModule.safeDisable() }
    }

    private var buffer: Component? = null
    private val overlayRenderQueue = mutableListOf<(GuiGraphicsExtractor, Float, Float) -> Unit>()

    val container = ComponentContainer()
    val elements = mutableListOf<Component>()

    private var syncedAnimationType: UiSetting.AnimationType? = null
    internal var hasCustomSavedLayout = false
    protected var hasAppliedInitialCenter = false

    var animationStrategy: AnimationStrategy = NonAnimationStrategy
        set(value) {
            field.onUnbind(container)
            field = value
            field.onBind(container)
        }

    private fun ensureAnimationStrategySynced() {
        val currentType = UiSetting.type as? UiSetting.AnimationType ?: return
        if (syncedAnimationType != currentType) {
            syncedAnimationType = currentType
            animationStrategy = currentType.createInstance()
        }
    }

    companion object {
        private var closingScreen: GuiScreen? = null

        @JvmStatic
        fun extractClosing(context: GuiGraphicsExtractor, inGame: Boolean) {
            val screen = closingScreen ?: return
            if (!inGame || screen.animationStrategy.playFinished()) {
                screen.animationStrategy.reset()
                closingScreen = null
                return
            }
            context.nextStratum()
            Render2DEngine.extract(context) {
                try {
                    screen.animationStrategy.onRender(context, -Float.MAX_VALUE, -Float.MAX_VALUE, screen.container)
                } finally {
                    screen.overlayRenderQueue.clear()
                }
            }
        }
    }

    open fun resetUiComponentPositions() {
        val screenW = Minecraft.getInstance().window.guiScaledWidth.toFloat()
        val screenH = Minecraft.getInstance().window.guiScaledHeight.toFloat()
        if (elements.isEmpty()) return

        val gap = 10f
        val panelW = elements.first().width
        val maxPerRow = (((screenW - 16f) + gap) / (panelW + gap)).toInt().coerceAtLeast(1)

        elements.forEach { it.rearrange() }
        val rows = elements.chunked(maxPerRow)
        val heights = rows.map { row -> row.maxOf { it.layoutHeight } }
        var cursorY = (screenH - heights.sum() - gap * (rows.size - 1)) * 0.5f
        rows.forEachIndexed { index, row ->
            val rowWidth = row.sumOf { it.width.toDouble() }.toFloat() + gap * (row.size - 1)
            var cursorX = (screenW - rowWidth) * 0.5f
            row.forEach {
                it.x = cursorX
                it.y = cursorY
                it.rearrange()
                cursorX += it.width + gap
            }
            cursorY += heights[index] + gap
        }
        hasAppliedInitialCenter = true
    }

    override fun isPauseScreen(): Boolean {
        return false
    }

    override fun added() {
        super.added()
        closingScreen?.takeUnless { it === this }?.animationStrategy?.reset()
        closingScreen = null
        ensureAnimationStrategySynced()
        if (!hasCustomSavedLayout && !hasAppliedInitialCenter) {
            resetUiComponentPositions()
        }
        elements.forEachIndexed { index, element ->
            (element as? dev.dyzjct.kura.gui.clickgui.component.Panel)?.triggerEntrance(index)
        }
        animationStrategy.onOpen()
    }

    override fun resize(width: Int, height: Int) {
        super.resize(width, height)
        if (!hasCustomSavedLayout) {
            resetUiComponentPositions()
        } else {
            val sw = width.toFloat().coerceAtLeast(1f)
            val sh = height.toFloat().coerceAtLeast(1f)
            elements.forEach {
                it.x = it.x.coerceIn(0f, (sw - it.width).coerceAtLeast(0f))
                it.y = it.y.coerceIn(0f, (sh - it.height).coerceAtLeast(0f))
                it.rearrange()
            }
        }
    }

    override fun onClose() {
        overlayRenderQueue.clear()
        super.onClose()
        if (Minecraft.getInstance().gui.screen() == null) {
            animationStrategy.onClose()
            closingScreen = this
        }
    }

    private fun updatePanelIndex() {
        buffer?.let { target ->
            if (elements.remove(target)) {
                elements.add(target)
            }
            container.moveToFront(target)
            buffer = null
        }
    }

    fun moveToFirstRender(component: Component) {
        if (elements.isNotEmpty() && elements.last() != component) {
            buffer = component
        }
    }

    fun enqueueOverlay(renderBlock: (GuiGraphicsExtractor, Float, Float) -> Unit) {
        overlayRenderQueue.add(renderBlock)
    }

    override fun extractBackground(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        if (this is ClickGuiScreen) {
            extractBlurredBackground(context)
            val animAlpha = (animationStrategy as? SpringAnimationStrategy)?.currentAlpha ?: 1f
            val scrim = UiSetting.getM3Scheme().scrim
            val scrimAlpha = (scrim.alpha * 0.48f * animAlpha).toInt().coerceIn(0, 255)
            if (scrimAlpha > 1) {
                Render2DEngine.drawRect(
                    context.pose(),
                    0f,
                    0f,
                    AbstractModule.mc.window.guiScaledWidth.toFloat(),
                    AbstractModule.mc.window.guiScaledHeight.toFloat(),
                    Color(scrim.red, scrim.green, scrim.blue, scrimAlpha)
                )
            }
        }
    }

    override fun extractRenderState(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        updatePanelIndex()
        overlayRenderQueue.clear()

        if (this is ClickGuiScreen && UiSetting.particle) {
            ClickGuiParticleRenderer.render(context.pose(), mouseX.toFloat(), mouseY.toFloat())
        }
        animationStrategy.onRender(context, mouseX.toFloat(), mouseY.toFloat(), container)
        if (overlayRenderQueue.isNotEmpty()) {
            overlayRenderQueue.forEach { it(context, mouseX.toFloat(), mouseY.toFloat()) }
            overlayRenderQueue.clear()
        }
        if (UiSetting.getThemeSetting().syt) {
            if (UiSetting.getThemeSetting().sytMode == UiSetting.SytMode.Top) {
                Render2DEngine.drawRectGradient(
                    context.pose(), 0.0f, 0.0f,
                    AbstractModule.mc.window.guiScaledWidth.toFloat(), AbstractModule.mc.window.guiScaledHeight.toFloat(),
                    UiSetting.getThemeSetting().sytColor, Color(0, 0, 0, 0),
                    UiSetting.getThemeSetting().sytColor, Color(0, 0, 0, 0)
                )
            } else {
                Render2DEngine.drawRectGradient(
                    context.pose(), 0.0f, 0.0f,
                    AbstractModule.mc.window.guiScaledWidth.toFloat(), AbstractModule.mc.window.guiScaledHeight.toFloat(),
                    Color(0, 0, 0, 0), UiSetting.getThemeSetting().sytColor,
                    Color(0, 0, 0, 0), UiSetting.getThemeSetting().sytColor
                )
            }
        }
    }

    private fun MouseButtonEvent.guiButton() = when (button()) {
        InputConstants.MOUSE_BUTTON_LEFT -> 0
        InputConstants.MOUSE_BUTTON_RIGHT -> 1
        else -> button()
    }

    final override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        ignoreBindText = false
        val previous = textInputOwner
        val handled = mouseClicked(event.x(), event.y(), event.guiButton())
        // A click outside the editor (or on it again) cancels uncommitted input.
        if (previous is Component && textInputOwner === previous) textInputOwner = null
        if (handled) return true
        if (KeyboardUtils.mouseBind(event.button()) != editorModule.bind) return false
        onClose()
        return true
    }

    final override fun mouseReleased(event: MouseButtonEvent): Boolean =
        mouseReleased(event.x(), event.y(), event.guiButton())

    open fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        val spring = animationStrategy as? SpringAnimationStrategy
        val mouse = spring?.unprojectMouse(mouseX.toFloat(), mouseY.toFloat())
        return container.mouseClicked(mouse?.x ?: mouseX.toFloat(), mouse?.y ?: mouseY.toFloat(), button)
    }

    open fun mouseReleased(mouseX: Double, mouseY: Double, button: Int): Boolean {
        val spring = animationStrategy as? SpringAnimationStrategy
        val mouse = spring?.unprojectMouse(mouseX.toFloat(), mouseY.toFloat())
        return container.mouseReleased(mouse?.x ?: mouseX.toFloat(), mouse?.y ?: mouseY.toFloat(), button)
    }

    open fun keyTyped(keyCode: Int): Boolean {
        return container.keyTyped(keyCode)
    }

    final override fun keyPressed(event: KeyEvent): Boolean {
        ignoreBindText = false
        return keyTyped(event.key()) || super.keyPressed(event)
    }

    final override fun charTyped(event: CharacterEvent): Boolean =
        binding != null || ignoreBindText || event.codepointAsString().fold(false) { consumed, char -> charTyped(char, 0) || consumed } || super.charTyped(event)

    open fun charTyped(chr: Char, modifiers: Int): Boolean = container.charTyped(chr, modifiers)

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        horizontalAmount: Double,
        verticalAmount: Double
    ): Boolean {
        if (verticalAmount == 0.0 || elements.isEmpty()) {
            return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount)
        }
        val screenH = AbstractModule.mc.window.guiScaledHeight.toFloat().coerceAtLeast(100f)
        val delta = (verticalAmount * 16.0).toFloat()

        // Clamp scrolling so panels can never be lost completely off-screen
        val top = elements.minOf { it.y }
        val bottom = elements.maxOf { it.y + it.height }
        val allowedDelta = when {
            delta > 0f -> delta.coerceAtMost((screenH - 42f - top).coerceAtLeast(0f))
            delta < 0f -> delta.coerceAtLeast((48f - bottom).coerceAtMost(0f))
            else -> delta
        }

        if (allowedDelta != 0f) {
            elements.forEach {
                it.y += allowedDelta
                it.rearrange()
            }
        }
        return true
    }
}
