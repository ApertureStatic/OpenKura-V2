package dev.dyzjct.kura.gui.clickgui

import dev.dyzjct.kura.gui.clickgui.animation.impl.SpringAnimationStrategy
import dev.dyzjct.kura.gui.clickgui.component.Panel
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.HUDModule
import dev.dyzjct.kura.module.ModuleManager
import dev.dyzjct.kura.module.modules.client.ClickGui
import dev.dyzjct.kura.module.modules.client.HUDEditor
import dev.dyzjct.kura.module.modules.client.UiSetting
import dev.dyzjct.kura.system.render.m3.M3Shapes
import dev.dyzjct.kura.system.render.m3.SpringSpec
import dev.dyzjct.kura.system.render.m3.SpringValue
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import com.mojang.blaze3d.platform.InputConstants
import kotlin.math.abs
import kotlin.math.roundToInt

object HudEditorScreen : GuiScreen() {
    private val mc = Minecraft.getInstance()
    private val hudPanel: Panel

    private var snapEnabled = true
    private var activeGuideX: Float? = null
    private var activeGuideY: Float? = null
    private var activeHud: HUDModule? = null

    private var snapBtnRect = FloatArray(4)
    private var resetBtnRect = FloatArray(4)
    private var guiBtnRect = FloatArray(4)

    // Toolbar & coordinate pill springs
    private val snapBtnSpring = SpringValue(0f, { SpringSpec.spatialBounce() }, epsilon = 0.002f)
    private val resetBtnSpring = SpringValue(0f, { SpringSpec.spatialBounce() }, epsilon = 0.002f)
    private val guiBtnSpring = SpringValue(0f, { SpringSpec.spatialBounce() }, epsilon = 0.002f)
    private val pillAlphaSpring = SpringValue(0f, { SpringSpec.spatialFast() }, epsilon = 0.003f)
    private val pillXSpring = SpringValue(0f, { SpringSpec.spatialFast() }, epsilon = 0.05f)
    private val pillYSpring = SpringValue(0f, { SpringSpec.spatialFast() }, epsilon = 0.05f)
    private var pillInitialized = false
    private var lastBadgeLabel = ""

    private const val SNAP_THRESHOLD = 5.5f
    private const val SAFE_MARGIN = 8f

    init {
        hudPanel = Panel(
            ModuleManager.hudModules,
            Category.HUD,
            this,
            5f,
            38f,
            105f,
            16f,
            DrawDelegateSelector.currentDrawDelegate
        )
        elements.add(hudPanel)
        container.addAll(elements)
    }

