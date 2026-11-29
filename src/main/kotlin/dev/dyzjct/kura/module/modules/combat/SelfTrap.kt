package dev.dyzjct.kura.module.modules.combat

import dev.dyzjct.kura.util.world.placeBlock
import dev.dyzjct.kura.util.concurrent.runSafe
import dev.dyzjct.kura.util.world.isPlaceable
import dev.dyzjct.kura.manager.EntityManager
import dev.dyzjct.kura.manager.HotbarManager.findItemSlot
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.util.time.TimerUtils
import net.minecraft.world.entity.boss.enderdragon.EndCrystal
import net.minecraft.world.item.Items
import net.minecraft.world.InteractionHand
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB

object SelfTrap : Module(name = "SelfTrap", category = Category.COMBAT) {

    private var placeDelay = isetting("PlaceDelay", 10, 0, 1000)
    private var rotate = bsetting("Rotate", false)
    private var placeTimer = TimerUtils()
    private var attackTimer = TimerUtils()

    override fun onEnable() {
        runSafe {
            if (findItemSlot(Items.OBSIDIAN) == null) {
                disable()
                return
            }
            placeTimer.reset()
        }
    }

    init {
        onMotion {
            findItemSlot(Items.OBSIDIAN)?.let {
                if (placeTimer.tickAndReset(placeDelay.value)) {
                    for (offset in offsetsDefault) {
                        val pos = player.blockPosition().offset(offset)
                        if (!world.isPlaceable(pos)) continue
                        var breakCrystal = false
                        if (attackTimer.passedMs(50L)) {
                            for (entity in EntityManager.entity) {
                                if (breakCrystal && entity is EndCrystal) continue
                                if (!entity.isAlive) continue
                                if (!entity.boundingBox.intersects(AABB(pos))) continue
                                if (entity !is EndCrystal) continue
                                playerController.attack(player, entity)
                                player.swing(InteractionHand.MAIN_HAND, player.mainHandItem.attackAnimation, false)
                                breakCrystal = true
                                attackTimer.reset()
                            }
                        }
                        placeBlock(pos, Items.OBSIDIAN, airPlace = true, rotate = rotate.value)
                    }
                }
            }
        }
    }

    private var offsetsDefault = arrayOf(
        BlockPos(0, 0, -1),
        BlockPos(1, 0, 0),
        BlockPos(0, 0, 1),
        BlockPos(-1, 0, 0),
        BlockPos(0, 1, -1),
        BlockPos(1, 1, 0),
        BlockPos(0, 1, 1),
        BlockPos(-1, 1, 0),
        BlockPos(0, 2, -1),
        BlockPos(1, 2, 0),
        BlockPos(0, 2, 1),
        BlockPos(-1, 2, 0),
        BlockPos(0, 2, 0),
    )
}
