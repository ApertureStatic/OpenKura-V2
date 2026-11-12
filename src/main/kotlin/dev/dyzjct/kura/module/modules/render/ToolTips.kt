package dev.dyzjct.kura.module.modules.render

import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import net.minecraft.component.DataComponentTypes
import net.minecraft.item.ItemStack

object ToolTips : Module(name = "ToolTips", category = Category.RENDER) {
    var middleClickOpen = bsetting("MiddleClickOpen", true)
    var storage = bsetting("Storage", true)
    var maps = bsetting("Maps", true)
    var shulkerRegear = bsetting("ShulkerRegear", true)

    fun hasItems(itemStack: ItemStack): Boolean {
        val container = itemStack.get(DataComponentTypes.CONTAINER)
        if (container != null) {
            return container.iterateNonEmpty().iterator().hasNext()
        }
        val customData = itemStack.get(DataComponentTypes.BLOCK_ENTITY_DATA)
        if (customData != null && customData.contains("Items")) {
            return true
        }
        return false
    }
}
