package dev.dyzjct.kura.module.modules.misc

import dev.dyzjct.kura.util.world.placeBlock
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.util.time.TimerUtils
import net.minecraft.world.item.BlockItem
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.core.BlockPos

object AirPlace : Module(
    name = "AirPlace",
    description = "Place Block on the AirBlock.",
    category = Category.MISC
) {
    private var placeDelay = TimerUtils()

    init {
        onMotion {
            var ray: BlockPos? = null
            if (mc.hitResult is BlockHitResult) {
                ray = (mc.hitResult as BlockHitResult).blockPos
            }
            ray?.let { r ->
                if (placeDelay.tickAndReset(50L)) {
                    if (mc.options.keyUse.isDown) {
                        if (player.mainHandItem.item !is BlockItem) return@onMotion
                        placeBlock(r, airPlace = true, rotate = false)
                    }
                }
            }
        }
    }
}
