package dev.dyzjct.kura.module

import dev.dyzjct.kura.gui.clickgui.DrawDelegateSelector
import dev.dyzjct.kura.gui.clickgui.component.Component
import dev.dyzjct.kura.gui.clickgui.render.DrawDelegate
import dev.dyzjct.kura.gui.clickgui.render.DrawScope
import dev.dyzjct.kura.module.modules.client.ClickGui
import dev.dyzjct.kura.module.modules.client.UiSetting
import dev.dyzjct.kura.system.render.m3.M3Shapes
import dev.dyzjct.kura.system.render.m3.SpringSpec
import dev.dyzjct.kura.system.render.m3.SpringValue
import dev.dyzjct.kura.system.render.newfont.FontAdapter
import dev.dyzjct.kura.system.render.newfont.FontRenderers
import net.minecraft.client.gui.GuiGraphicsExtractor
import java.awt.Color
import kotlin.math.abs

private const val POSITION_EPSILON = 0.01f

abstract class HUDModule(
    name: String,
    langName: String = "Undefined",
    override var x: Float = 0f,
    override var y: Float = 0f,
    category: Category = Category.HUD,
    description: String = "",
    visible: Boolean = false
) : AbstractModule(), Component {
    override var drawDelegate: DrawDelegate = DrawDelegateSelector.currentDrawDelegate

    override var width: Float = 40f
    override var height: Float = 16f

    /**
     * Resolution independent anchor. [x]/[y] are recalculated from it whenever the
     * scaled screen size (window resolution * GUI scale) changes, so the config only
     * has to store this anchor instead of raw pixel coordinates.
     */
    private var position: HudPosition? = null

    /** False until the HUD has rendered once and its real [width]/[height] are known. */
    private var sizeMeasured = false

    private var layoutScreenWidth = 0f
    private var layoutScreenHeight = 0f

    val editorHoverSpring = SpringValue(0f, { SpringSpec.effectsFast() })
    val editorDragSpring = SpringValue(0f, { SpringSpec.spatialFast() })

    enum class InfoTone {
        PRIMARY,
        SECONDARY,
        TERTIARY,
        SUCCESS,
        WARNING,
        ERROR
    }

    init {
        moduleName = name
        moduleCategory = category
        this.description = description
        this.isVisible = visible
    }

    protected var dragging = false
    protected var dragX = 0f
    protected var dragY = 0f

    val isDragging: Boolean
        get() = dragging

    private fun scaledScreenSize(): Pair<Float, Float>? {
        val window = mc.window ?: return null
        val screenWidth = window.guiScaledWidth.toFloat()
        val screenHeight = window.guiScaledHeight.toFloat()
        if (screenWidth < 2f || screenHeight < 2f) return null
        return screenWidth to screenHeight
    }

    private fun rememberLayout(screenWidth: Float, screenHeight: Float) {
        layoutScreenWidth = screenWidth
        layoutScreenHeight = screenHeight
    }

    /** Screen size on which [x]/[y] were last resolved. 0 means "not resolved yet". */
    fun exportedScreenWidth(): Float = layoutScreenWidth

    fun exportedScreenHeight(): Float = layoutScreenHeight

    /** Remembers that the HUD has been drawn with its real dimensions. */
    private fun finishMeasure() {
        sizeMeasured = true
        // A HUD saved before its first render has no measured anchor yet.
        if (position == null) {
            capturePosition()
        }
    }

    /**
     * Converts the current [x]/[y] into a resolution independent anchor.
     *
     * Called when the user drops a HUD in the editor, when the layout is reset by the
     * user and after the first measurement. Do not call this while a HUD is merely
     * clamped by a temporarily small screen: that would turn the clamp into the saved
     * position and the HUD would never return to its original spot.
     */
    fun capturePosition() {
        val (screenWidth, screenHeight) = scaledScreenSize() ?: return
        // A default position may sit outside a smaller screen. Clamp it before
        // turning it into an anchor, otherwise the off-screen position would become the
        // saved reference for every future resolution.
        x = x.coerceIn(0f, (screenWidth - width).coerceAtLeast(0f))
        y = y.coerceIn(0f, (screenHeight - height).coerceAtLeast(0f))
        position = HudPosition.capture(x, y, width, height, screenWidth, screenHeight)
        rememberLayout(screenWidth, screenHeight)
    }

    /**
     * Resolves the stored anchor against the current scaled screen.
     *
     * Only a real screen change (window resolution / fullscreen / GUI scale) may move a
     * HUD. Content-size changes must not, otherwise right/bottom anchored HUDs would jump
     * whenever a text width, player count or target name changes. They simply grow from
     * their current anchor until the next resolution change.
     */
    fun applyScreenLayout() {
        if (!sizeMeasured) return
        val (screenWidth, screenHeight) = scaledScreenSize() ?: return
        val anchor = position ?: return
        if (screenWidth == layoutScreenWidth && screenHeight == layoutScreenHeight) return

        val oldY = y
        val newX = anchor.resolveX(screenWidth, width)
        val newY = anchor.resolveY(screenHeight, height)
        if (abs(newX - x) >= POSITION_EPSILON || abs(newY - oldY) >= POSITION_EPSILON) {
            x = newX
            y = newY
            if (abs(newY - oldY) >= POSITION_EPSILON) {
                rearrange()
            }
        }
        rememberLayout(screenWidth, screenHeight)
    }

    /** Anchor that should be written to the config. Null means the HUD was never measured. */
    fun exportPosition(): HudPosition? {
        if (position == null && sizeMeasured) {
            capturePosition()
        }
        return position?.takeIf { it.isUsable() }
    }

    /**
     * Restores a position loaded from disk.
     *
     * An unmeasured HUD may only have saved pixel coordinates.
     */
    fun importPosition(
        anchor: HudPosition?,
        savedX: Float?,
        savedY: Float?,
        savedScreenWidth: Float = 0f,
        savedScreenHeight: Float = 0f
    ) {
        savedX?.takeIf { it.isFinite() }?.let { x = it }
        savedY?.takeIf { it.isFinite() }?.let { y = it }
        position = anchor?.takeIf { it.isUsable() }

        // When the config was saved at the same scaled screen size, the saved absolute
        // coordinates are already correct. Pretending the layout was resolved then avoids
        // an unnecessary anchor re-apply (and the content-size dependent shift it can
        // cause) on every restart. A different size updates the anchor after measuring.
        if (savedScreenWidth.isFinite() && savedScreenHeight.isFinite() &&
            savedScreenWidth >= 2f && savedScreenHeight >= 2f
        ) {
            layoutScreenWidth = savedScreenWidth
            layoutScreenHeight = savedScreenHeight
        } else {
            layoutScreenWidth = 0f
            layoutScreenHeight = 0f
        }
    }

    fun setEditorPosition(newX: Float, newY: Float) {
        val (screenWidth, screenHeight) = scaledScreenSize() ?: return
        this.x = newX.coerceIn(0f, (screenWidth - width).coerceAtLeast(0f))
        this.y = newY.coerceIn(0f, (screenHeight - height).coerceAtLeast(0f))
        rearrange()
    }

    /**
     * Moves the HUD inside the screen with [margin] pixels of breathing room.
     * Used by the editor's explicit Reset button; opening the editor must not call it,
     * otherwise HUDs jump by the safe margin as soon as the editor is shown.
     */
    fun resetEditorPosition(margin: Float = 0f) {
        val (screenWidth, screenHeight) = scaledScreenSize() ?: return
        val minX = margin.coerceAtLeast(0f)
        val minY = margin.coerceAtLeast(0f)
        this.x = this.x.coerceIn(minX, (screenWidth - width - minX).coerceAtLeast(minX))
        this.y = this.y.coerceIn(minY, (screenHeight - height - minY).coerceAtLeast(minY))
        rearrange()
    }

    /**
     * Rescues a position that has no anchor yet. Anchored HUDs are left
     * untouched: their position is already managed by [applyScreenLayout], and clamping
     * them here would undo content growth and make the editor disagree with the game.
     */
    fun keepOnScreen() {
        if (position != null) return
        val (screenWidth, screenHeight) = scaledScreenSize() ?: return
        val clampedX = x.coerceIn(0f, (screenWidth - width).coerceAtLeast(0f))
        val clampedY = y.coerceIn(0f, (screenHeight - height).coerceAtLeast(0f))
        if (clampedX != x || clampedY != y) {
            x = clampedX
            y = clampedY
            rearrange()
        }
    }

    fun getRawDragTarget(mouseX: Float, mouseY: Float): Pair<Float, Float> {
        val (screenWidth, screenHeight) = scaledScreenSize() ?: return x to y
        val nx = (mouseX - dragX).coerceIn(0f, (screenWidth - width).coerceAtLeast(0f))
        val ny = (mouseY - dragY).coerceIn(0f, (screenHeight - height).coerceAtLeast(0f))
        return nx to ny
    }

    protected fun textBaselineAdjust(): Float = 3f

    protected fun centeredTextY(
        boxY: Float,
        boxH: Float,
        font: FontAdapter = FontRenderers.ui,
        scale: Float = 1f
    ): Float = boxY + (boxH - font.visualHeight * scale) * 0.5f + textBaselineAdjust() * scale

    protected fun drawShadowText(
        context: GuiGraphicsExtractor,
        text: String,
        tx: Float,
        ty: Float,
        color: Color,
        font: FontAdapter = FontRenderers.ui
    ) {
        val shadowAlpha = (color.alpha * 0.55f).toInt().coerceIn(0, 155)
        if (shadowAlpha > 4) {
            font.drawString(context.pose(), text, tx + 0.7f, ty + 0.7f, Color(0, 0, 0, shadowAlpha).rgb, false)
        }
        font.drawString(context.pose(), text, tx, ty, color.rgb, false)
    }

    protected fun drawHudText(
        context: GuiGraphicsExtractor,
        text: String,
        tx: Float,
        ty: Float,
        color: Color,
        withShadow: Boolean,
        font: FontAdapter = FontRenderers.ui
    ) {
        if (withShadow) {
            drawShadowText(context, text, tx, ty, color, font)
        } else {
            font.drawString(context.pose(), text, tx, ty, color.rgb, false)
        }
    }

    protected fun renderInfoHud(
        context: GuiGraphicsExtractor,
        label: String,
        value: String,
        tone: InfoTone = InfoTone.PRIMARY
    ) {
        val font = FontRenderers.ui
        val scheme = UiSetting.getM3Scheme()

        val accentColor = when (tone) {
            InfoTone.PRIMARY -> scheme.primary
            InfoTone.SECONDARY -> scheme.secondary
            InfoTone.TERTIARY -> scheme.tertiary
            InfoTone.SUCCESS -> scheme.success
            InfoTone.WARNING -> scheme.warning
            InfoTone.ERROR -> scheme.error
        }

        val showBg = UiSetting.hudTextBackground
        val padX = if (showBg) 5f else 2f
        val chipH = if (showBg) (font.fontHeight + 4.5f).coerceAtLeast(14f) else (font.fontHeight + 4f)
        val innerGap = if (label.isNotEmpty()) 4f else 0f
        val labelText = label.uppercase()
        val labelW = if (labelText.isNotEmpty()) font.getStringWidth(labelText) else 0f
        val valueW = font.getStringWidth(value)

        width = (padX + labelW + innerGap + valueW + padX).coerceAtLeast(16f)
        height = chipH

        if (showBg) {
            UiSetting.drawHudCard(
                matrices = context.pose(),
                x = x,
                y = y,
                width = width,
                height = height,
                preset = UiSetting.HudCardPreset.SUBTLE
            )
        }

        val textY = centeredTextY(y, chipH, font)
        if (labelText.isNotEmpty()) {
            drawHudText(context, labelText, x + padX, textY, accentColor, withShadow = true, font = font)
        }
        drawHudText(context, value, x + padX + labelW + innerGap, textY, scheme.onSurface, withShadow = true, font = font)
    }

    final override fun DrawScope.render(mouseX: Float, mouseY: Float) {
        if (isEnabled) {
            if (!dragging) {
                applyScreenLayout()
            }
            renderEditorPreview(mouseX, mouseY)
            finishMeasure()
        }
    }

    /**
     * Renders the HUD inside HudEditorScreen (with live or sample data).
     * HudEditorScreen handles dragging/snapping so HUDs are rendered cleanly once without double-overlaying.
     */
    open fun DrawScope.renderEditorPreview(mouseX: Float, mouseY: Float) {
        renderOnGame()
        onRender(context)
        renderOnGui(mouseX, mouseY)
    }

    fun renderDelegateOnGame(context: GuiGraphicsExtractor) {
        if (!dragging) {
            applyScreenLayout()
        }

        DrawScope(x, y, width, height, drawDelegate, context).renderOnGame()
        onRender(context)
        finishMeasure()
    }

    open fun DrawScope.renderOnGame() {}

    open fun DrawScope.renderOnGui(mouseX: Float, mouseY: Float) {}

    override fun mouseClicked(mouseX: Float, mouseY: Float, button: Int): Boolean {
        if (!isEnabled) return false
        if (isHovering(mouseX, mouseY) && button == 0) {
            dragging = true
            dragX = mouseX - x
            dragY = mouseY - y
            return true
        }
        return false
    }

    override fun mouseReleased(mouseX: Float, mouseY: Float, button: Int): Boolean {
        if (dragging && button == 0) {
            dragging = false
            sizeMeasured = true
            capturePosition()
            return true
        }
        return false
    }

    open fun prepareEditorLayout() {}

    override fun guiClosed() {
        if (dragging) {
            dragging = false
            sizeMeasured = true
            capturePosition()
        }
    }
}
