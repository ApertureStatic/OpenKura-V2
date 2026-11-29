package dev.dyzjct.kura.util.screen

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.ChatScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.*
import net.minecraft.world.item.CreativeModeTabs

object ScreenUtils {
    fun Screen.notWhiteListScreen(): Boolean {
        return this is CreativeModeInventoryScreen && CreativeModeInventoryScreen.selectedTab === CreativeModeTabs.searchTab()
                || this is ChatScreen
                || this is SignEditScreen
                || this is AnvilScreen
                || this is AbstractCommandBlockEditScreen
                || this is StructureBlockEditScreen
    }

    fun Screen?.safeReturn(): Boolean {
        val mc = Minecraft.getInstance()
        return !mc.isWindowActive || mc.level == null || mc.player == null ||
            (this != null && (this !is AbstractContainerScreen<*> || focused is EditBox || notWhiteListScreen()))
    }
}