    override fun extractRenderState(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        val mx = mouseX.toFloat()
        val my = mouseY.toFloat()
        val scheme = UiSetting.getM3Scheme()
        val screenW = mc.window.guiScaledWidth.toFloat().coerceAtLeast(1f)
        val screenH = mc.window.guiScaledHeight.toFloat().coerceAtLeast(1f)

        activeGuideX = null
        activeGuideY = null

        val shiftHeld = dev.dyzjct.kura.util.player.KeyboardUtils.isShiftDown

        // Update dragged HUD position with magnetic snapping
        val dragged = ModuleManager.hudModules.firstOrNull { it.isEnabled && it.isDragging }
        if (dragged != null) {
            activeHud = dragged
            val (rawX, rawY) = dragged.getRawDragTarget(mx, my)
            val (finalX, finalY) = if (snapEnabled && !shiftHeld) {
                applyMagneticSnap(dragged, rawX, rawY, screenW, screenH)
            } else {
                rawX to rawY
            }
            dragged.setEditorPosition(finalX, finalY)
        }

        // Subtle alignment grid overlay while dragging
        if (dragged != null && snapEnabled && !shiftHeld) {
            val guideMuted = M3Shapes.withAlpha(scheme.outlineVariant, 75)
            M3Shapes.drawDashedLine(context.pose(), screenW * 0.5f, 0f, screenW * 0.5f, screenH, 4f, 4f, 0.8f, guideMuted)
            M3Shapes.drawDashedLine(context.pose(), 0f, screenH * 0.5f, screenW, screenH * 0.5f, 4f, 4f, 0.8f, guideMuted)
        }

        // Render all enabled HUDs cleanly once (dragged HUD drawn last so it stays on top)
        val enabledHuds = ModuleManager.hudModules.filter { it.isEnabled }
        val orderedHuds = if (dragged != null) {
            enabledHuds.filter { it !== dragged } + dragged
        } else {
            enabledHuds
        }

        val hoveringPanel = hudPanel.isHovering(mx, my)
        var hoveredHud: HUDModule? = null

        for (hud in orderedHuds) {
            hud.prepareEditorLayout()
            // Resolve with the editor's prepared dimensions before the DrawScope and the
            // selection border are built, so drawing, border and hitbox use the same x/y.
            // A HUD that is currently being dragged already owns its position.
            if (!hud.isDragging) {
                hud.applyScreenLayout()
            }
            context.nextStratum()
            hud.renderDelegate(context, mx, my)
            context.nextStratum()

            val isHover = !hoveringPanel && hud.isHovering(mx, my)
            if (isHover) hoveredHud = hud

            val hoverAmt = hud.editorHoverSpring.animateTo(if (isHover || hud.isDragging) 1f else 0f).coerceIn(0f, 1f)
            val dragAmt = hud.editorDragSpring.animateTo(if (hud.isDragging) 1f else 0f).coerceIn(0f, 1.15f)

            val pad = 1.5f + dragAmt * 1.2f
            val boxX = hud.x - pad
            val boxY = hud.y - pad
            val boxW = hud.width.coerceAtLeast(12f) + pad * 2f
            val boxH = hud.height.coerceAtLeast(12f) + pad * 2f
            val boxR = UiSetting.expressiveRadius(UiSetting.ShapeToken.SMALL).coerceAtMost(minOf(boxW, boxH) * 0.5f)

            val borderColor = M3Shapes.lerpColor(
                M3Shapes.withAlpha(scheme.outlineVariant, 72),
                if (hud.isDragging) scheme.primary else scheme.tertiary,
                hoverAmt
            )
            if (hoverAmt > 0.02f) {
                val fillTint = M3Shapes.withAlpha(
                    if (hud.isDragging) scheme.primaryContainer else scheme.surfaceContainerHighest,
                    (22 * hoverAmt + 14 * dragAmt.coerceIn(0f, 1f)).toInt()
                )
                M3Shapes.drawRoundedRect(context.pose(), boxX, boxY, boxW, boxH, boxR, fillTint)
            }
            M3Shapes.drawRoundedOutline(
                context.pose(),
                boxX,
                boxY,
                boxW,
                boxH,
                boxR,
                if (hud.isDragging) 1.25f else 0.75f + 0.35f * hoverAmt,
                borderColor
            )
        }

        // Draw active snap guide lines on top of HUDs
        activeGuideX?.let { gx ->
            M3Shapes.drawDashedLine(context.pose(), gx, 0f, gx, screenH, 4f, 3f, 0.95f, scheme.primary)
        }
        activeGuideY?.let { gy ->
            M3Shapes.drawDashedLine(context.pose(), 0f, gy, screenW, gy, 4f, 3f, 0.95f, scheme.primary)
        }

        // Spring-gliding minimal Name + Coordinate Pill for hovered/dragged HUD
        val badgeHud = dragged ?: hoveredHud
        renderHudCoordinatePill(context, badgeHud, screenW, screenH)

        // Render HUD Panel & animations
        super.extractRenderState(context, mouseX, mouseY, delta)

        // Render Bottom-Center Minimalist Dock on its own top stratum so HUDs never bleed through
        context.nextStratum()
        renderBottomToolbar(context, mx, my, screenW, screenH, shiftHeld)
    }

