package dev.dyzjct.kura.util.world

import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.util.entity.EntityUtils.eyePosition
import dev.dyzjct.kura.util.math.vector.Vec3f
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3

class PlaceInfo(
    val pos: BlockPos,
    val side: Direction,
    val dist: Double,
    val hitVecOffset: Vec3f,
    val hitVec: Vec3,
    val placedPos: BlockPos
) {
    val hitResult: BlockHitResult get() = BlockHitResult(hitVec, side, pos, false)

    companion object {
        fun SafeClientEvent.newPlaceInfo(pos: BlockPos, side: Direction): PlaceInfo {
            val hitVecOffset = getHitVecOffset(side)
            val hitVec = getHitVec(pos, side)

            return PlaceInfo(pos, side, player.eyePosition.distanceTo(hitVec), hitVecOffset, hitVec, pos.relative(side))
        }
    }
}
