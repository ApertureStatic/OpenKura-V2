package dev.dyzjct.kura.module.hud

import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.HUDModule
import net.minecraft.client.gui.GuiGraphicsExtractor

object RamHUD : HUDModule(name = "Ram", langName = "内存显示", x = 110f, y = 44f, category = Category.HUD) {
    override fun onRender(context: GuiGraphicsExtractor) {
        val rt = Runtime.getRuntime()
        val usedMb = (rt.totalMemory() - rt.freeMemory()) / 1_048_576L
        val maxMb = (rt.maxMemory() / 1_048_576L).coerceAtLeast(1L)
        val ratio = usedMb.toFloat() / maxMb.toFloat()
        val tone = when {
            ratio > 0.85f -> InfoTone.ERROR
            ratio > 0.70f -> InfoTone.WARNING
            else -> InfoTone.SECONDARY
        }
        renderInfoHud(context, "RAM", "$usedMb / $maxMb MB", tone)
    }
}
