package dev.dyzjct.kura.module.hud

import dev.dyzjct.kura.module.HUDModule
import dev.dyzjct.kura.util.interfaces.Wrapper.mc

import net.minecraft.client.gui.GuiGraphicsExtractor

object FpsHUD : HUDModule(name = "FpsHUD", langName = "帧数显示", x = 12f, y = 44f) {
    override fun onRender(context: GuiGraphicsExtractor) {
        val fps = mc.fps
        val tone = when {
            fps < 30 -> InfoTone.ERROR
            fps < 60 -> InfoTone.WARNING
            else -> InfoTone.PRIMARY
        }
        renderInfoHud(context, "FPS", fps.toString(), tone)
    }
}
