package dev.dyzjct.kura.module.modules.client

import dev.dyzjct.kura.util.concurrent.runSafe
import dev.dyzjct.kura.gui.clickgui.ClickGuiScreen
import dev.dyzjct.kura.gui.clickgui.HudEditorScreen
import dev.dyzjct.kura.manager.FileManager.saveAll
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.module.hud.Image
import dev.dyzjct.kura.util.animation.Easing
import com.mojang.blaze3d.platform.InputConstants

object ClickGui : Module(
    name = "ClickGUI",
    keyCode = InputConstants.KEY_RSHIFT,
    category = Category.CLIENT,
    visible = true
) {
    var chat = bsetting("ToggleChat", true)

    override fun onEnable() {
        if (mc.gui.screen() == HudEditorScreen) {
            HudEditorScreen.onClose()
        }

        runSafe {
            if (mc.gui.screen() is ClickGuiScreen) {
                return
            }

            mc.gui.setScreen(ClickGuiScreen)

            Image.startTime = System.currentTimeMillis()
        }
    }

    override fun onDisable() {
        runSafe {
            if (Easing.IN_QUAD.inc(
                    Easing.toDelta(
                        Image.startTime,
                        UiSetting.animationLength
                    )
                ) >= 1.0f
            ) Image.startTime = System.currentTimeMillis()
            if (mc.gui.screen() == ClickGuiScreen) {
                ClickGuiScreen.onClose()
            }
            saveAll()
        }
    }
}
