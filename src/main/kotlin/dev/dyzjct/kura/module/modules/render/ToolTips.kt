package dev.dyzjct.kura.module.modules.render

import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import net.minecraft.core.component.DataComponents
import net.minecraft.world.ContainerHelper
import net.minecraft.core.NonNullList
import net.minecraft.util.ProblemReporter
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.minecraft.world.level.storage.TagValueInput

object ToolTips : Module(name = "ToolTips", category = Category.RENDER) {
    var middleClickOpen = bsetting("MiddleClickOpen", true)
    var storage = bsetting("Storage", true)
    var maps = bsetting("Maps", true)
    var shulkerRegear = bsetting("ShulkerRegear", true)

    fun hasItems(itemStack: ItemStack): Boolean {
        val container = itemStack.get(DataComponents.CONTAINER)
        if (container != null) {
            return container.nonEmptyItems().iterator().hasNext()
        }
        val customData = itemStack.get(DataComponents.BLOCK_ENTITY_DATA)
        if (customData != null && customData.contains("Items")) {
            return true
        }
        return false
    }

    fun previewItems(stack: ItemStack, level: Level?): NonNullList<ItemStack> {
        val items = NonNullList.withSize(27, ItemStack.EMPTY)
        val container = stack.get(DataComponents.CONTAINER)
        if (container != null) {
            container.copyInto(items)
        } else if (level != null) {
            val data = stack.get(DataComponents.BLOCK_ENTITY_DATA)?.copyTagWithoutId() ?: return items
            ContainerHelper.loadAllItems(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), data), items)
        }
        return items
    }
}
