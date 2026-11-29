package dev.dyzjct.kura.module.hud

import dev.dyzjct.kura.util.inventory.armorItems
import dev.dyzjct.kura.gui.clickgui.render.DrawScope
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.HUDModule
import dev.dyzjct.kura.module.modules.client.ClickGui
import dev.dyzjct.kura.module.modules.client.UiSetting
import dev.dyzjct.kura.system.render.graphic.Render2DEngine
import dev.dyzjct.kura.system.render.newfont.FontRenderers
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import java.awt.Color

object ArmorHUD : HUDModule(name = "ArmorHUD", langName = "装备渲染", x = 220f, y = 310f, category = Category.HUD) {
    private val damage = bsetting("RenderDamage", true)

    private const val SLOT_STEP = 19f
    private const val SLOT_W = 16f

    override var width: Float = 80f
    override var height: Float
        get() = if (damage.value) 29f else 18f
        set(_) {}

    override fun prepareEditorLayout() {
        width = 80f
    }

    override fun onRender(context: GuiGraphicsExtractor) {
        val armorItems = mc.player?.armorItems ?: return
        if (armorItems.all { it.isEmpty }) return
        renderArmorRow(context, armorItems.reversed(), preview = false)
    }

    override fun DrawScope.renderEditorPreview(mouseX: Float, mouseY: Float) {
        val armorItems = mc.player?.armorItems
        if (armorItems != null && armorItems.any { !it.isEmpty }) {
            renderArmorRow(context, armorItems.reversed(), preview = false)
        } else {
            val samples = listOf(
                ItemStack(Items.NETHERITE_HELMET),
                ItemStack(Items.NETHERITE_CHESTPLATE),
                ItemStack(Items.NETHERITE_LEGGINGS),
                ItemStack(Items.NETHERITE_BOOTS)
            )
            renderArmorRow(context, samples, preview = true)
        }
    }

    private fun renderArmorRow(context: GuiGraphicsExtractor, items: List<ItemStack>, preview: Boolean) {
        prepareEditorLayout()
        val scheme = UiSetting.getM3Scheme()
        val font = FontRenderers.ui
        val itemOffsetY = if (damage.value) 10f else 1f

        for (i in 0 until 4) {
            val item = items.getOrNull(i) ?: ItemStack.EMPTY
            if (item.isEmpty) continue
            val slotX = x + 3f + i * SLOT_STEP
            val itemY = y + itemOffsetY

            context.item(item, slotX.toInt(), itemY.toInt())
            context.itemDecorations(mc.font, item, slotX.toInt(), itemY.toInt())

            if (damage.value && item.isDamageableItem) {
                val ratio = if (preview) {
                    (0.92f - i * 0.14f).coerceIn(0.15f, 1f)
                } else {
                    ((item.maxDamage - item.damageValue).toFloat() / item.maxDamage.coerceAtLeast(1)).coerceIn(0f, 1f)
                }
                val pct = (ratio * 100f).toInt()
                val durColor = when {
                    ratio > 0.60f -> scheme.success
                    ratio > 0.25f -> scheme.warning
                    else -> scheme.error
                }

                val pctStr = "$pct"
                drawHudText(
                    context = context,
                    text = pctStr,
                    tx = slotX + (SLOT_W - font.getStringWidth(pctStr)) * 0.5f,
                    ty = centeredTextY(y, 10f, font),
                    color = durColor,
                    withShadow = true,
                    font = font
                )

                // Clean slim durability bar under item (only in preview since itemDecorations draws live vanilla bar)
                if (preview) {
                    val barW = 13f
                    val barX = slotX + 1.5f
                    val barY = itemY + 13.5f
                    Render2DEngine.drawRect(context.pose(), barX, barY, barW, 1.5f, Color(0, 0, 0, 180))
                    Render2DEngine.drawRect(context.pose(), barX, barY, barW * ratio, 1.5f, durColor)
                }
            }
        }
    }
}