    private fun renderHudCoordinatePill(context: GuiGraphicsExtractor, hud: HUDModule?, screenW: Float, screenH: Float) {
        val pillAnim = pillAlphaSpring.animateTo(if (hud != null) 1f else 0f)
        val alpha = pillAnim.coerceIn(0f, 1f)
        if (alpha <= 0.015f) {
            if (hud == null) pillInitialized = false
            return
        }

        val scheme = UiSetting.getM3Scheme()
        val drawDelegate = container.drawDelegate
        if (hud != null) {
            lastBadgeLabel = "${hud.getName()} · ${hud.x.roundToInt()}, ${hud.y.roundToInt()}"
        }
        val pillW = drawDelegate.getStringWidth(lastBadgeLabel) + 12f
        val pillH = 15f

        if (hud != null) {
            val targetX = (hud.x + (hud.width - pillW) * 0.5f).coerceIn(6f, (screenW - pillW - 6f).coerceAtLeast(6f))
            val preferAbove = hud.y - pillH - 5f >= 8f
            val targetY = if (preferAbove) {
                hud.y - pillH - 5f
            } else {
                (hud.y + hud.height + 5f).coerceAtMost((screenH - pillH - 42f).coerceAtLeast(6f))
            }
            if (!pillInitialized) {
                pillXSpring.snapTo(targetX)
                pillYSpring.snapTo(targetY)
                pillInitialized = true
            } else {
                pillXSpring.animateTo(targetX)
                pillYSpring.animateTo(targetY)
            }
        }

        val pillX = pillXSpring.update()
        val pillY = pillYSpring.update()
        val scale = (0.90f + 0.10f * pillAnim).coerceIn(0.84f, 1.05f)
        val draggingNow = hud?.isDragging == true
        val cx = pillX + pillW * 0.5f
        val cy = pillY + pillH * 0.5f

        context.pose().pushMatrix()
        context.pose().translate(cx, cy)
        context.pose().scale(scale, scale)
        context.pose().translate(-cx, -cy)
        try {
            M3Shapes.drawM3Card(
                matrices = context.pose(),
                x = pillX,
                y = pillY,
                width = pillW,
                height = pillH,
                radius = pillH * 0.5f,
                fillColor = M3Shapes.scaleAlpha(
                    if (draggingNow) scheme.primaryContainer else scheme.surfaceContainerHighest,
                    alpha * 0.95f
                ),
                outlineColor = M3Shapes.scaleAlpha(
                    if (draggingNow) scheme.primary else scheme.outlineVariant,
                    alpha * (if (draggingNow) 0.8f else 0.4f)
                ),
                outlineWidth = 0.75f,
                elevation = if (UiSetting.uiShadow) 1.8f else 0f,
                shadowAlpha = alpha
            )
            drawDelegate.drawText(
                context.pose(),
                lastBadgeLabel,
                pillX + 6f,
                pillY + (pillH - drawDelegate.textHeight) * 0.5f,
                M3Shapes.scaleAlpha(if (draggingNow) scheme.onPrimaryContainer else scheme.onSurface, alpha)
            )
        } finally {
            context.pose().popMatrix()
        }
    }

