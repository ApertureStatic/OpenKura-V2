package dev.dyzjct.kura.module.hud

import dev.dyzjct.kura.gui.clickgui.HudEditorScreen
import dev.dyzjct.kura.gui.clickgui.render.DrawScope
import dev.dyzjct.kura.module.HUDModule
import dev.dyzjct.kura.module.modules.client.ClickGui
import dev.dyzjct.kura.module.modules.client.UiSetting
import dev.dyzjct.kura.module.modules.player.Timer
import dev.dyzjct.kura.system.render.m3.M3Shapes
import dev.dyzjct.kura.system.render.m3.SpringSpec
import dev.dyzjct.kura.system.render.m3.SpringValue
import dev.dyzjct.kura.system.render.newfont.FontRenderers
import net.minecraft.client.gui.GuiGraphicsExtractor
import java.util.Locale
import kotlin.math.roundToInt

object TimerHUD : HUDModule(
    name = "TimerHUD", langName = "计时器额度", x = 140f, y = 128f,
    description = "Shows Timer charge, speed and boost/recharge state"
) {
    private const val BASE_WIDTH = 164f
    private const val BASE_HEIGHT = 38f
    private val scale by fsetting("Scale", 1.0f, 0.5f, 2.0f)

    private val appearSpring = SpringValue(0f, { SpringSpec.spatialDefault() }, epsilon = 0.002f)
    private val progressSpring = SpringValue(0f, { SpringSpec.spatialFast() }, epsilon = 0.001f)

    init {
        width = BASE_WIDTH * scale
        height = BASE_HEIGHT * scale
    }

    override fun prepareEditorLayout() {
        width = BASE_WIDTH * scale
        height = BASE_HEIGHT * scale
    }

    override fun onRender(context: GuiGraphicsExtractor) {
        if (mc.gui.screen() is HudEditorScreen) {
            return
        }
        val anim = appearSpring.animateTo(if (Timer.isEnabled) 1f else 0f)
        if (anim <= 0.015f || !anim.isFinite()) return
        renderCard(context, Timer.getTimerHudState(), preview = false, appearProgress = anim)
    }

    override fun DrawScope.renderEditorPreview(mouseX: Float, mouseY: Float) {
        val state = if (Timer.isEnabled) Timer.getTimerHudState()
        else Timer.HudState(0.68f, "Charging", 1.50f, true)
        renderCard(context, state, preview = true, appearProgress = 1f)
    }

    private fun renderCard(context: GuiGraphicsExtractor, state: Timer.HudState, preview: Boolean, appearProgress: Float) {
        prepareEditorLayout()
        val cardW = BASE_WIDTH
        val cardH = BASE_HEIGHT
        val font = FontRenderers.ui
        val scheme = UiSetting.getM3Scheme()
        val alpha = appearProgress.coerceIn(0f, 1f)

        val isRecovery = state.status.startsWith("Recovery")
        val isIdle = state.status.startsWith("Charging") || state.status == "Standby"
        val accentBar = when {
            isRecovery -> scheme.warning
            isIdle -> scheme.tertiary
            else -> scheme.primary
        }

        val target = state.progress.coerceIn(0f, 1f)
        val progress = when {
            preview -> target
            !state.cycling -> target.also(progressSpring::snapTo)
            else -> progressSpring.animateTo(target).coerceIn(0f, 1f)
        }

        val percentText = if (state.cycling) "${(progress * 100f).roundToInt()}%" else "--"
        val multText = "${String.format(Locale.ROOT, "%.2f", state.multiplier)}x"
        val rightInfo = "$multText · $percentText"
        val s = scale * (0.90f + 0.10f * appearProgress).coerceIn(0.75f, 1.08f)

        context.pose().pushMatrix()
        context.pose().translate(x + width * 0.5f, y + height * 0.5f)
        context.pose().scale(s, s)
        context.pose().translate(-cardW * 0.5f, -cardH * 0.5f)
        try {
            UiSetting.drawHudCard(
                matrices = context.pose(),
                x = 0f,
                y = 0f,
                width = cardW,
                height = cardH,
                preset = UiSetting.HudCardPreset.CARD,
                alphaFactor = alpha
            )

            // Compact 2-line minimal layout: Title + Status on left, Speed + % on right, sleek bar below
            val padX = 10f
            val headerY = centeredTextY(5.5f, 13f, font)
            val titleLabel = "Timer"
            font.drawString(
                context.pose(),
                titleLabel,
                padX,
                headerY,
                M3Shapes.scaleAlpha(scheme.onSurface, alpha).rgb
            )

            val statusX = padX + font.getStringWidth("$titleLabel ")
            font.drawString(
                context.pose(),
                state.status,
                statusX,
                headerY,
                M3Shapes.scaleAlpha(accentBar, alpha * 0.9f).rgb
            )

            font.drawString(
                context.pose(),
                rightInfo,
                cardW - padX - font.getStringWidth(rightInfo),
                headerY,
                M3Shapes.scaleAlpha(scheme.onSurfaceVariant, alpha).rgb
            )

            val barY = cardH - 10.5f
            val barW = cardW - padX * 2f
            M3Shapes.drawProgressBar(
                matrices = context.pose(),
                x = padX,
                y = barY,
                width = barW,
                height = 3.6f,
                progress = if (state.cycling) progress else 0f,
                activeColor = M3Shapes.scaleAlpha(accentBar, alpha),
                trackColor = M3Shapes.scaleAlpha(scheme.surfaceContainerHighest, alpha * 0.85f)
            )
        } finally {
            context.pose().popMatrix()
        }
    }
}
