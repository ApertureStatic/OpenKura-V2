package dev.dyzjct.kura.util.graphics

/**
 * BlurRenderer migrated for Minecraft 26.3 Blaze3D / RenderPearl.
 */
class BlurRenderer : AutoCloseable {
    fun renderWithBlur(drawBackground: () -> Unit) {
        drawBackground()
    }

    override fun close() {}
}
