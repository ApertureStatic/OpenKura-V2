package dev.dyzjct.kura.gui.screen

import com.mojang.blaze3d.systems.RenderSystem
import dev.dyzjct.kura.module.modules.render.ToolTips
import dev.dyzjct.kura.system.render.graphic.Render2DEngine
import dev.dyzjct.kura.util.concurrent.runSafe
import net.minecraft.block.Block
import net.minecraft.block.EnderChestBlock
import net.minecraft.block.ShulkerBoxBlock
import net.minecraft.client.gui.DrawContext
import net.minecraft.client.gui.screen.ingame.ShulkerBoxScreen
import net.minecraft.component.DataComponentTypes
import net.minecraft.entity.player.PlayerInventory
import net.minecraft.inventory.SimpleInventory
import net.minecraft.item.BlockItem
import net.minecraft.item.ItemStack
import net.minecraft.screen.ShulkerBoxScreenHandler
import net.minecraft.text.Text
import net.minecraft.util.Identifier
import net.minecraft.util.collection.DefaultedList
import org.lwjgl.glfw.GLFW

class PeekScreen(
    handler: ShulkerBoxScreenHandler?,
    inventory: PlayerInventory?,
    title: Text?,
    private val block: Block
) : ShulkerBoxScreen(handler, inventory, title) {
    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (!ToolTips.isEnabled) return false
        if (button != GLFW.GLFW_MOUSE_BUTTON_MIDDLE) return false
        val focusedSlot = focusedSlot ?: return false

        runSafe {
            if (!focusedSlot.stack.isEmpty && player.playerScreenHandler.cursorStack.isEmpty) {
                val itemFocused = focusedSlot.stack

                if (ToolTips.hasItems(itemFocused) && ToolTips.middleClickOpen.value) {
                    val container = itemFocused.get(DataComponentTypes.CONTAINER) ?: return false
                    val list = DefaultedList.ofSize(27, ItemStack.EMPTY)
                    container.copyTo(list)
                    val items = list.toTypedArray()

                    mc.setScreen(
                        PeekScreen(
                            ShulkerBoxScreenHandler(0, player.inventory, SimpleInventory(*items)),
                            player.inventory,
                            focusedSlot.stack.name,
                            (focusedSlot.stack.item as BlockItem).block
                        )
                    )
                    return true
                }
            }
        }
        return false
    }

    override fun mouseReleased(mouseX: Double, mouseY: Double, button: Int): Boolean {
        return false
    }

    override fun drawBackground(context: DrawContext, delta: Float, mouseX: Int, mouseY: Int) {
        when (block) {
            is ShulkerBoxBlock -> {
                val c = block.color?.entityColor ?: 0xFFFFFF
                val r = (c shr 16 and 255) / 255f
                val g = (c shr 8 and 255) / 255f
                val b = (c and 255) / 255f
                RenderSystem.setShaderColor(r, g, b, 1.0f)
            }

            is EnderChestBlock -> {
                RenderSystem.setShaderColor(0f, 50f / 255f, 50f / 255f, 1.0f)
            }

            else -> {
                RenderSystem.setShaderColor(1f, 1f, 1f, 1f)
            }
        }
        val i = (this.width - this.backgroundWidth) / 2
        val j = (this.height - this.backgroundHeight) / 2
        Render2DEngine.drawTexture(context, TEXTURE, i + 2, j + 12, 176, 67)
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f)
    }

    companion object {
        private val TEXTURE = Identifier.of("kura", "textures/container.png")
    }
}
