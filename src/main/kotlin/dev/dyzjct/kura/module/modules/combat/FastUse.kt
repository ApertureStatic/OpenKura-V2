package dev.dyzjct.kura.module.modules.combat

import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.util.concurrent.runSafe
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.Items

object FastUse :
    Module(name = "FastUse", description = "Use items faster", category = Category.COMBAT) {
    private val delay = isetting("Delay", 1, 0, 10)
    private val exp = bsetting("XP", true)

    // 伤害箭伤害很高的
    private val bow = bsetting("Bow", false)
    private val block = bsetting("Block", false)

    init {
        onMotion {
            if (player.mainHandItem.item == Items.BOW && bow.value ||
                player.mainHandItem.item == Items.EXPERIENCE_BOTTLE && exp.value ||
                player.mainHandItem.item is BlockItem && block.value
            ) {
                mc.rightClickDelay =
                    mc.rightClickDelay.coerceAtMost(delay.value)
            }
        }
    }

    override fun onDisable() {
        runSafe {
            mc.rightClickDelay = 2
        }
    }
}