    private fun renderBottomToolbar(
        context: GuiGraphicsExtractor,
        mx: Float,
        my: Float,
        screenW: Float,
        screenH: Float,
        shiftHeld: Boolean
    ) {
        val screenAlpha = (animationStrategy as? SpringAnimationStrategy)?.currentAlpha ?: 1f
        if (screenAlpha <= 0.01f) return
        val dockRise = (1f - screenAlpha) * 12f

        val scheme = UiSetting.getM3Scheme()
        val drawDelegate = container.drawDelegate

        val snapText = when {
            shiftHeld -> "Free Drag"
            snapEnabled -> "Snap: ON"
            else -> "Snap: OFF"
        }
        val resetText = "Reset"
        val guiText = "ClickGUI"

        val padX = 4f
        val btnH = 16f
        val barH = 22f
        val gap = 4f

        val snapW = drawDelegate.getStringWidth(snapText) + 14f
        val resetW = drawDelegate.getStringWidth(resetText) + 14f
        val guiW = drawDelegate.getStringWidth(guiText) + 14f

        val barW = padX + snapW + gap + resetW + gap + guiW + padX
        val barX = (screenW - barW) * 0.5f
        val barY = screenH - barH - 12f + dockRise

        M3Shapes.withGlobalAlpha(screenAlpha) {
            M3Shapes.drawM3Card(
                matrices = context.pose(),
                x = barX,
                y = barY,
                width = barW,
                height = barH,
                radius = barH * 0.5f,
                fillColor = UiSetting.getHudSurface(UiSetting.SurfaceLevel.HIGHEST, alphaBoost = 28),
                outlineColor = UiSetting.getHudOutlineColor(0.45f),
                outlineWidth = 0.8f,
                elevation = if (UiSetting.uiShadow) 2.5f else 0f
            )

            var cursorX = barX + padX
            val btnY = barY + (barH - btnH) * 0.5f
            val btnR = btnH * 0.5f

            fun drawDockButton(
                width: Float,
                label: String,
                spring: SpringValue,
                activeBg: java.awt.Color,
                activeFg: java.awt.Color,
                idleBg: java.awt.Color,
                idleFg: java.awt.Color,
                rectOut: FloatArray
            ) {
                rectOut[0] = cursorX
                rectOut[1] = btnY
                rectOut[2] = cursorX + width
                rectOut[3] = btnY + btnH
                val hover = mx in rectOut[0]..rectOut[2] && my in rectOut[1]..rectOut[3]
                val anim = spring.animateTo(if (hover) 1f else 0f)
                val clamped = anim.coerceIn(0f, 1f)
                val scale = (1f + 0.03f * anim).coerceIn(0.92f, 1.07f)
                val cx = cursorX + width * 0.5f
                val cy = btnY + btnH * 0.5f

                context.pose().pushMatrix()
                context.pose().translate(cx, cy)
                context.pose().scale(scale, scale)
                context.pose().translate(-cx, -cy)
                try {
                    val bg = M3Shapes.lerpColor(idleBg, activeBg, clamped)
                    val fg = M3Shapes.lerpColor(idleFg, activeFg, clamped)
                    if (bg.alpha > 2) {
                        M3Shapes.drawRoundedRect(context.pose(), cursorX, btnY, width, btnH, btnR, bg)
                    }
                    drawDelegate.drawText(
                        context.pose(),
                        label,
                        cursorX + (width - drawDelegate.getStringWidth(label)) * 0.5f,
                        btnY + (btnH - drawDelegate.textHeight) * 0.5f,
                        fg
                    )
                } finally {
                    context.pose().popMatrix()
                }
                cursorX += width + gap
            }

            val snapOn = snapEnabled && !shiftHeld
            drawDockButton(
                width = snapW,
                label = snapText,
                spring = snapBtnSpring,
                activeBg = if (snapOn) scheme.primary else scheme.surfaceContainerHigh,
                activeFg = if (snapOn) scheme.onPrimary else scheme.onSurface,
                idleBg = if (snapOn) M3Shapes.withAlpha(scheme.primary, 48) else java.awt.Color(0, 0, 0, 0),
                idleFg = if (snapOn) scheme.primary else scheme.onSurfaceVariant,
                rectOut = snapBtnRect
            )

            drawDockButton(
                width = resetW,
                label = resetText,
                spring = resetBtnSpring,
                activeBg = scheme.surfaceContainerHigh,
                activeFg = scheme.onSurface,
                idleBg = java.awt.Color(0, 0, 0, 0),
                idleFg = scheme.onSurfaceVariant,
                rectOut = resetBtnRect
            )

            drawDockButton(
                width = guiW,
                label = guiText,
                spring = guiBtnSpring,
                activeBg = scheme.primaryContainer,
                activeFg = scheme.onPrimaryContainer,
                idleBg = M3Shapes.withAlpha(scheme.primaryContainer, 150),
                idleFg = scheme.onPrimaryContainer,
                rectOut = guiBtnRect
            )
        }
    }

