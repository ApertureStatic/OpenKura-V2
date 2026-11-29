package dev.dyzjct.kura.module.modules.client

import dev.dyzjct.kura.util.interfaces.Wrapper
import dev.dyzjct.kura.gui.clickgui.ClickGuiScreen
import dev.dyzjct.kura.gui.clickgui.HudEditorScreen
import dev.dyzjct.kura.manager.FileManager.saveAll
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.module.hud.Image
import dev.dyzjct.kura.util.animation.Easing
import com.mojang.blaze3d.platform.InputConstants

object HUDEditor : Module(
    name = "HUDEditor",
    keyCode = InputConstants.KEY_GRAVE,
    category = Category.CLIENT,
    visible = false
) {

    override fun onEnable() {
        if (mc.gui.screen() == ClickGuiScreen) {
            ClickGuiScreen.onClose()
        }

        if (Wrapper.player != null && mc.gui.screen() !is HudEditorScreen) {
            mc.gui.setScreen(HudEditorScreen)
            Image.startTime = System.currentTimeMillis()
        }
    }

    override fun onDisable() {
        if (Easing.IN_QUAD.inc(
                Easing.toDelta(
                    Image.startTime,
                    UiSetting.animationLength
                )
            ) >= 1.0f
        ) Image.startTime = System.currentTimeMillis()
        if (mc.gui.screen() is HudEditorScreen) {
            mc.gui.setScreen(null)
        }
        saveAll()
    }
}
