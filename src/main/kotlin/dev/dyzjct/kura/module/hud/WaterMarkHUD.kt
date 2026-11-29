package dev.dyzjct.kura.module.hud

import dev.dyzjct.kura.Kura
import dev.dyzjct.kura.KuraIdentifier
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.HUDModule
import dev.dyzjct.kura.module.modules.client.UiSetting
import dev.dyzjct.kura.system.render.graphic.Render2DEngine
import dev.dyzjct.kura.system.render.m3.M3Shapes
import dev.dyzjct.kura.system.render.m3.SpringSpec
import dev.dyzjct.kura.system.render.m3.SpringValue
import dev.dyzjct.kura.system.render.newfont.FontRenderers
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.renderer.RenderPipelines
import java.awt.Color
import kotlin.math.roundToInt
import kotlin.math.sin

object WaterMarkHUD :
    HUDModule(name = "WaterMarkHUD", langName = "标题显示", category = Category.HUD, x = 12f, y = 12f) {
    private val LOGO_TEXTURE = KuraIdentifier("logo/logo.png")
    private val LOGO_BLUE = Color(73, 141, 187)
    private val LOGO_NAVY = Color(10, 70, 126)

    private val size by fsetting("Size", 1.0f, 0.5f, 2.0f)
    private val custom by bsetting("Custom", false)
    private val watermark by ssetting("TitleName", Kura.MOD_NAME).isTrue { custom }
    private val showVersion by bsetting("ShowVersion", true)
    private val background by bsetting("Background", false)
    private val fonts by msetting("Fonts", FontMode.UI)
    private val themeSync by bsetting("ThemeSync", true)
    private val rainbow by bsetting("Rainbow", false).isFalse { themeSync }
    private val color by csetting("Color", Color(255, 255, 255)).isFalse { rainbow }.isFalse { themeSync }
    private val speed by isetting("Speed", 18, 2, 54).isTrue { rainbow }.isFalse { themeSync }
    private val saturation by fsetting("Saturation", 0.65f, 0.0f, 1.0f).isTrue { rainbow }.isFalse { themeSync }
    private val brightness by fsetting("Brightness", 1.0f, 0.0f, 1.0f).isTrue { rainbow }.isFalse { themeSync }

    private val widthSpring = SpringValue(0f, { SpringSpec.spatialFast() }, epsilon = 0.08f)
    private var widthInitialized = false

    override fun onRender(context: GuiGraphicsExtractor) {
        val scheme = UiSetting.getM3Scheme()
        val uiFont = FontRenderers.ui
        val titleText = (if (custom) watermark else Kura.MOD_NAME).ifBlank { Kura.MOD_NAME }

        val accentColor = when {
            themeSync -> LOGO_BLUE
            rainbow -> Render2DEngine.rainbow(speed, 0, saturation, brightness, 1f)
            else -> color
        }
        val titleColor = when {
            themeSync -> scheme.onSurface
            rainbow -> accentColor
            else -> color
        }

        val titleFont = when (fonts) {
            FontMode.Default -> FontRenderers.default
            FontMode.Mono -> FontRenderers.jbMono
            FontMode.Never -> FontRenderers.never
            FontMode.UI -> uiFont
            else -> uiFont
        }
        val titleFontScale = when (fonts) {
            FontMode.Mono, FontMode.Never -> 0.28f
            else -> 1.08f
        }

        val showBg = background
        val baseH = if (showBg) 22f else 18f
        val leftPad = if (showBg) 6.5f else 2f
        val rightPad = if (showBg) 7.5f else 3f
        val logoSize = 13
        val logoGap = 4.5f

        val titleW = titleFont.getStringWidth(titleText) * titleFontScale
        val versionText = Kura.VERSION
        val verScale = 0.86f
        val verTextW = uiFont.getStringWidth(versionText) * verScale
        val pillPadX = 4.5f
        val pillW = verTextW + pillPadX * 2f
        val pillH = 11.5f
        val versionGap = 5.5f
        val versionSectionW = if (showVersion) versionGap + pillW else 0f

        val targetBaseW = leftPad + logoSize + logoGap + titleW + versionSectionW + rightPad
        if (!widthInitialized) {
            widthSpring.snapTo(targetBaseW)
            widthInitialized = true
        }
        val animBaseW = widthSpring.animateTo(targetBaseW).coerceAtLeast(36f)

        val s = size.coerceIn(0.5f, 2.0f)
        width = animBaseW * s
        height = baseH * s

        val pulse = ((sin(System.currentTimeMillis() * 0.0032) + 1.0) * 0.5).toFloat()

        context.pose().pushMatrix()
        context.pose().translate(x, y)
        context.pose().scale(s, s)
        try {
            if (showBg) {
                UiSetting.drawHudCard(
                    matrices = context.pose(),
                    x = 0f,
                    y = 0f,
                    width = animBaseW,
                    height = baseH,
                    preset = UiSetting.HudCardPreset.CHIP,
                    fillColorOverride = UiSetting.getHudSurface(UiSetting.SurfaceLevel.HIGHEST, alphaBoost = 8)
                )
            }

            // Soft ocean-blue breathing halo behind the Kura K logo
            val logoX = leftPad
            val logoY = (baseH - logoSize) * 0.5f
            val logoCx = logoX + logoSize * 0.5f
            val logoCy = baseH * 0.5f
            M3Shapes.drawCircle(
                context.pose(),
                logoCx,
                logoCy,
                6.8f + 1.1f * pulse,
                M3Shapes.withAlpha(accentColor, (18 + 26 * pulse).toInt()),
                16
            )
            context.blit(
                RenderPipelines.GUI_TEXTURED,
                LOGO_TEXTURE,
                logoX.roundToInt(),
                logoY.roundToInt(),
                0f,
                0f,
                logoSize,
                logoSize,
                logoSize,
                logoSize,
                -1
            )

            val titleX = logoX + logoSize + logoGap
            context.pose().pushMatrix()
            context.pose().translate(titleX, centeredTextY(0f, baseH, titleFont, titleFontScale))
            context.pose().scale(titleFontScale, titleFontScale)
            drawHudText(context, titleText, 0f, 0f, titleColor, withShadow = !showBg, font = titleFont)
            context.pose().popMatrix()

            if (showVersion) {
                val pillX = titleX + titleW + versionGap
                val pillY = (baseH - pillH) * 0.5f
                val pillRadius = pillH * 0.5f
                val pillFill = if (themeSync) {
                    M3Shapes.withAlpha(LOGO_NAVY, if (showBg) 120 else 145)
                } else {
                    M3Shapes.withAlpha(accentColor, 38)
                }
                val pillStroke = M3Shapes.withAlpha(accentColor, 130)
                M3Shapes.drawRoundedRect(context.pose(), pillX, pillY, pillW, pillH, pillRadius, pillFill)
                M3Shapes.drawRoundedOutline(context.pose(), pillX, pillY, pillW, pillH, pillRadius, 0.8f, pillStroke)

                val verColor = if (themeSync) Color(214, 236, 255) else titleColor
                context.pose().pushMatrix()
                context.pose().translate(pillX + pillPadX, centeredTextY(pillY, pillH, uiFont, verScale))
                context.pose().scale(verScale, verScale)
                drawHudText(context, versionText, 0f, 0f, verColor, withShadow = false, font = uiFont)
                context.pose().popMatrix()
            }
        } finally {
            context.pose().popMatrix()
        }
    }

    enum class FontMode {
        UI, Default, Mono, Never
    }
}
