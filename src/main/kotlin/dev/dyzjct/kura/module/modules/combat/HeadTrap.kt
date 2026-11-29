package dev.dyzjct.kura.module.modules.combat

import dev.dyzjct.kura.util.world.placeBlock
import dev.dyzjct.kura.util.combat.getTarget
import dev.dyzjct.kura.util.entity.EntityUtils.boxCheck
import dev.dyzjct.kura.util.math.distanceSqToCenter
import dev.dyzjct.kura.util.math.toBox
import dev.dyzjct.kura.util.player.getTargetSpeed
import dev.dyzjct.kura.manager.HotbarManager.findItemSlot
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.module.modules.client.CombatSystem
import dev.dyzjct.kura.util.time.TimerUtils
import dev.dyzjct.kura.util.world.BlockUtil.checkNearBlocksExtended
import dev.dyzjct.kura.util.extension.sq
import net.minecraft.world.level.block.Blocks

object HeadTrap : Module(name = "HeadTrap", description = "1!5!", category = Category.COMBAT) {

    private var targetRange = dsetting("TargetRange", 8.0, 1.0, 12.0)
    private var placeRange = dsetting("PlaceRange", 5.0, 1.0, 8.0)
    private var placeDelay = isetting("PlaceDelay", 10, 0, 1000)
    private var airPlace = bsetting("AirPlace", false)
    //private var rotate by bsetting("Rotate", false)
    private var topBlock = msetting("TopBlock", TopBlock.Obi)
    private var maxSpeed = dsetting("MaxSpeed", 2.0, 0.0, 20.0)
    private var placeTimer = TimerUtils()

    init {
        onMotion {
            val item = when (topBlock.value) {
                TopBlock.Anchor -> Blocks.RESPAWN_ANCHOR.asItem()
                TopBlock.Web -> Blocks.COBWEB.asItem()
                else -> Blocks.OBSIDIAN.asItem()
            }
            findItemSlot(item)?.let {
                getTarget(targetRange.value)?.let { target ->
                    if (getTargetSpeed(target) > maxSpeed.value) {
                        return@onMotion
                    }
                    if (airPlace.value) {
                        if (placeTimer.tickAndReset(placeDelay.value)) {
                            placeBlock(target.blockPosition().above(2), item, airPlace = true, range = placeRange.value)
                        }

                    } else if (boxCheck(target.blockPosition().above(2).toBox(), true)) {
                        checkNearBlocksExtended(target.blockPosition().above(2))?.let { block ->
                            if (player.distanceSqToCenter(block.position.relative(block.facing)) <= placeRange.value.sq) {
                                if (!world.isEmptyBlock(block.position.relative(block.facing))) return@onMotion
                                if (placeTimer.tickAndReset(placeDelay.value)) {
                                    placeBlock(block.position.relative(block.facing), item, range = placeRange.value)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    enum class TopBlock {
        Obi, Anchor, Web
    }
}
