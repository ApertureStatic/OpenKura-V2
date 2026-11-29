package dev.dyzjct.kura.module.hud

import dev.dyzjct.kura.event.eventbus.listener
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.event.events.ModuleEvent
import dev.dyzjct.kura.gui.clickgui.render.DrawScope
import dev.dyzjct.kura.module.AbstractModule
import dev.dyzjct.kura.module.HUDModule
import dev.dyzjct.kura.module.ModuleManager
import dev.dyzjct.kura.module.modules.client.ClickGui
import dev.dyzjct.kura.module.modules.client.UiSetting
import dev.dyzjct.kura.system.render.graphic.Render2DEngine
import dev.dyzjct.kura.system.render.m3.M3Shapes
import dev.dyzjct.kura.system.render.m3.SpringSpec
import dev.dyzjct.kura.system.render.m3.SpringValue
import dev.dyzjct.kura.system.render.newfont.FontRenderers
import net.minecraft.client.gui.GuiGraphicsExtractor
import java.awt.Color
import kotlin.math.sin

object ModuleListHUD : HUDModule(name = "ModuleListHUD", langName = "功能列表") {
    private val drawBG = bsetting("SurfaceChips", true)
    private val spacing by fsetting("Spacing", 2.0f, 0.0f, 8.0f)
    private val rowHeight by fsetting("RowHeight", 14.5f, 10.0f, 22.0f)
    private val sideLine = bsetting("AccentPill", true)
    private val sideLineWidth = dsetting("PillWidth", 2.5, 1.5, 5.0).isTrue(sideLine)
    private val sync = bsetting("SyncLineColor", true)
    private val sideColor = csetting("SideLineColor", Color(208, 152, 255)).isTrue(sideLine).isFalse(sync)
    private val mode = msetting("Mode", Mode.GuiSync)
    private val speed by isetting("Speed", 18, 2, 54).enumIs(mode, Mode.Rainbow)
    private val saturation by fsetting("Saturation", 0.65f, 0.0f, 1.0f).enumIs(mode, Mode.Rainbow)
    private val brightness by fsetting("Brightness", 1.0f, 0.0f, 1.0f).enumIs(mode, Mode.Rainbow)
    private val color = csetting("ListColor", Color(208, 152, 255)).enumIs(mode, Mode.Custom)

    private val currentRowStep: Float
        get() = rowHeight + spacing

    private data class InfoRenderState(
        val currentInfo: String,
        val previousInfo: String,
        val animatedInfoWidth: Float,
        val swapProgress: Float,
        val isAnimating: Boolean
    )

    private class ModuleRow(val module: AbstractModule) {
        var active: Boolean = shouldShow(module)
        val slideSpring = SpringValue(0f, { SpringSpec.spatialDefault() }, epsilon = 0.002f)
        val ySpring = SpringValue(-1f, { SpringSpec.spatialFast() }, epsilon = 0.05f)
        var yInitialized = false

        private var currentInfo: String = ""
        private var previousInfo: String = ""
        private var infoInitialized = false
        private val infoWidthSpring = SpringValue(0f, { SpringSpec.spatialFast() }, epsilon = 0.05f)
        private val infoSwapSpring = SpringValue(1f, { SpringSpec.spatialFast() }, epsilon = 0.002f)

        fun updateState() {
            active = shouldShow(module)
        }

        fun sampleInfoState(): InfoRenderState {
            val font = FontRenderers.ui
            val latest = module.getHudInfo()?.trim().orEmpty()
            val targetInfoW = if (latest.isNotEmpty()) font.getStringWidth(" $latest") else 0f

            if (!infoInitialized) {
                currentInfo = latest
                previousInfo = ""
                infoWidthSpring.snapTo(targetInfoW)
                infoSwapSpring.snapTo(1f)
                infoInitialized = true
            } else if (latest != currentInfo) {
                previousInfo = currentInfo
                currentInfo = latest
                infoSwapSpring.snapTo(0f)
            }

            val animW = infoWidthSpring.animateTo(targetInfoW).coerceAtLeast(0f)
            val swap = infoSwapSpring.animateTo(1f)
            if (infoSwapSpring.isSettled && swap >= 0.99f) {
                previousInfo = ""
            }
            val animating = !infoSwapSpring.isSettled || !infoWidthSpring.isSettled || previousInfo.isNotEmpty()
            return InfoRenderState(currentInfo, previousInfo, animW, swap, animating)
        }

        fun measureWidth(): Float {
            val font = FontRenderers.ui
            val nameW = font.getStringWidth(module.getName())
            val info = module.getHudInfo()?.trim().orEmpty()
            val infoW = if (info.isNotEmpty()) font.getStringWidth(" $info") else 0f
            val accentW = if (sideLine.value) sideLineWidth.value.toFloat() + 3.5f else 0f
            return 6f + nameW + infoW + 6f + accentW
        }