    private fun applyMagneticSnap(
        dragged: HUDModule,
        rawX: Float,
        rawY: Float,
        screenW: Float,
        screenH: Float
    ): Pair<Float, Float> {
        val w = dragged.width.coerceAtLeast(10f)
        val h = dragged.height.coerceAtLeast(10f)
        var bestX = rawX
        var bestDistX = SNAP_THRESHOLD
        var guideX: Float? = null

        var bestY = rawY
        var bestDistY = SNAP_THRESHOLD
        var guideY: Float? = null

        fun trySnapX(candidateX: Float, guideLineX: Float) {
            val d = abs(rawX - candidateX)
            if (d < bestDistX) {
                bestDistX = d
                bestX = candidateX
                guideX = guideLineX
            }
        }

        fun trySnapY(candidateY: Float, guideLineY: Float) {
            val d = abs(rawY - candidateY)
            if (d < bestDistY) {
                bestDistY = d
                bestY = candidateY
                guideY = guideLineY
            }
        }

        // Screen center & safe margins
        trySnapX(screenW * 0.5f - w * 0.5f, screenW * 0.5f)
        trySnapX(SAFE_MARGIN, SAFE_MARGIN)
        trySnapX(screenW - SAFE_MARGIN - w, screenW - SAFE_MARGIN)

        trySnapY(screenH * 0.5f - h * 0.5f, screenH * 0.5f)
        trySnapY(SAFE_MARGIN, SAFE_MARGIN)
        trySnapY(screenH - SAFE_MARGIN - h, screenH - SAFE_MARGIN)

        // Snap to other enabled HUD edges & centers
        for (other in ModuleManager.hudModules) {
            if (!other.isEnabled || other === dragged) continue
            val ox = other.x
            val oy = other.y
            val ow = other.width.coerceAtLeast(10f)
            val oh = other.height.coerceAtLeast(10f)

            // X alignments: left-left, right-right, center-center, left-to-right+4, right-to-left-4
            trySnapX(ox, ox)
            trySnapX(ox + ow - w, ox + ow)
            trySnapX(ox + ow * 0.5f - w * 0.5f, ox + ow * 0.5f)
            trySnapX(ox + ow + 4f, ox + ow)
            trySnapX(ox - w - 4f, ox)

            // Y alignments: top-top, bottom-bottom, center-center, top-to-bottom+4, bottom-to-top-4
            trySnapY(oy, oy)
            trySnapY(oy + oh - h, oy + oh)
            trySnapY(oy + oh * 0.5f - h * 0.5f, oy + oh * 0.5f)
            trySnapY(oy + oh + 4f, oy + oh)
            trySnapY(oy - h - 4f, oy)
        }

        activeGuideX = guideX
        activeGuideY = guideY
        return bestX to bestY
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        val mx = mouseX.toFloat()
        val my = mouseY.toFloat()

        if (button == 0) {
            if (mx in snapBtnRect[0]..snapBtnRect[2] && my in snapBtnRect[1]..snapBtnRect[3]) {
                snapBtnSpring.impulse(-3.2f)
                snapEnabled = !snapEnabled
                return true
            }
            if (mx in resetBtnRect[0]..resetBtnRect[2] && my in resetBtnRect[1]..resetBtnRect[3]) {
                resetBtnSpring.impulse(-3.2f)
                resetUiComponentPositions()
                // Reset is an explicit user action, so pull HUDs into the safe area and
                // store that layout. Merely opening the editor must not move them.
                ModuleManager.hudModules.forEach { hud ->
                    hud.applyScreenLayout()
                    hud.resetEditorPosition(SAFE_MARGIN)
                    if (hud.isEnabled) {
                        hud.capturePosition()
                    }
                }
                return true
            }
            if (mx in guiBtnRect[0]..guiBtnRect[2] && my in guiBtnRect[1]..guiBtnRect[3]) {
                guiBtnSpring.impulse(-3.2f)
                ClickGui.enable()
                return true
            }
        }

        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true
        }

        // Right-click any HUD on canvas to expand its settings in the HUD Panel
        if (button == 1) {
            val clickedHud = ModuleManager.hudModules.asReversed().firstOrNull { it.isEnabled && it.isHovering(mx, my) }
            if (clickedHud != null) {
                hudPanel.focusModuleSettings(clickedHud)
                return true
            }
        }

        return ModuleManager.hudModules.asReversed().any { it.mouseClicked(mx, my, button) }
    }

    override fun mouseReleased(mouseX: Double, mouseY: Double, button: Int): Boolean {
        var handled = super.mouseReleased(mouseX, mouseY, button)
        val mx = mouseX.toFloat()
        val my = mouseY.toFloat()
        ModuleManager.hudModules.asReversed().forEach {
            if (it.mouseReleased(mx, my, button)) {
                handled = true
            }
        }
        return handled
    }

    override fun keyTyped(keyCode: Int): Boolean {
        if (super.keyTyped(keyCode)) {
            return true
        }
        if (keyCode == HUDEditor.bind && HUDEditor.bind != 0) {
            onClose()
            return true
        }
        return false
    }

    override fun resetUiComponentPositions() {
        super.resetUiComponentPositions()
        ModuleManager.hudModules.forEach { hud ->
            // Resolve the saved anchor for the live screen (needed after a resize), but
            // never apply the editor's safe margin here: doing that on open shifted every
            // HUD that was flush with an edge and made the editor disagree with the game.
            hud.applyScreenLayout()
            hud.keepOnScreen()
        }
    }

    override fun removed() {
        ModuleManager.hudModules.forEach { it.guiClosed() }
        activeGuideX = null
        activeGuideY = null
        activeHud = null
        super.removed()
    }

    override fun onClose() {
        super.onClose()
        HUDEditor.safeDisable()
    }
}
