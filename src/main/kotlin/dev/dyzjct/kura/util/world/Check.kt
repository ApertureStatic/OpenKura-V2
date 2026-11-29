package dev.dyzjct.kura.util.world

import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.util.extension.fastFloor
import dev.dyzjct.kura.util.extension.sq
import dev.dyzjct.kura.util.interfaces.MinecraftWrapper
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.core.Direction
import net.minecraft.world.level.Level

fun Level.getGroundPos(entity: Entity): BlockPos {
    return getGroundPos(entity.boundingBox)
}

fun Level.getGroundPos(boundingBox: AABB): BlockPos {
    val center = boundingBox.center

    val cx = center.x.fastFloor()
    val cz = center.z.fastFloor()

    var rx = cx
    var ry = Int.MIN_VALUE
    var rz = cz

    val pos = BlockPos.MutableBlockPos()

    for (x in boundingBox.minX.fastFloor()..boundingBox.maxX.fastFloor()) {
        for (z in boundingBox.minZ.fastFloor()..boundingBox.maxZ.fastFloor()) {
            for (y in (boundingBox.minY - 0.5).fastFloor() downTo -1) {
                if (y < ry) break

                pos.set(x, y, z)
                val box = this.getBlockState(pos).getCollisionShape(this, pos)
                if (!box.isEmpty && (ry == Int.MIN_VALUE || y > ry || (x - cx).sq <= (rx - cx).sq && (z - cz).sq <= (rz - cz).sq)) {
                    rx = x
                    ry = y
                    rz = z
                }
            }
        }
    }

    return BlockPos(rx, if (ry == Int.MIN_VALUE) -999 else ry, rz)
}

inline fun Level.canBreakBlock(pos: BlockPos): Boolean {
    val blockState = this.getBlockState(pos)
    return blockState.block == Blocks.AIR || blockState.getDestroySpeed(this, pos) != -1.0f
}

fun Level.isLiquid(pos: BlockPos): Boolean {
    return this.getBlockState(pos).liquid()
}

fun SafeClientEvent.hasNeighbor(pos: BlockPos): Boolean {
    return Direction.values().any {
        !world.getBlockState(pos.relative(it)).isReplaceable
    }
}

/**
 * Checks if given [pos] is able to place block in it
 *
 * @return true playing is not colliding with [pos] and there is block below it
 */
fun Level.isPlaceable(pos: BlockPos, entity: Entity) =
    this.getBlockState(pos).isReplaceable
            && this.noCollision(entity, AABB(pos))

fun Level.isPlaceable(pos: BlockPos, ignoreSelfCollide: Boolean = false) =
    this.getBlockState(pos).isReplaceable
            && this.noCollision(if (ignoreSelfCollide) MinecraftWrapper.player else null, AABB(pos))

fun Level.noCollision(pos: BlockPos) = this.noCollision(MinecraftWrapper.player, AABB(pos))

fun Level.noCollision(box: AABB) = this.noCollision(MinecraftWrapper.player, box)

fun Level.noCollision(target: Player, pos: BlockPos) = this.noCollision(target, AABB(pos))
