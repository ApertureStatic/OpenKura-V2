package dev.dyzjct.kura.module.modules.render

import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.util.animation.Easing
import dev.dyzjct.kura.util.concurrent.runSafe

object Zoom : Module(
    name = "Zoom",
    description = "change u fov.",
    category = Category.RENDER
) {
    private val fadeLength by fsetting("FadeLength", 200f, 0f, 1000f)

    private var startTime = System.currentTimeMillis()
    var fov = 120.0

    override fun onEnable() {
        startTime = System.currentTimeMillis()
        fov = if (CustomFov.isEnabled) CustomFov.fov.value else mc.options.fov().get().toDouble()
    }

    init {
        onLoop {
            val normal = if (CustomFov.isEnabled) CustomFov.fov.value else mc.options.fov().get().toDouble()
            val target = minOf(normal, 50.0)
            fov = target + (normal - target) * Easing.IN_EXPO.dec(Easing.toDelta(startTime, fadeLength))
        }
    }
}
