package dev.dyzjct.kura.module.hud

import dev.dyzjct.kura.gui.clickgui.render.DrawScope
import dev.dyzjct.kura.module.HUDModule
import dev.dyzjct.kura.module.modules.client.ClickGui
import dev.dyzjct.kura.module.modules.client.UiSetting
import dev.dyzjct.kura.module.modules.client.UiSetting.Theme
import dev.dyzjct.kura.module.modules.client.UiSetting.theme
import dev.dyzjct.kura.system.render.graphic.Render2DEngine
import dev.dyzjct.kura.system.render.m3.M3Shapes
import dev.dyzjct.kura.system.render.m3.SpringSpec
import dev.dyzjct.kura.system.render.m3.SpringValue
import dev.dyzjct.kura.system.render.newfont.FontRenderers
import dev.dyzjct.kura.util.combat.getTarget
import dev.dyzjct.kura.util.concurrent.runSafe
import dev.dyzjct.kura.util.interfaces.tickDelta
import dev.dyzjct.kura.util.math.MathUtils.clamp
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.player.AbstractClientPlayer
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.player.Player
import java.awt.Color
import java.util.Locale

object TargetHUD : HUDModule(
    name = "TargetHUD",
    langName = "目标显示",
    x = 260f,
    y = 220f
) {
    private val range by dsetting("TargetRange", 8.0, 1.0, 12.0)
    private val scaleSetting by fsetting("Scale", 1.0f, 0.6f, 1.8f)
    private val targetColor by csetting("TargetColor", Color(36, 30, 48, 220)).isTrue { theme == Theme.Custom }
    private val healthColor by csetting("TargetHealthColor", Color(196, 138, 255, 255)).isTrue { theme == Theme.Custom }
    private val resistanceDim by bsetting("ResistanceDim", true)

    private var lastTarget: Player? = null
    private var isTargetNull = true

    private val appearSpring = SpringValue(0f, { SpringSpec.spatialDefault() }, epsilon = 0.002f)
    private val hpSpring = SpringValue(0f, { SpringSpec.spatialFast() }, epsilon = 0.001f)
    private val displayHpSpring = SpringValue(20f, { SpringSpec.spatialFast() }, epsilon = 0.02f)
    private val cardWidthSpring = SpringValue(148f, { SpringSpec.spatialFast() }, epsilon = 0.08f)
    private val trailSpring = SpringValue(0f, SpringSpec.ExpressiveSlowEffects, epsilon = 0.001f)
    private val hurtSpring = SpringValue(0f, { SpringSpec.spatialBounce() }, epsilon = 0.002f)
    private val tiltSpring = SpringValue(0f, { SpringSpec.spatialBounce() }, epsilon = 0.001f)
    private var lastHurtTime = 0
    private var widthInitialized = false

    private const val BASE_WIDTH = 146f
    private const val BASE_HEIGHT = 44f

    init {
        width = BASE_WIDTH
        height = BASE_HEIGHT
        onMotion {
            getTarget(range)?.let { target ->
                if (lastTarget != target) {
                    val hpRatio = computeHpRatio(target)
                    hpSpring.snapTo(hpRatio)
                    trailSpring.snapTo(hpRatio)
                    displayHpSpring.snapTo(target.health)
                }
                lastTarget = target
                isTargetNull = false
            } ?: run {
                isTargetNull = true
            }
        }
    }

    private fun computeHpRatio(player: Player): Float {
        val maxHp = player.maxHealth.coerceAtLeast(1f)
        return (player.health / maxHp).coerceIn(0f, 1f)
    }

    private fun computeCardWidth(targetName: String): Float {
        val nameW = FontRenderers.ui.getStringWidth(targetName)
        return (nameW + 64f).coerceAtLeast(BASE_WIDTH)
    }

    override fun prepareEditorLayout() {
        val s = scaleSetting.coerceIn(0.6f, 1.8f)
        val previewName = lastTarget?.name?.string ?: mc.player?.name?.string ?: "TargetPreview"
        width = computeCardWidth(previewName) * s
        height = BASE_HEIGHT * s
    }

    override fun DrawScope.renderOnGame() {
        val animScale = appearSpring.animateTo(if (isTargetNull) 0f else 1f)
        if (animScale <= 0.02f || !animScale.isFinite()) return

        runSafe {
            val target = lastTarget ?: return@runSafe
            val hpRatio = computeHpRatio(target)
            val absRatio = (target.absorptionAmount / target.maxHealth.coerceAtLeast(1f)).coerceIn(0f, 1f)
            val hurtPct = (Render2DEngine.interpolateFloat(
                clamp(if (target.hurtTime == 0) 0f else target.hurtTime + 1f, 0f, 10f),
                target.hurtTime.toFloat(),
                mc.tickDelta.toDouble()
            ) / 10f).coerceIn(0f, 1f)

            if (target.hurtTime > lastHurtTime) {
                hurtSpring.impulse(3.6f)
                tiltSpring.impulse(if ((target.id and 1) == 0) 0.85f else -0.85f)
            }
            lastHurtTime = target.hurtTime
            val hurtBounce = hurtSpring.animateTo(hurtPct).coerceIn(0f, 1.25f)
            val hurtTilt = tiltSpring.animateTo(0f).coerceIn(-0.08f, 0.08f)

            val smoothHp = hpSpring.animateTo(hpRatio).coerceIn(0f, 1f)
            val rollingHp = displayHpSpring.animateTo(target.health).coerceAtLeast(0f)
            val smoothTrail = if (smoothHp > trailSpring.value) {
                trailSpring.snapTo(smoothHp)
                smoothHp
            } else {
                trailSpring.animateTo(smoothHp).coerceIn(0f, 1f)
            }

            val hasRes = resistanceDim && (target.getEffect(MobEffects.RESISTANCE)?.amplifier ?: 0) > 0

            renderTargetCard(
                context = context,
                target = target,
                name = target.name.string,
                hp = rollingHp,
                absorption = target.absorptionAmount,
                hpRatio = smoothHp,
                trailRatio = smoothTrail,
                absorptionRatio = absRatio,
                hurtLevel = hurtBounce,
                hurtTiltRad = hurtTilt,
                hasResistance = hasRes,
                appearScale = animScale
            )
        }
    }

    override fun DrawScope.renderEditorPreview(mouseX: Float, mouseY: Float) {
        val previewPlayer = lastTarget ?: mc.player
        val previewName = previewPlayer?.name?.string ?: "TargetPreview"
        renderTargetCard(
            context = context,
            target = previewPlayer,
            name = previewName,
            hp = 15.2f,
            absorption = 4.0f,
            hpRatio = 0.76f,
            trailRatio = 0.88f,
            absorptionRatio = 0.2f,
            hurtLevel = 0f,
            hurtTiltRad = 0f,
            hasResistance = false,
            appearScale = 1f
        )
    }

    private fun renderTargetCard(
        context: GuiGraphicsExtractor,
        target: Player?,
        name: String,
        hp: Float,
        absorption: Float,
        hpRatio: Float,
        trailRatio: Float,
        absorptionRatio: Float,
        hurtLevel: Float,
        hurtTiltRad: Float,
        hasResistance: Boolean,
        appearScale: Float
    ) {
        val s = scaleSetting.coerceIn(0.6f, 1.8f)
        val targetCardW = computeCardWidth(name)
        if (!widthInitialized) {
            cardWidthSpring.snapTo(targetCardW)
            widthInitialized = true
        }
        val cardW = cardWidthSpring.animateTo(targetCardW).coerceAtLeast(BASE_WIDTH)
        val cardH = BASE_HEIGHT
        width = cardW * s
        height = cardH * s

        val scheme = UiSetting.getM3Scheme()
        val font = FontRenderers.ui
        val cardBg = if (theme == Theme.Custom) {
            M3Shapes.withAlpha(targetColor, UiSetting.hudBgAlpha)
        } else {
            UiSetting.getHudSurface(UiSetting.SurfaceLevel.HIGH, alphaBoost = 4)
        }
        val barColor = if (theme == Theme.Custom) {
            healthColor
        } else {
            when {
                hpRatio < 0.30f -> scheme.error
                hpRatio < 0.60f -> scheme.warning
                else -> scheme.primary
            }
        }
        val outlineColor = if (hurtLevel > 0.08f) {
            M3Shapes.lerpColor(
                UiSetting.getHudOutlineColor(0.32f) ?: Color(0, 0, 0, 0),
                scheme.error,
                hurtLevel.coerceIn(0f, 1f)
            )
        } else {
            UiSetting.getHudOutlineColor(0.32f)
        }

        val scale = (appearScale * (1f - hurtLevel * 0.042f)).coerceIn(0.05f, 1.16f)
        val alphaFactor = appearScale.coerceIn(0f, 1f)
        val slideY = (1f - alphaFactor) * 6f

        context.pose().pushMatrix()
        context.pose().translate(x + width * 0.5f, y + height * 0.5f + slideY)
        if (kotlin.math.abs(hurtTiltRad) > 0.001f) {
            context.pose().rotate(hurtTiltRad)
        }
        context.pose().scale(scale * s, scale * s)
        context.pose().translate(-cardW * 0.5f, -cardH * 0.5f)
        try {
            UiSetting.drawHudCard(
                matrices = context.pose(),
                x = 0f,
                y = 0f,
                width = cardW,
                height = cardH,
                preset = UiSetting.HudCardPreset.CARD,
                alphaFactor = alphaFactor,
                fillColorOverride = cardBg,
                outlineColorOverride = outlineColor,
                outlineWidthOverride = if (hurtLevel > 0.1f) 1.15f else 0.75f
            )

            // Minimalist avatar + clean rounded hurt/resistance tint
            val avatarSize = 28f
            val avatarX = 8f
            val avatarY = (cardH - avatarSize) * 0.5f
            val avatarR = UiSetting.expressiveRadius(UiSetting.ShapeToken.EXTRA_SMALL)

            if (target is AbstractClientPlayer) {
                drawTargetFace(context, target, avatarX, avatarY, avatarSize)
            } else {
                M3Shapes.drawRoundedRect(
                    context.pose(),
                    avatarX,
                    avatarY,
                    avatarSize,
                    avatarSize,
                    avatarR,
                    M3Shapes.scaleAlpha(scheme.primaryContainer, alphaFactor)
                )
                val letter = name.firstOrNull()?.uppercaseChar()?.toString() ?: "T"
                font.drawString(
                    context.pose(),
                    letter,
                    avatarX + avatarSize * 0.5f - font.getStringWidth(letter) * 0.5f,
                    centeredTextY(avatarY, avatarSize, font),
                    M3Shapes.scaleAlpha(scheme.onPrimaryContainer, alphaFactor).rgb
                )
            }

            if (hurtLevel > 0.04f) {
                M3Shapes.drawRoundedRect(
                    context.pose(),
                    avatarX,
                    avatarY,
                    avatarSize,
                    avatarSize,
                    avatarR,
                    Color(scheme.error.red, scheme.error.green, scheme.error.blue, (125 * hurtLevel.coerceIn(0f, 1f) * alphaFactor).toInt())
                )
            }

            if (hasResistance) {
                M3Shapes.drawRoundedRect(
                    context.pose(),
                    avatarX,
                    avatarY,
                    avatarSize,
                    avatarSize,
                    avatarR,
                    Color(0, 0, 0, (95 * alphaFactor).toInt())
                )
            }

            val contentX = avatarX + avatarSize + 8f
            val contentW = (cardW - contentX - 9f).coerceAtLeast(36f)

            // Single clean header row: Name on left, rolling HP (+abs) on right!
            val hpStr = String.format(Locale.ROOT, "%.1f", hp)
            val absStr = if (absorption > 0.05f) String.format(Locale.ROOT, "+%.1f", absorption) else ""
            val absW = if (absStr.isNotEmpty()) font.getStringWidth(" $absStr") else 0f
            val hpW = font.getStringWidth(hpStr)
            val rightStatsW = hpW + absW

            val maxNameW = (contentW - rightStatsW - 6f).coerceAtLeast(24f)
            val clippedName = if (font.getStringWidth(name) > maxNameW) {
                font.trimStringToWidth(name, (maxNameW - 5f).toDouble()) + ".."
            } else {
                name
            }

            val headerY = centeredTextY(7f, 13f, font)
            font.drawString(
                context.pose(),
                clippedName,
                contentX,
                headerY,
                M3Shapes.scaleAlpha(scheme.onSurface, alphaFactor).rgb
            )

            val statsX = contentX + contentW - rightStatsW
            font.drawString(
                context.pose(),
                hpStr,
                statsX,
                headerY,
                M3Shapes.scaleAlpha(barColor, alphaFactor).rgb
            )
            if (absStr.isNotEmpty()) {
                font.drawString(
                    context.pose(),
                    " $absStr",
                    statsX + hpW,
                    headerY,
                    M3Shapes.scaleAlpha(scheme.warning, alphaFactor).rgb
                )
            }

            // Sleek hairline-to-pill health bar with smooth damage trail & absorption overlay
            val barY = cardH - 12.5f
            val barH = 4.6f
            val barR = barH * 0.5f
            val trackColor = M3Shapes.scaleAlpha(scheme.surfaceContainerHighest, alphaFactor)
            M3Shapes.drawRoundedRect(context.pose(), contentX, barY, contentW, barH, barR, trackColor)

            if (trailRatio > hpRatio) {
                M3Shapes.drawRoundedRect(
                    context.pose(),
                    contentX,
                    barY,
                    contentW * trailRatio,
                    barH,
                    barR,
                    M3Shapes.scaleAlpha(scheme.errorContainer, alphaFactor * 0.88f)
                )
            }

            if (hpRatio > 0f) {
                M3Shapes.drawRoundedRect(
                    context.pose(),
                    contentX,
                    barY,
                    contentW * hpRatio,
                    barH,
                    barR,
                    M3Shapes.scaleAlpha(barColor, alphaFactor)
                )
            }

            if (absorptionRatio > 0f) {
                M3Shapes.drawRoundedRect(
                    context.pose(),
                    contentX,
                    barY,
                    contentW * absorptionRatio,
                    1.6f,
                    0.8f,
                    M3Shapes.scaleAlpha(scheme.warning, alphaFactor)
                )
            }
        } finally {
            context.pose().popMatrix()
        }
    }

    fun getTargetColor(): TargetColor {
        val scheme = UiSetting.getM3Scheme()
        return when (theme) {
            Theme.Custom -> TargetColor(
                M3Shapes.withAlpha(targetColor, UiSetting.hudBgAlpha),
                M3Shapes.withAlpha(healthColor, 250)
            )
            else -> TargetColor(
                UiSetting.getHudSurface(UiSetting.SurfaceLevel.HIGH, alphaBoost = 6),
                M3Shapes.withAlpha(scheme.primary, 250)
            )
        }
    }

    data class TargetColor(val color1: Color, val color2: Color)

    private fun drawTargetFace(context: GuiGraphicsExtractor, target: AbstractClientPlayer, x: Float, y: Float, size: Float) {
        val texture = target.skin.body().texturePath()
        Render2DEngine.renderTexture(context.pose(), texture, x.toDouble(), y.toDouble(), size.toDouble(), size.toDouble(), 8f, 8f, 8.0, 8.0, 64.0, 64.0)
        Render2DEngine.renderTexture(context.pose(), texture, x.toDouble(), y.toDouble(), size.toDouble(), size.toDouble(), 40f, 8f, 8.0, 8.0, 64.0, 64.0)
    }
}
