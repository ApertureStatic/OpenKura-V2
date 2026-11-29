package dev.dyzjct.kura.gui.screen

import dev.dyzjct.kura.module.modules.render.ToolTips
import dev.dyzjct.kura.util.concurrent.runSafe
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.EnderChestBlock
import net.minecraft.world.level.block.ShulkerBoxBlock
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.inventory.ShulkerBoxScreen
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.SimpleContainer
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.inventory.ShulkerBoxMenu
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import com.mojang.blaze3d.platform.InputConstants

class PeekScreen(
    handler: ShulkerBoxMenu,
    inventory: Inventory,
    title: Component,
    private val block: Block
) : ShulkerBoxScreen(handler, inventory, title) {
    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (!ToolTips.isEnabled) return false
        if (event.button() != InputConstants.MOUSE_BUTTON_MIDDLE) return false
        val slot = hoveredSlot ?: return false

        runSafe {
            if (!slot.item.isEmpty && menu.carried.isEmpty) {
                val itemFocused = slot.item

                if (ToolTips.hasItems(itemFocused) && ToolTips.middleClickOpen.value) {
                    val list = ToolTips.previewItems(itemFocused, world)
                    val containerBlock = (itemFocused.item as? BlockItem)?.block ?: return false

                    mc.gui.setScreen(
                        PeekScreen(
                            ShulkerBoxMenu(0, player.inventory, SimpleContainer(*list.toTypedArray())),
                            player.inventory,
                            itemFocused.hoverName,
                            containerBlock
                        )
                    )
                    return true
                }
            }
        }
        return false
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        return false
    }

    override fun extractBackground(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        val tint = when (block) {
            is ShulkerBoxBlock -> block.color?.textureDiffuseColor ?: 0xFFFFFF
            is EnderChestBlock -> 0x003232
            else -> 0xFFFFFF
        } or 0xFF000000.toInt()
        val left = (width - imageWidth) / 2
        val top = (height - imageHeight) / 2
        context.blit(RenderPipelines.GUI_TEXTURED, TEXTURE, left + 2, top + 12, 0f, 0f, 176, 67, 176, 67, tint)
    }

    companion object {
        private val TEXTURE = Identifier.fromNamespaceAndPath("kura", "textures/container.png")
    }
}
