package dev.dyzjct.kura.module.modules.render

import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module

object Brightness : Module(name = "Brightness", category = Category.RENDER) {
    val strength by fsetting("Strength", 1.0f, 0.1f, 1.0f, 0.05f)
}
