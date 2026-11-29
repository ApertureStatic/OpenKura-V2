package dev.dyzjct.kura.module.modules.client

import dev.dyzjct.kura.gui.clickgui.AlphaAnimationDrawDelegate
import dev.dyzjct.kura.gui.clickgui.ClickGuiScreen
import dev.dyzjct.kura.gui.clickgui.HudEditorScreen
import dev.dyzjct.kura.gui.clickgui.animation.AnimationStrategy
import dev.dyzjct.kura.gui.clickgui.animation.NonAnimationStrategy
import dev.dyzjct.kura.gui.clickgui.animation.impl.AlphaAnimationStrategy
import dev.dyzjct.kura.gui.clickgui.animation.impl.ScalaAnimationStrategy
import dev.dyzjct.kura.gui.clickgui.animation.impl.SpringAnimationStrategy
import dev.dyzjct.kura.gui.clickgui.render.Alignment
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.setting.BooleanSetting
import dev.dyzjct.kura.system.render.graphic.Render2DEngine
import dev.dyzjct.kura.system.render.m3.M3ColorScheme
import dev.dyzjct.kura.system.render.m3.M3Shapes
import org.joml.Matrix3x2fStack
import java.awt.Color

object UiSetting : Module(
    "NewUISetting",
    description = "Material 3 Expressive theme, motion and surface controls",
    category = Category.CLIENT,
    alwaysEnable = true
) {
    @JvmStatic
    val disableSearch by bsetting("DisableSearch", false)

    // Material 3 Expressive Theme & Surface Mode
    private val theme0 = msetting("Theme", Theme.ExpressiveViolet)
    val theme: Theme get() = theme0.value as Theme

    private val surfaceMode0 = msetting("SurfaceMode", SurfaceMode.Dark)
    val surfaceMode: SurfaceMode get() = surfaceMode0.value as SurfaceMode
    val isDarkSurface: Boolean get() = surfaceMode == SurfaceMode.Dark

    private val motionScheme0 = msetting("MotionScheme", MotionScheme.Expressive)
    val motionScheme: MotionScheme get() = motionScheme0.value as MotionScheme
    val isExpressiveMotion: Boolean get() = motionScheme == MotionScheme.Expressive

    // Custom seed & legacy overrides
    private val primaryColor by csetting("Primary", Color(196, 138, 255, 235)).isTrue { theme == Theme.Custom }
    private val secondaryColor by csetting("Secondary", Color(28, 25, 36, 220)).isTrue { theme == Theme.Custom }
    private val settingPanelColor by csetting("SettingPanel", Color(20, 18, 28, 220)).isTrue { theme == Theme.Custom }
    private val fillPanelTitle by bsetting("FillPanelTitle", false).isTrue { theme == Theme.Custom }
    private val panelBorder by bsetting("PanelBorder", true).isTrue { theme == Theme.Custom }

    // Material 3 Expressive shape, surface & ornament controls
    val roundedUi by bsetting("RoundedUI", true)
    val cornerRadius by fsetting("CornerRadius", 8.0f, 0.0f, 14.0f).isTrue { roundedUi }
    val expressiveShapes by bsetting("ExpressiveShapes", false)
    val uiShadow by bsetting("UIShadow", true)
    val hudBorder by bsetting("HUDBorder", true)
    val hudTextBackground by bsetting("TextHUDBg", false)
    val hudBgAlpha by isetting("HUDBgAlpha", 212, 60, 248)

    // Accent color animation mode
    val accentMode by msetting("AccentMode", ColorMode.Static)
    private val colorSpeed by isetting("ColorSpeed", 18, 2, 54).enumIsNot(accentMode, ColorMode.Static)
    private val rainbowSaturation by fsetting("Saturation", 0.65f, 0.0f, 1.0f).enumIs(accentMode, ColorMode.Rainbow)
    private val rainbowBrightness by fsetting("Brightness", 1.0f, 0.0f, 1.0f).enumIs(accentMode, ColorMode.Rainbow)
    private val accentSecondary by csetting("AccentSecondary", Color(110, 212, 238))
        .enumIs(accentMode, ColorMode.DoubleColor)

    // SytRender Type
    private val sytRender by bsetting("SytRender", false).isTrue { theme == Theme.Custom }
    private val sytMode by msetting("SytMode", SytMode.Down).isTrue { theme == Theme.Custom }
    private val sytColor by csetting("SytColor", Color(255, 255, 255, 110)).isTrue { theme == Theme.Custom }

    // ClickGUI Particle & Ambient Backdrop controls (available across all themes)
    val particle by bsetting("Particle", true)
    private val particleStyle0 = msetting("ParticleStyle", ParticleStyle.Constellation).isTrue { particle }
    val particleStyle: ParticleStyle get() = particleStyle0.value as ParticleStyle
    val particleAmount by isetting("ParticleAmount", 46, 12, 96).isTrue { particle }
        .enumIsNot(particleStyle0, ParticleStyle.AuroraGlow)
        .enumIsNot(particleStyle0, ParticleStyle.Shader)
    val particleRainbow by bsetting("ParticleRainbow", false).isTrue { particle }
    val particleCustomColor by bsetting("ParticleCustomColor", false).isTrue { particle }.isFalse { particleRainbow }
    private val particleColor by csetting("ParticleColor", Color(196, 138, 255)).isTrue { particle }
        .isFalse { particleRainbow }
        .isTrue { particleCustomColor }

    // Screen Animation type
    private val type0 = msetting("Type", AnimationType.SPRING)
    val type by type0
    val animationLength by isetting("AnimationTime", 200, 100, 1000).enumIsNot(type0, AnimationType.NONE)
    val scalaDirection by msetting("Direction", Alignment.CENTER).isTrue { type == AnimationType.SCALA }
    val searchDebug by bsetting("Search.Debug", false).isFalse { disableSearch }

    // Memoized M3 scheme cache to avoid per-frame allocations
    private var cachedBaseKey: Long = Long.MIN_VALUE
    private var cachedBaseScheme: M3ColorScheme? = null
    private var cachedDynamicKey: Long = Long.MIN_VALUE
    private var cachedDynamicScheme: M3ColorScheme? = null

    init {
        type0.onChange<BooleanSetting> { value: Enum<*> ->
            if (dev.dyzjct.kura.Kura.hasInit) {
                applyAnimationStrategy(value as AnimationType)
            }
        }
    }

    override fun onConfigLoad() {
        if (dev.dyzjct.kura.Kura.hasInit) {
            applyAnimationStrategy(type0.value as AnimationType)
        }
    }

    private fun applyAnimationStrategy(selected: AnimationType) {
        ClickGuiScreen.animationStrategy = selected.createInstance()
        HudEditorScreen.animationStrategy = selected.createInstance()
    }

    /**
     * Returns the active Material 3 Expressive tonal color scheme.
     *
     * Surfaces and neutral text roles are derived from the static theme seed so that
     * animated [AccentMode] settings (Rainbow/Sky/Fade/DoubleColor) animate only accent
     * colors without causing HUD card backgrounds to hue-flicker every frame.
     */
    fun getM3Scheme(): M3ColorScheme {
        val staticSeed = resolveSeedColor()
        val secOverride = if (theme == Theme.Custom && accentMode == ColorMode.DoubleColor) accentSecondary else null
        val baseKey = (staticSeed.rgb.toLong() shl 32) xor
            ((secOverride?.rgb ?: 0).toLong() and 0xFFFFFFFFL) xor
            (if (isDarkSurface) 0x55AA55L else 0xAA55AAL) xor
            (theme.ordinal.toLong() shl 24)

        val baseScheme = if (cachedBaseScheme != null && cachedBaseKey == baseKey) {
            cachedBaseScheme!!
        } else {
            M3ColorScheme.fromSeed(
                seed = staticSeed,
                isDark = isDarkSurface,
                secondaryOverride = secOverride,
                expressiveBoost = if (theme == Theme.Monochrome) 0.08f else 1.22f
            ).also {
                cachedBaseKey = baseKey
                cachedBaseScheme = it
            }
        }

        if (accentMode == ColorMode.Static) {
            return baseScheme
        }

        val rawAccent = getAccentColor(0)
        val dynKey = baseKey xor (rawAccent.rgb.toLong() * 31L)
        if (cachedDynamicScheme != null && cachedDynamicKey == dynKey) {
            return cachedDynamicScheme!!
        }

        val onDynPrimary = M3ColorScheme.bestOnColor(
            rawAccent,
            Color(20, 18, 26),
            Color(250, 250, 254)
        )
        return baseScheme.copy(
            primary = rawAccent,
            onPrimary = onDynPrimary
        ).also {
            cachedDynamicKey = dynKey
            cachedDynamicScheme = it
        }
    }

    private fun resolveSeedColor(): Color {
        return when (theme) {
            Theme.ExpressiveViolet -> Color(166, 98, 255)
            Theme.TonalSage -> Color(92, 206, 134)
            Theme.SunsetCoral -> Color(255, 118, 92)
            Theme.OceanCyan -> Color(46, 196, 232)
            Theme.Monochrome -> Color(172, 176, 184)
            Theme.Custom -> primaryColor
        }
    }

    fun getThemeSetting(): ThemesSetting {
        val scheme = getM3Scheme()
        val legacy = newLegacyThemeMeta()
        return ThemesSetting(
            primary = Color(scheme.primary.red, scheme.primary.green, scheme.primary.blue, 245),
            secondary = scheme.surfaceAlpha(scheme.surfaceContainer, hudBgAlpha),
            setting = scheme.surfaceAlpha(scheme.surfaceContainerLow, (hudBgAlpha + 12).coerceAtMost(248)),
            fillPanelTitle = legacy.fillPanelTitle,
            panelBorder = legacy.panelBorder,
            syt = legacy.syt,
            sytMode = legacy.sytMode,
            sytColor = legacy.sytColor,
            particle = legacy.particle,
            pRainbow = legacy.pRainbow,
            pColor = legacy.pColor,
            text = scheme.onSurface,
            textMuted = scheme.onSurfaceVariant
        )
    }

    fun getAccentColor(count: Int = 0): Color {
        val base = resolveSeedColor()
        return when (accentMode) {
            ColorMode.Sky -> Render2DEngine.skyRainbow(colorSpeed, count)
            ColorMode.Rainbow -> Render2DEngine.rainbow(
                colorSpeed,
                count,
                rainbowSaturation,
                rainbowBrightness,
                1f
            )
            ColorMode.Fade -> Render2DEngine.fade(colorSpeed, count, base, 1f)
            ColorMode.DoubleColor -> Render2DEngine.interpolateColorsBackAndForth(
                colorSpeed,
                count,
                base,
                accentSecondary,
                true
            )
            ColorMode.Analogous -> {
                val analogous = Render2DEngine.getAnalogousColor(accentSecondary)
                Render2DEngine.interpolateColorsBackAndForth(
                    colorSpeed,
                    count,
                    base,
                    analogous,
                    true
                )
            }
            else -> base
        }
    }

    fun getHudBgColor(): Color {
        val scheme = getM3Scheme()
        return scheme.surfaceAlpha(scheme.surfaceContainerHigh, hudBgAlpha)
    }

    fun getHudSurface(level: SurfaceLevel = SurfaceLevel.HIGH, alphaBoost: Int = 0): Color {
        val scheme = getM3Scheme()
        val base = when (level) {
            SurfaceLevel.LOWEST -> scheme.surfaceContainerLowest
            SurfaceLevel.LOW -> scheme.surfaceContainerLow
            SurfaceLevel.DEFAULT -> scheme.surfaceContainer
            SurfaceLevel.HIGH -> scheme.surfaceContainerHigh
            SurfaceLevel.HIGHEST -> scheme.surfaceContainerHighest
        }
        return scheme.surfaceAlpha(base, (hudBgAlpha + alphaBoost).coerceIn(40, 250))
    }

    fun getHudOutlineColor(alphaFactor: Float = 0.38f): Color? {
        if (!hudBorder) return null
        val scheme = getM3Scheme()
        return M3Shapes.withAlpha(scheme.outlineVariant, (255 * alphaFactor * 0.72f).toInt().coerceIn(0, 255))
    }

    fun getTextColor(alpha: Int = 255): Color {
        val c = getM3Scheme().onSurface
        return if (alpha == c.alpha) c else Color(c.red, c.green, c.blue, alpha.coerceIn(0, 255))
    }

    fun effectiveRadius(maxRadius: Float = cornerRadius): Float {
        return if (roundedUi) cornerRadius.coerceAtMost(maxRadius) else 0f
    }

    fun expressiveRadius(token: ShapeToken): Float {
        if (!roundedUi || cornerRadius <= 0.25f) return 0f
        val scale = (cornerRadius / 8f).coerceIn(0.25f, 1.5f)
        return when (token) {
            ShapeToken.EXTRA_SMALL -> (3f * scale).coerceAtLeast(1.5f)
            ShapeToken.SMALL -> (5f * scale).coerceAtLeast(2.5f)
            ShapeToken.MEDIUM -> (7f * scale).coerceAtLeast(3.5f)
            ShapeToken.LARGE -> (9.5f * scale).coerceAtLeast(4.5f)
            ShapeToken.EXTRA_LARGE -> (12f * scale).coerceAtLeast(6f)
        }
    }

    fun drawHudCard(
        matrices: Matrix3x2fStack,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        preset: HudCardPreset = HudCardPreset.CARD,
        alphaFactor: Float = 1f,
        fillColorOverride: Color? = null,
        outlineColorOverride: Color? = null,
        outlineWidthOverride: Float? = null,
        radiusOverride: Float? = null
    ) {
        if (width <= 0f || height <= 0f) return
        val clampedAlpha = alphaFactor.coerceIn(0f, 1f)
        if (clampedAlpha <= 0.01f) return

        val baseRadius = radiusOverride ?: when (preset) {
            HudCardPreset.SUBTLE -> expressiveRadius(ShapeToken.EXTRA_SMALL)
            HudCardPreset.CHIP -> if (roundedUi) height * 0.5f else 0f
            HudCardPreset.LIST_CHIP -> expressiveRadius(ShapeToken.EXTRA_SMALL)
            HudCardPreset.CARD -> expressiveRadius(ShapeToken.MEDIUM)
            HudCardPreset.FLOATING -> expressiveRadius(ShapeToken.MEDIUM)
        }
        val radius = if (roundedUi) baseRadius.coerceAtMost(minOf(width, height) * 0.5f) else 0f

        val fillBase = fillColorOverride ?: when (preset) {
            HudCardPreset.SUBTLE -> getHudSurface(SurfaceLevel.LOW, alphaBoost = -55)
            HudCardPreset.CHIP -> getHudSurface(SurfaceLevel.HIGH)
            HudCardPreset.LIST_CHIP -> getHudSurface(SurfaceLevel.HIGH)
            HudCardPreset.CARD -> getHudSurface(SurfaceLevel.HIGH, alphaBoost = 4)
            HudCardPreset.FLOATING -> getHudSurface(SurfaceLevel.HIGHEST, alphaBoost = 12)
        }
        val outlineBase = outlineColorOverride ?: when (preset) {
            HudCardPreset.SUBTLE -> getHudOutlineColor(0.18f)
            HudCardPreset.FLOATING -> getHudOutlineColor(0.36f)
            else -> getHudOutlineColor(0.32f)
        }
        val strokeW = outlineWidthOverride ?: if (preset == HudCardPreset.SUBTLE) 0.6f else 0.75f
        val elevation = if (!uiShadow || preset == HudCardPreset.SUBTLE) 0f else when (preset) {
            HudCardPreset.SUBTLE -> 0f
            HudCardPreset.LIST_CHIP -> 1.1f
            HudCardPreset.CHIP -> 1.5f
            HudCardPreset.CARD -> 2.0f
            HudCardPreset.FLOATING -> 2.2f
        }

        M3Shapes.drawM3Card(
            matrices = matrices,
            x = x,
            y = y,
            width = width,
            height = height,
            radius = radius,
            fillColor = M3Shapes.scaleAlpha(fillBase, clampedAlpha),
            outlineColor = outlineBase?.let { M3Shapes.scaleAlpha(it, clampedAlpha) },
            outlineWidth = strokeW,
            elevation = elevation,
            shadowAlpha = clampedAlpha
        )
    }

    fun drawStyledBox(
        matrices: Matrix3x2fStack,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        bgColor: Color = getHudBgColor(),
        borderColor: Color? = getHudOutlineColor(0.55f),
        radius: Float = effectiveRadius(),
        shadow: Boolean = uiShadow
    ) {
        if (width <= 0f || height <= 0f) return
        val r = if (roundedUi) radius.coerceAtMost(minOf(width, height) * 0.5f) else 0f
        M3Shapes.drawM3Card(
            matrices = matrices,
            x = x,
            y = y,
            width = width,
            height = height,
            radius = r,
            fillColor = bgColor,
            outlineColor = borderColor,
            outlineWidth = 0.9f,
            elevation = if (shadow) 2.1f else 0f
        )
    }

    private data class LegacyMeta(
        val fillPanelTitle: Boolean,
        val panelBorder: Boolean,
        val syt: Boolean,
        val sytMode: SytMode,
        val sytColor: Color,
        val particle: Boolean,
        val pRainbow: Boolean,
        val pColor: Color
    )

    private fun newLegacyThemeMeta(): LegacyMeta {
        return when (theme) {
            Theme.Custom -> LegacyMeta(
                fillPanelTitle = fillPanelTitle,
                panelBorder = panelBorder,
                syt = sytRender,
                sytMode = sytMode as SytMode,
                sytColor = sytColor,
                particle = particle,
                pRainbow = particleRainbow,
                pColor = if (particleCustomColor) particleColor else getM3Scheme().primary
            )
            else -> LegacyMeta(
                fillPanelTitle = false,
                panelBorder = true,
                syt = false,
                sytMode = SytMode.Down,
                sytColor = sytColor,
                particle = particle,
                pRainbow = particleRainbow,
                pColor = if (particleCustomColor) particleColor else getM3Scheme().primary
            )
        }
    }

    data class ThemesSetting(
        val primary: Color,
        val secondary: Color,
        val setting: Color,
        val fillPanelTitle: Boolean,
        val panelBorder: Boolean,
        val syt: Boolean,
        val sytMode: SytMode,
        val sytColor: Color,
        val particle: Boolean,
        val pRainbow: Boolean,
        val pColor: Color,
        val text: Color = Color(245, 247, 250),
        val textMuted: Color = Color(175, 182, 194)
    )

    enum class HudCardPreset {
        SUBTLE,
        CHIP,
        LIST_CHIP,
        CARD,
        FLOATING
    }

    enum class SurfaceLevel {
        LOWEST, LOW, DEFAULT, HIGH, HIGHEST
    }

    enum class ShapeToken {
        EXTRA_SMALL, SMALL, MEDIUM, LARGE, EXTRA_LARGE
    }

    enum class SurfaceMode {
        Dark, Light
    }

    enum class MotionScheme {
        Expressive, Standard
    }

    enum class ColorMode {
        Static,
        Sky,
        Rainbow,
        Fade,
        DoubleColor,
        Analogous
    }

    enum class Theme {
        ExpressiveViolet,
        TonalSage,
        SunsetCoral,
        OceanCyan,
        Monochrome,
        Custom
    }

    enum class ParticleStyle {
        Constellation,
        ExpressiveShapes,
        BokehSnow,
        AuroraGlow,
        Shader
    }

    enum class SytMode {
        Top, Down
    }

    @Suppress("UNUSED")
    enum class AnimationType(
        val createInstance: () -> AnimationStrategy
    ) {
        SPRING({ SpringAnimationStrategy() }),
        NONE({ NonAnimationStrategy }),
        EASE({ AlphaAnimationStrategy(AlphaAnimationDrawDelegate()) }),
        SCALA({ ScalaAnimationStrategy() })
    }
}
