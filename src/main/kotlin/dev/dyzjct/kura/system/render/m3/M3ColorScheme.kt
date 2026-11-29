package dev.dyzjct.kura.system.render.m3

import java.awt.Color
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Material 3 Expressive Tonal Color Scheme derived from a seed color.
 *
 * Follows M3 Expressive guidelines:
 * - Tonal surface container hierarchy (Lowest -> Low -> Default -> High -> Highest)
 * - Vibrant primary / analogous secondary / complementary-shifted (+60deg) tertiary containers
 * - Guaranteed WCAG-aware high-contrast on* text colors for both Dark and Light surface modes
 * - Semantic status roles (error / success / warning)
 */
data class M3ColorScheme(
    val isDark: Boolean,
    val seed: Color,

    // Primary
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,

    // Secondary
    val secondary: Color,
    val onSecondary: Color,
    val secondaryContainer: Color,
    val onSecondaryContainer: Color,

    // Tertiary (Expressive accent pop)
    val tertiary: Color,
    val onTertiary: Color,
    val tertiaryContainer: Color,
    val onTertiaryContainer: Color,

    // Surfaces (opaque base colors; use withAlpha(...) for translucent HUD glass)
    val surface: Color,
    val surfaceContainerLowest: Color,
    val surfaceContainerLow: Color,
    val surfaceContainer: Color,
    val surfaceContainerHigh: Color,
    val surfaceContainerHighest: Color,

    // Content & Outlines
    val onSurface: Color,
    val onSurfaceVariant: Color,
    val outline: Color,
    val outlineVariant: Color,

    // Semantic status roles
    val error: Color,
    val onError: Color,
    val errorContainer: Color,
    val onErrorContainer: Color,

    val success: Color,
    val onSuccess: Color,
    val successContainer: Color,
    val onSuccessContainer: Color,

    val warning: Color,
    val onWarning: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,

    val scrim: Color
) {
    fun surfaceAlpha(base: Color, alpha: Int): Color =
        Color(base.red, base.green, base.blue, alpha.coerceIn(0, 255))

    fun stateLayer(base: Color, overlay: Color, opacity: Float): Color {
        val f = opacity.coerceIn(0f, 1f)
        val r = (base.red * (1f - f) + overlay.red * f).toInt().coerceIn(0, 255)
        val g = (base.green * (1f - f) + overlay.green * f).toInt().coerceIn(0, 255)
        val b = (base.blue * (1f - f) + overlay.blue * f).toInt().coerceIn(0, 255)
        return Color(r, g, b, base.alpha)
    }

    companion object {
        fun fromSeed(
            seed: Color,
            isDark: Boolean = true,
            secondaryOverride: Color? = null,
            expressiveBoost: Float = 1.18f
        ): M3ColorScheme {
            val (seedH, seedS, _) = rgbToHsl(seed)
            val isNeutralSeed = seedS < 0.08f
            val baseSat = if (isNeutralSeed) 0.06f else (seedS * expressiveBoost).coerceIn(0.42f, 0.92f)
            val secHue = if (secondaryOverride != null && rgbToHsl(secondaryOverride).second >= 0.08f) {
                rgbToHsl(secondaryOverride).first
            } else {
                wrapHue(seedH + 24f)
            }
            val secSat = if (isNeutralSeed) 0.08f else (baseSat * 0.56f).coerceIn(0.24f, 0.62f)
            val tertHue = wrapHue(seedH + 62f)
            val tertSat = if (isNeutralSeed) 0.14f else (baseSat * 0.95f).coerceIn(0.46f, 0.90f)
            val neutralSat = if (isNeutralSeed) 0.03f else (baseSat * 0.20f).coerceIn(0.08f, 0.22f)

            return if (isDark) {
                val primary = hslToRgb(seedH, baseSat, 0.78f)
                val primaryContainer = hslToRgb(seedH, (baseSat * 0.86f).coerceAtMost(0.88f), 0.30f)
                val secondary = hslToRgb(secHue, secSat, 0.78f)
                val secondaryContainer = hslToRgb(secHue, (secSat * 0.95f).coerceAtMost(0.68f), 0.28f)
                val tertiary = hslToRgb(tertHue, tertSat, 0.80f)
                val tertiaryContainer = hslToRgb(tertHue, (tertSat * 0.82f).coerceAtMost(0.85f), 0.30f)

                val surface = hslToRgb(seedH, neutralSat, 0.085f)
                val surfaceLowest = hslToRgb(seedH, neutralSat, 0.060f)
                val surfaceLow = hslToRgb(seedH, neutralSat, 0.105f)
                val surfaceDefault = hslToRgb(seedH, neutralSat, 0.130f)
                val surfaceHigh = hslToRgb(seedH, (neutralSat * 1.15f).coerceAtMost(0.26f), 0.165f)
                val surfaceHighest = hslToRgb(seedH, (neutralSat * 1.25f).coerceAtMost(0.28f), 0.210f)

                val onSurface = hslToRgb(seedH, 0.10f, 0.93f)
                val onSurfaceVariant = hslToRgb(seedH, 0.14f, 0.74f)
                val outline = hslToRgb(seedH, 0.16f, 0.56f)
                val outlineVariant = hslToRgb(seedH, 0.18f, 0.32f)

                val error = Color(255, 180, 171)
                val errorContainer = Color(147, 0, 10)
                val success = Color(134, 239, 172)
                val successContainer = Color(16, 84, 52)
                val warning = Color(253, 214, 99)
                val warningContainer = Color(110, 74, 8)

                M3ColorScheme(
                    isDark = true,
                    seed = seed,
                    primary = primary,
                    onPrimary = bestOnColor(primary, hslToRgb(seedH, baseSat, 0.14f), Color(250, 250, 254)),
                    primaryContainer = primaryContainer,
                    onPrimaryContainer = bestOnColor(primaryContainer, hslToRgb(seedH, baseSat, 0.94f), Color(22, 20, 28)),
                    secondary = secondary,
                    onSecondary = bestOnColor(secondary, hslToRgb(secHue, secSat, 0.15f), Color(250, 250, 254)),
                    secondaryContainer = secondaryContainer,
                    onSecondaryContainer = bestOnColor(secondaryContainer, hslToRgb(secHue, secSat, 0.92f), Color(22, 20, 28)),
                    tertiary = tertiary,
                    onTertiary = bestOnColor(tertiary, hslToRgb(tertHue, tertSat, 0.15f), Color(250, 250, 254)),
                    tertiaryContainer = tertiaryContainer,
                    onTertiaryContainer = bestOnColor(tertiaryContainer, hslToRgb(tertHue, tertSat, 0.94f), Color(22, 20, 28)),
                    surface = surface,
                    surfaceContainerLowest = surfaceLowest,
                    surfaceContainerLow = surfaceLow,
                    surfaceContainer = surfaceDefault,
                    surfaceContainerHigh = surfaceHigh,
                    surfaceContainerHighest = surfaceHighest,
                    onSurface = onSurface,
                    onSurfaceVariant = onSurfaceVariant,
                    outline = outline,
                    outlineVariant = outlineVariant,
                    error = error,
                    onError = Color(105, 0, 5),
                    errorContainer = errorContainer,
                    onErrorContainer = Color(255, 218, 214),
                    success = success,
                    onSuccess = Color(6, 56, 32),
                    successContainer = successContainer,
                    onSuccessContainer = Color(209, 250, 229),
                    warning = warning,
                    onWarning = Color(64, 42, 0),
                    warningContainer = warningContainer,
                    onWarningContainer = Color(255, 236, 179),
                    scrim = Color(0, 0, 0, 128)
                )
            } else {
                val primary = hslToRgb(seedH, (baseSat * 0.92f).coerceAtMost(0.88f), 0.41f)
                val primaryContainer = hslToRgb(seedH, (baseSat * 0.90f).coerceAtMost(0.92f), 0.87f)
                val secondary = hslToRgb(secHue, secSat, 0.42f)
                val secondaryContainer = hslToRgb(secHue, (secSat * 0.95f).coerceAtMost(0.75f), 0.88f)
                val tertiary = hslToRgb(tertHue, tertSat, 0.43f)
                val tertiaryContainer = hslToRgb(tertHue, (tertSat * 0.92f).coerceAtMost(0.90f), 0.87f)

                val surface = hslToRgb(seedH, neutralSat, 0.975f)
                val surfaceLowest = Color(255, 255, 255)
                val surfaceLow = hslToRgb(seedH, neutralSat, 0.955f)
                val surfaceDefault = hslToRgb(seedH, neutralSat, 0.930f)
                val surfaceHigh = hslToRgb(seedH, (neutralSat * 1.15f).coerceAtMost(0.26f), 0.900f)
                val surfaceHighest = hslToRgb(seedH, (neutralSat * 1.25f).coerceAtMost(0.28f), 0.865f)

                val onSurface = hslToRgb(seedH, 0.14f, 0.13f)
                val onSurfaceVariant = hslToRgb(seedH, 0.14f, 0.34f)
                val outline = hslToRgb(seedH, 0.14f, 0.48f)
                val outlineVariant = hslToRgb(seedH, 0.16f, 0.76f)

                val error = Color(186, 26, 26)
                val errorContainer = Color(255, 218, 214)
                val success = Color(20, 118, 69)
                val successContainer = Color(204, 246, 222)
                val warning = Color(158, 102, 0)
                val warningContainer = Color(255, 232, 168)

                M3ColorScheme(
                    isDark = false,
                    seed = seed,
                    primary = primary,
                    onPrimary = bestOnColor(primary, Color(255, 255, 255), Color(20, 18, 26)),
                    primaryContainer = primaryContainer,
                    onPrimaryContainer = bestOnColor(primaryContainer, hslToRgb(seedH, baseSat, 0.16f), Color(255, 255, 255)),
                    secondary = secondary,
                    onSecondary = bestOnColor(secondary, Color(255, 255, 255), Color(20, 18, 26)),
                    secondaryContainer = secondaryContainer,
                    onSecondaryContainer = bestOnColor(secondaryContainer, hslToRgb(secHue, secSat, 0.16f), Color(255, 255, 255)),
                    tertiary = tertiary,
                    onTertiary = bestOnColor(tertiary, Color(255, 255, 255), Color(20, 18, 26)),
                    tertiaryContainer = tertiaryContainer,
                    onTertiaryContainer = bestOnColor(tertiaryContainer, hslToRgb(tertHue, tertSat, 0.16f), Color(255, 255, 255)),
                    surface = surface,
                    surfaceContainerLowest = surfaceLowest,
                    surfaceContainerLow = surfaceLow,
                    surfaceContainer = surfaceDefault,
                    surfaceContainerHigh = surfaceHigh,
                    surfaceContainerHighest = surfaceHighest,
                    onSurface = onSurface,
                    onSurfaceVariant = onSurfaceVariant,
                    outline = outline,
                    outlineVariant = outlineVariant,
                    error = error,
                    onError = Color(255, 255, 255),
                    errorContainer = errorContainer,
                    onErrorContainer = Color(65, 0, 2),
                    success = success,
                    onSuccess = Color(255, 255, 255),
                    successContainer = successContainer,
                    onSuccessContainer = Color(6, 56, 32),
                    warning = warning,
                    onWarning = Color(255, 255, 255),
                    warningContainer = warningContainer,
                    onWarningContainer = Color(62, 38, 0),
                    scrim = Color(0, 0, 0, 96)
                )
            }
        }

        fun relativeLuminance(c: Color): Float {
            fun channel(v: Int): Float {
                val s = v / 255f
                return if (s <= 0.03928f) s / 12.92f else ((s + 0.055f) / 1.055f).pow(2.4f)
            }
            return 0.2126f * channel(c.red) + 0.7152f * channel(c.green) + 0.0722f * channel(c.blue)
        }

        fun contrastRatio(a: Color, b: Color): Float {
            val l1 = relativeLuminance(a)
            val l2 = relativeLuminance(b)
            val bright = max(l1, l2)
            val dark = min(l1, l2)
            return (bright + 0.05f) / (dark + 0.05f)
        }

        fun bestOnColor(background: Color, preferred: Color, fallback: Color): Color {
            return if (contrastRatio(background, preferred) >= contrastRatio(background, fallback)) {
                preferred
            } else {
                fallback
            }
        }

        private fun wrapHue(h: Float): Float {
            var res = h % 360f
            if (res < 0f) res += 360f
            return res
        }

        private fun rgbToHsl(c: Color): Triple<Float, Float, Float> {
            val r = c.red / 255f
            val g = c.green / 255f
            val b = c.blue / 255f
            val mx = max(r, max(g, b))
            val mn = min(r, min(g, b))
            val l = (mx + mn) * 0.5f
            val d = mx - mn
            if (d <= 0.0001f) return Triple(0f, 0f, l)
            val s = d / (1f - abs(2f * l - 1f)).coerceAtLeast(0.0001f)
            val h = when (mx) {
                r -> 60f * (((g - b) / d) % 6f)
                g -> 60f * (((b - r) / d) + 2f)
                else -> 60f * (((r - g) / d) + 4f)
            }
            return Triple(wrapHue(h), s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
        }

        private fun hslToRgb(h: Float, s: Float, l: Float): Color {
            val hue = wrapHue(h)
            val sat = s.coerceIn(0f, 1f)
            val lig = l.coerceIn(0f, 1f)
            val c = (1f - abs(2f * lig - 1f)) * sat
            val x = c * (1f - abs((hue / 60f) % 2f - 1f))
            val m = lig - c * 0.5f
            val (r1, g1, b1) = when {
                hue < 60f -> Triple(c, x, 0f)
                hue < 120f -> Triple(x, c, 0f)
                hue < 180f -> Triple(0f, c, x)
                hue < 240f -> Triple(0f, x, c)
                hue < 300f -> Triple(x, 0f, c)
                else -> Triple(c, 0f, x)
            }
            return Color(
                ((r1 + m) * 255f).toInt().coerceIn(0, 255),
                ((g1 + m) * 255f).toInt().coerceIn(0, 255),
                ((b1 + m) * 255f).toInt().coerceIn(0, 255)
            )
        }
    }
}