        fun isDoneHiding(): Boolean = !active && slideSpring.value <= 0.015f
    }

    private val rows = mutableListOf<ModuleRow>()
    private var firstToRun = true
    private var reverseX = false
    private var reverseY = false

    // Fixed anchor box matching original ModuleListHUD so all 4 screen quadrants
    // (top-left, top-right, bottom-left, bottom-right) stay strictly anchored without drifting.
    override var height: Float = 20f
    override var width: Float = 60f

    private fun shouldShow(module: AbstractModule): Boolean {
        return module.isEnabled && module.isVisible && !module.isHidden()
    }

    init {
        fun handleChange(module: AbstractModule) {
            val show = shouldShow(module)
            synchronized(rows) {
                val existing = rows.firstOrNull { it.module == module }
                if (existing != null) {
                    existing.active = show
                } else if (show) {
                    rows.add(ModuleRow(module))
                }
            }
        }

        listener<ModuleEvent.Toggle> { handleChange(it.module) }
        safeEventListener<ModuleEvent.VisibleChange> { handleChange(it.module) }
    }

    private fun ensureInitialized() {
        if (!firstToRun) return
        ModuleManager.moduleList
            .filter(::shouldShow)
            .forEach { mod ->
                if (rows.none { it.module == mod }) {
                    val row = ModuleRow(mod)
                    row.slideSpring.snapTo(1f)
                    rows.add(row)
                }
            }
        firstToRun = false
    }

    private fun updateDirections() {
        reverseX = x > mc.window.guiScaledWidth / 2f
        reverseY = y > mc.window.guiScaledHeight / 2f
    }

    private fun computeRowTargetY(index: Int, totalCount: Int): Float {
        val step = currentRowStep
        var y1 = y + index * step
        if (reverseY) {
            y1 -= totalCount * step - height
        }
        return y1
    }

    override fun prepareEditorLayout() {
        width = 60f
        height = 20f
        updateDirections()
    }

    override fun onRender(context: GuiGraphicsExtractor) {
        updateDirections()

        synchronized(rows) {
            ensureInitialized()
            rows.forEach(ModuleRow::updateState)

            rows.sortBy { row ->
                val w = row.measureWidth()
                if (reverseY) w else -w
            }

            val totalCount = rows.size
            rows.forEachIndexed { index, row ->
                val targetY = computeRowTargetY(index, totalCount)
                if (!row.yInitialized || dragging) {
                    row.ySpring.snapTo(targetY)
                    row.yInitialized = true
                }
                val currentY = row.ySpring.animateTo(targetY)
                val slide = row.slideSpring.animateTo(if (row.active) 1f else 0f)
                val infoState = row.sampleInfoState()
                if (slide <= 0.015f) return@forEachIndexed

                renderChipRow(
                    context = context,
                    name = row.module.getName(),
                    infoState = infoState,
                    rowY = currentY,
                    slide = slide,
                    index = index
                )
            }

            rows.removeIf { it.isDoneHiding() }
        }
    }

    override fun DrawScope.renderEditorPreview(mouseX: Float, mouseY: Float) {
        updateDirections()
        synchronized(rows) {
            ensureInitialized()
            val hasVisible = rows.any { shouldShow(it.module) }
            if (hasVisible) {
                onRender(context)
                return
            }
        }

        val font = FontRenderers.ui
        val samples = listOf(
            "AutoCrystal" to "14.2",
            "KillAura" to "Single",
            "Surround" to ""
        ).let { list -> if (reverseY) list.reversed() else list }

        samples.forEachIndexed { idx, (name, info) ->
            val rowY = computeRowTargetY(idx, samples.size)
            val infoW = if (info.isNotEmpty()) font.getStringWidth(" $info") else 0f
            renderChipRow(
                context = context,
                name = name,
                infoState = InfoRenderState(info, "", infoW, 1f, false),
                rowY = rowY,
                slide = 1f,
                index = idx
            )
        }
    }

