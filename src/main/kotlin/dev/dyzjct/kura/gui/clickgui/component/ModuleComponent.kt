package dev.dyzjct.kura.gui.clickgui.component

import dev.dyzjct.kura.gui.clickgui.render.Alignment
import dev.dyzjct.kura.gui.clickgui.render.DrawDelegate
import dev.dyzjct.kura.gui.clickgui.render.DrawScope
import dev.dyzjct.kura.module.AbstractModule
import dev.dyzjct.kura.module.modules.client.UiSetting
import dev.dyzjct.kura.setting.*
import dev.dyzjct.kura.system.render.graphic.Render2DEngine
import dev.dyzjct.kura.system.render.m3.M3Shapes
import dev.dyzjct.kura.system.render.m3.SpringSpec
import dev.dyzjct.kura.system.render.m3.SpringValue
import dev.dyzjct.kura.util.animation.Easing

class ModuleComponent(
    val module: AbstractModule,
    private val panel: Panel,
    override var x: Float,
    override var y: Float,
    override var width: Float,
    override var height: Float,
    override var drawDelegate: DrawDelegate
) : ListComponent(panel, height, elementSpacing = 2f) {
    private var showVisibleText = false
    private var showVisibleTextStartTime = 0L

    private var inHovering = false
    private var hoveringStartTime = 0L

    private val descriptionTextProgress: Float
        get() = if (inHovering) {
            Easing.OUT_CUBIC.inc(Easing.toDelta(hoveringStartTime + DESCRIPTION_HOVERING_TIME, 300f))
        } else {
            Easing.OUT_CUBIC.dec(Easing.toDelta(hoveringStartTime, 220f))
        }

    private val enabledSpring = SpringValue(if (module.isEnabled || module.alwaysEnable) 1f else 0f, { SpringSpec.spatialFast() })
    private val hoverSpring = SpringValue(0f, { SpringSpec.effectsFast() })
    private val pressSpring = SpringValue(1f, { SpringSpec.spatialBounce() }, epsilon = 0.0015f)
    private val textOffsetSpring = SpringValue(if (module.isEnabled || module.alwaysEnable) 9.8f else 5.5f, { SpringSpec.spatialFast() }, epsilon = 0.02f)
    private val tooltipSpring = SpringValue(0f, { SpringSpec.spatialFast() }, epsilon = 0.003f)

    companion object {
        const val DESCRIPTION_HOVERING_TIME = 520L
        const val VISIBLE_TEXT_SHOW_TIME = 1200L
        const val LEFT_PADDING = 5.5f
    }

    init {
        val childX = x + LEFT_PADDING
        val childW = (width - LEFT_PADDING * 2f).coerceAtLeast(36f)
        val rowH = 15f

        @Suppress("UNCHECKED_CAST")
        module.settingList.forEach { setting ->
            when (setting) {
                is BooleanSetting -> elements.add(
                    BooleanComponent(setting, panel, childX, y, childW, rowH, drawDelegate)
                )
                is StringSetting -> elements.add(
                    TextFieldComponent(setting, panel.guiScreen, childX, y, childW, rowH, drawDelegate)
                )
                is ColorSetting -> elements.add(
                    ColorPickerAdapter(setting, childX, y, childW, drawDelegate, rowH)
                )
                is NumberSetting -> elements.add(
                    NumberSlider(setting, panel.guiScreen, childX, y, childW, 20f, drawDelegate)
                )
                is ModeSetting<*> -> elements.add(
                    EnumComponent(setting as ModeSetting<Enum<*>>, panel, childX, y, childW, rowH, drawDelegate)
                )
                is KeySetting -> elements.add(
                    BindComponent(module, panel.guiScreen, childX, y, childW, rowH, drawDelegate, setting)
                )
            }
        }

        elements.add(BindComponent(module, panel.guiScreen, childX, y, childW, rowH, drawDelegate))
        forceSetOpenState(false)
        rearrange()
    }

    fun openSettingsDrawer() {
        if (!isOpened) {
            setOpenState(true)
            rearrange()
        }
    }

    override fun rearrange() {
        var offsetY = selfHeight + 2.5f
        val innerX = x + LEFT_PADDING + 2f
        val innerW = (width - LEFT_PADDING - 5.5f).coerceAtLeast(36f)
        visibleElements().forEach {
            it.x = innerX
            it.width = innerW
            it.y = y + offsetY
            if (isOpened || it is ColorPickerAdapter) {
                it.rearrange()
            }
            offsetY += it.height + elementSpacing
        }
        totalHeight = offsetY + 2f

        updateHeight()
    }

    override fun DrawScope.render(mouseX: Float, mouseY: Float) {
        val scheme = UiSetting.getM3Scheme()
        val hoveringTitle = isHoveringOnTitle(mouseX, mouseY)
        val activeTarget = if (module.isEnabled || module.alwaysEnable) 1f else 0f
        val activeProgress = enabledSpring.animateTo(activeTarget).coerceIn(0f, 1.12f)
        val clampedActive = activeProgress.coerceIn(0f, 1f)
        val hoverProgress = hoverSpring.animateTo(if (hoveringTitle) 1f else 0f).coerceIn(0f, 1f)
        val openProgress = openSpring.value.coerceIn(0f, 1f)
        val rowScale = pressSpring.animateTo(1f).coerceIn(0.92f, 1.06f)

        // Minimalist vertical guide line for expanded settings drawer (zero nested box clutter)
        if (height > selfHeight + 1.2f && openProgress > 0.02f) {
            val guideY = y + selfHeight + 2.5f
            val guideH = (height - selfHeight - 5f).coerceAtLeast(0f)
            if (guideH > 1f) {
                val guideCol = M3Shapes.lerpColor(
                    M3Shapes.withAlpha(scheme.outlineVariant, (95 * openProgress).toInt()),
                    M3Shapes.withAlpha(scheme.primary, (135 * openProgress).toInt()),
                    clampedActive
                )
                drawPill(x + 3.2f, guideY, 1.3f, guideH, guideCol)
            }
        }

        // Tactile scale transform on the module header row
        val rowCx = x + width * 0.5f
        val rowCy = y + selfHeight * 0.5f
        context.pose().pushMatrix()
        context.pose().translate(rowCx, rowCy)
        context.pose().scale(rowScale, rowScale)
        context.pose().translate(-rowCx, -rowCy)
        try {
            val rowRadius = UiSetting.expressiveRadius(UiSetting.ShapeToken.EXTRA_SMALL)
            val enabledAlpha = (42 * clampedActive + 16 * hoverProgress * clampedActive).toInt()
            val hoverAlpha = (18 * hoverProgress * (1f - clampedActive)).toInt()
            val fillColor = if (clampedActive > 0.02f) {
                M3Shapes.lerpColor(
                    M3Shapes.withAlpha(scheme.onSurface, hoverAlpha),
                    M3Shapes.withAlpha(scheme.primary, enabledAlpha.coerceIn(0, 90)),
                    clampedActive
                )
            } else {
                M3Shapes.withAlpha(scheme.onSurface, hoverAlpha)
            }

            if (fillColor.alpha > 2) {
                drawRoundRect(x + 0.5f, y + 0.5f, width - 1f, selfHeight - 1f, rowRadius, fillColor)
            }

            // Spring-growing left accent pill indicator
            if (activeProgress > 0.03f) {
                val pillH = (8.6f * activeProgress).coerceIn(1.5f, selfHeight - 3.5f)
                val pillY = y + (selfHeight - pillH) * 0.5f
                drawPill(x + 2.2f, pillY, 2.0f, pillH, M3Shapes.scaleAlpha(scheme.primary, clampedActive))
            }

            val targetOffset = (if (activeTarget > 0.5f) 8.4f else 5.0f) + hoverProgress * 1.4f
            val animOffset = textOffsetSpring.animateTo(targetOffset)
            val textLeft = x + animOffset
            val maxLabelW = (width - animOffset - 11f).coerceAtLeast(20f)

            val titleColor = M3Shapes.lerpColor(
                M3Shapes.lerpColor(scheme.onSurfaceVariant, scheme.onSurface, 0.65f + 0.35f * hoverProgress),
                scheme.primary,
                clampedActive * 0.88f
            )

            if (showVisibleText) {
                drawText(
                    "Visible: ${if (module.isVisible) "Yes" else "No"}",
                    titleColor,
                    horizontalAlignment = Alignment.CENTER,
                    verticalAlignment = Alignment.CENTER,
                    containerHeight = selfHeight
                )
                if (System.currentTimeMillis() > showVisibleTextStartTime + VISIBLE_TEXT_SHOW_TIME) {
                    showVisibleText = false
                }
            } else {
                drawText(
                    clipText(module.getName(), maxLabelW),
                    textLeft,
                    y,
                    titleColor,
                    horizontalAlignment = Alignment.START,
                    verticalAlignment = Alignment.CENTER,
                    containerWidth = maxLabelW,
                    containerHeight = selfHeight
                )
            }

            // Subtle trailing chevron (brightens on hover or when open)
            val chevAlpha = (85 + 135 * maxOf(hoverProgress, openProgress)).toInt().coerceIn(0, 235)
            val chevBase = if (openProgress > 0.2f || clampedActive > 0.5f) scheme.primary else scheme.onSurfaceVariant
            drawChevron(
                x + width - 6.0f,
                y + selfHeight * 0.5f,
                3.4f,
                openProgress,
                M3Shapes.withAlpha(chevBase, chevAlpha),
                1.0f
            )
        } finally {
            context.pose().popMatrix()
        }

        // Render child settings with smooth vertical glide & fade
        renderChildElements(mouseX, mouseY)

        // Hover tracking for spring-animated minimal tooltip
        if (hoveringTitle) {
            if (!inHovering) {
                inHovering = true
                hoveringStartTime = System.currentTimeMillis()
            }
        } else {
            if (inHovering) {
                inHovering = false
                hoveringStartTime = System.currentTimeMillis()
            }
        }

        val shouldShowTip = inHovering && System.currentTimeMillis() > hoveringStartTime + DESCRIPTION_HOVERING_TIME
        val tipAnim = tooltipSpring.animateTo(if (shouldShowTip) 1f else 0f)
        if (tipAnim > 0.02f) {
            val text = module.description.ifEmpty { "Right-click: Settings · Middle-click: Visible" }
            val tipAlpha = tipAnim.coerceIn(0f, 1f)
            val tipScale = (0.92f + 0.08f * tipAnim).coerceIn(0.85f, 1.05f)
            val tipRise = (1f - tipAlpha) * 4f
            panel.guiScreen.enqueueOverlay { overlayCtx, cursorX, cursorY ->
                val screenW = AbstractModule.mc.window.guiScaledWidth.toFloat()
                val boxW = getTextWidth(text) + 12f
                val boxH = textHeight + 6.5f
                val tipX = (cursorX + 8f).coerceIn(6f, (screenW - boxW - 6f).coerceAtLeast(6f))
                val tipY = (cursorY - boxH - 6f).coerceAtLeast(6f) + tipRise
                val tipR = UiSetting.expressiveRadius(UiSetting.ShapeToken.SMALL)
                val cx = tipX + boxW * 0.5f
                val cy = tipY + boxH * 0.5f

                overlayCtx.pose().pushMatrix()
                overlayCtx.pose().translate(cx, cy)
                overlayCtx.pose().scale(tipScale, tipScale)
                overlayCtx.pose().translate(-cx, -cy)
                try {
                    M3Shapes.drawM3Card(
                        matrices = overlayCtx.pose(),
                        x = tipX,
                        y = tipY,
                        width = boxW,
                        height = boxH,
                        radius = tipR,
                        fillColor = M3Shapes.scaleAlpha(scheme.surfaceContainerHighest, tipAlpha * 0.96f),
                        outlineColor = M3Shapes.scaleAlpha(scheme.outlineVariant, tipAlpha * 0.45f),
                        outlineWidth = 0.75f,
                        elevation = if (UiSetting.uiShadow) 2.0f else 0f,
                        shadowAlpha = tipAlpha
                    )
                    drawDelegate.drawText(
                        overlayCtx.pose(),
                        text,
                        tipX + 6f,
                        tipY + (boxH - textHeight) * 0.5f,
                        M3Shapes.scaleAlpha(scheme.onSurface, tipAlpha)
                    )
                } finally {
                    overlayCtx.pose().popMatrix()
                }
            }
        }
    }

    override fun mouseClicked(mouseX: Float, mouseY: Float, button: Int): Boolean {
        if (isHoveringOnTitle(mouseX, mouseY)) {
            when (button) {
                0 -> {
                    pressSpring.impulse(-2.6f)
                    module.toggle()
                    return true
                }
                1 -> {
                    pressSpring.impulse(-1.8f)
                }
                2 -> {
                    pressSpring.impulse(-2.2f)
                    module.isVisible = !module.isVisible
                    showVisibleText = true
                    showVisibleTextStartTime = System.currentTimeMillis()
                    return true
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button)
    }

    override fun guiClosed() {
        elements.forEach { it.guiClosed() }
        inHovering = false
    }
}
