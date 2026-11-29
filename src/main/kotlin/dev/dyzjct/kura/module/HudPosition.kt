package dev.dyzjct.kura.module

/**
 * Resolution independent position of a HUD element.
 *
 * A HUD is bound to the screen edge it was closest to when it was placed
 * ([horizontal] / [vertical]) and [offsetX] / [offsetY] store the normalized
 * distance (0..1) from those edges.
 *
 * Saving raw GUI-scaled pixels does not survive a resolution or GUI-scale change:
 * the values refer to a screen that no longer exists and can even point outside the
 * new one. A normalized edge offset always maps back onto the live screen, so the
 * HUD stays in the same corner with the same relative margin.
 */
data class HudPosition(
    val horizontal: Horizontal,
    val vertical: Vertical,
    val offsetX: Float,
    val offsetY: Float
) {
    enum class Horizontal { LEFT, RIGHT }
    enum class Vertical { TOP, BOTTOM }

    fun resolveX(screenWidth: Float, hudWidth: Float): Float {
        if (!screenWidth.isFinite() || screenWidth <= 0f) return 0f
        val maxX = (screenWidth - hudWidth).coerceAtLeast(0f)
        val resolved = when (horizontal) {
            Horizontal.LEFT -> offsetX * screenWidth
            Horizontal.RIGHT -> screenWidth - offsetX * screenWidth - hudWidth
        }
        return resolved.coerceIn(0f, maxX)
    }

    fun resolveY(screenHeight: Float, hudHeight: Float): Float {
        if (!screenHeight.isFinite() || screenHeight <= 0f) return 0f
        val maxY = (screenHeight - hudHeight).coerceAtLeast(0f)
        val resolved = when (vertical) {
            Vertical.TOP -> offsetY * screenHeight
            Vertical.BOTTOM -> screenHeight - offsetY * screenHeight - hudHeight
        }
        return resolved.coerceIn(0f, maxY)
    }

    /** Guards against corrupted config values (NaN, infinities or out-of-range data). */
    fun isUsable(): Boolean =
        offsetX.isFinite() && offsetY.isFinite() && offsetX in 0f..1f && offsetY in 0f..1f

    companion object {
        fun capture(
            x: Float,
            y: Float,
            hudWidth: Float,
            hudHeight: Float,
            screenWidth: Float,
            screenHeight: Float
        ): HudPosition {
            val horizontal = if (x + hudWidth * 0.5f > screenWidth * 0.5f) {
                Horizontal.RIGHT
            } else {
                Horizontal.LEFT
            }
            val vertical = if (y + hudHeight * 0.5f > screenHeight * 0.5f) {
                Vertical.BOTTOM
            } else {
                Vertical.TOP
            }

            val normalizedX = when (horizontal) {
                Horizontal.LEFT -> x / screenWidth
                Horizontal.RIGHT -> (screenWidth - x - hudWidth) / screenWidth
            }
            val normalizedY = when (vertical) {
                Vertical.TOP -> y / screenHeight
                Vertical.BOTTOM -> (screenHeight - y - hudHeight) / screenHeight
            }

            return HudPosition(
                horizontal = horizontal,
                vertical = vertical,
                offsetX = normalizedX.coerceIn(0f, 1f),
                offsetY = normalizedY.coerceIn(0f, 1f)
            )
        }
    }
}