    private fun renderChipRow(
        context: GuiGraphicsExtractor,
        name: String,
        infoState: InfoRenderState,
        rowY: Float,
        slide: Float,
        index: Int
    ) {
        val font = FontRenderers.ui
        val scheme = UiSetting.getM3Scheme()
        val alpha = slide.coerceIn(0f, 1f)
        val accentW = if (sideLine.value) sideLineWidth.value.toFloat() else 0f
        val accentGap = if (sideLine.value) 3.5f else 0f
        val nameW = font.getStringWidth(name)

        val chipW = 6f + nameW + infoState.animatedInfoWidth + 6f + accentW + accentGap
        // Anchor left edge to x when reverseX == false; anchor right edge to x + width when reverseX == true
        val animationXOffset = if (reverseX) {
            chipW * 0.85f * (1f - slide)
        } else {
            -chipW * 0.85f * (1f - slide)
        }
        val chipX = animationXOffset + (if (reverseX) x + width - chipW else x)

        val accentColor = generateColor(index)
        val curRowH = rowHeight
        val rowScale = (0.90f + 0.10f * slide).coerceIn(0.82f, 1.06f)
        val pivotX = if (reverseX) chipX + chipW else chipX
        val pivotY = rowY + curRowH * 0.5f

        context.pose().pushMatrix()
        context.pose().translate(pivotX, pivotY)
        context.pose().scale(rowScale, rowScale)
        context.pose().translate(-pivotX, -pivotY)
        try {
            if (drawBG.value) {
                UiSetting.drawHudCard(
                    matrices = context.pose(),
                    x = chipX,
                    y = rowY,
                    width = chipW,
                    height = curRowH,
                    preset = UiSetting.HudCardPreset.LIST_CHIP,
                    alphaFactor = alpha
                )
            }

            if (sideLine.value) {
                val barH = (curRowH - 5f).coerceAtLeast(3.5f)
                val barY = rowY + (curRowH - barH) * 0.5f
                val barX = if (reverseX) {
                    chipX + chipW - accentW - 2f
                } else {
                    chipX + 2f
                }
                val barColor = if (sync.value) accentColor else sideColor.value
                M3Shapes.drawPill(
                    context.pose(),
                    barX,
                    barY,
                    accentW.coerceAtLeast(1.6f),
                    barH,
                    M3Shapes.scaleAlpha(barColor, alpha)
                )
            }

            val textY = centeredTextY(rowY, curRowH, font)
            val contentLeft = if (reverseX) chipX + 6f else chipX + 6f + accentW + accentGap

            val nameColor = M3Shapes.scaleAlpha(
                if (mode.value == Mode.GuiSync) {
                    M3Shapes.lerpColor(scheme.onSurface, accentColor, 0.35f)
                } else {
                    accentColor
                },
                alpha
            )
            drawHudText(context, name, contentLeft, textY, nameColor, withShadow = !drawBG.value, font = font)

            val hasCur = infoState.currentInfo.isNotEmpty()
            val hasPrev = infoState.previousInfo.isNotEmpty()
            if (!hasCur && !hasPrev) return

            val infoX = contentLeft + nameW
            if (!infoState.isAnimating) {
                if (hasCur) {
                    val infoCol = M3Shapes.scaleAlpha(scheme.onSurfaceVariant, alpha)
                    drawHudText(context, " ${infoState.currentInfo}", infoX, textY, infoCol, withShadow = !drawBG.value, font = font)
                }
                return
            }

            // Smooth spring vertical swap + clip inside row bounds when hudInfo appears/changes/disappears
            val swap = infoState.swapProgress
            val swapClamped = swap.coerceIn(0f, 1f)
            val travel = curRowH * 0.62f

            Render2DEngine.addWindow(
                context.pose(),
                Render2DEngine.Rectangle(chipX, rowY, chipX + chipW, rowY + curRowH)
            )
            try {
                if (hasPrev && swapClamped < 0.98f) {
                    val prevAlpha = alpha * (1f - swapClamped)
                    val prevColor = M3Shapes.scaleAlpha(scheme.onSurfaceVariant, prevAlpha)
                    if (prevColor.alpha > 4) {
                        font.drawString(
                            context.pose(),
                            " ${infoState.previousInfo}",
                            infoX,
                            textY - travel * swapClamped,
                            prevColor.rgb,
                            false
                        )
                    }
                }

                if (hasCur && swapClamped > 0.02f) {
                    val curAlpha = alpha * swapClamped
                    val curColor = M3Shapes.scaleAlpha(scheme.onSurfaceVariant, curAlpha)
                    if (curColor.alpha > 4) {
                        font.drawString(
                            context.pose(),
                            " ${infoState.currentInfo}",
                            infoX,
                            textY + travel * (1f - swap),
                            curColor.rgb,
                            false
                        )
                    }
                }
            } finally {
                Render2DEngine.popWindow()
            }
        } finally {
            context.pose().popMatrix()
        }
    }

    override fun rearrange() {
        updateDirections()
        synchronized(rows) {
            val totalCount = rows.size
            rows.forEachIndexed { index, row ->
                row.ySpring.snapTo(computeRowTargetY(index, totalCount))
                row.yInitialized = true
            }
        }
    }

    private fun generateColor(index: Int): Color {
        val scheme = UiSetting.getM3Scheme()
        return when (mode.value) {
            Mode.Rainbow -> Render2DEngine.rainbow(speed, index * 18, saturation, brightness, 1f)
            Mode.GuiSync -> {
                val wave = ((sin((System.currentTimeMillis() * 0.0022) + index * 0.45) + 1.0) * 0.5).toFloat()
                M3Shapes.lerpColor(scheme.primary, scheme.tertiary, wave)
            }
            Mode.Custom -> color.value
            else -> scheme.primary
        }
    }

    enum class Mode {
        GuiSync, Rainbow, Custom
    }
}
