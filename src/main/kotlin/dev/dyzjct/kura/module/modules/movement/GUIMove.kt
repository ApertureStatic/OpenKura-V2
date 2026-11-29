package dev.dyzjct.kura.module.modules.movement

import dev.dyzjct.kura.util.screen.ScreenUtils.notWhiteListScreen
import dev.dyzjct.kura.gui.clickgui.ClickGuiScreen
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import com.mojang.blaze3d.platform.InputConstants

object GUIMove : Module(
    name = "GUIMove",
    description = "Moving when Gui is open.",
    category = Category.MOVEMENT
) {


    init {
        onMotion {
            val currentScreen = mc.gui.screen() ?: return@onMotion

            if (ClickGuiScreen.inSearching && currentScreen is ClickGuiScreen) {
                return@onMotion
            }

            if (currentScreen.notWhiteListScreen()) {
                return@onMotion
            }

            for (k in arrayOf(
                mc.options.keyUp,
                mc.options.keyDown,
                mc.options.keyLeft,
                mc.options.keyRight,
                mc.options.keyJump,
                mc.options.keySprint
            )) {
                val key = InputConstants.getKey(k.saveString())
                k.isDown = key.type == InputConstants.Type.KEYBOARD && InputConstants.isKeyDown(key.value)
            }
        }
    }
}
