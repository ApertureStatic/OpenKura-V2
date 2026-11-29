package dev.dyzjct.kura.util.math

import dev.dyzjct.kura.util.math.VectorUtils.plus
import dev.dyzjct.kura.util.math.VectorUtils.times
import dev.dyzjct.kura.util.math.VectorUtils.toViewVec
import dev.dyzjct.kura.util.math.vector.Vec2f
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3
import kotlin.math.min

val AABB.xCenter get() = minX + xsize * 0.5
val AABB.yCenter get() = minY + ysize * 0.5
val AABB.zCenter get() = minZ + zsize * 0.5
val AABB.lengths get() = Vec3(xsize, ysize, zsize)

fun AABB.corners(scale: Double): Array<Vec3> {
    val growSizes = lengths * (scale - 1.0)
    return inflate(growSizes.x, growSizes.y, growSizes.z).corners()
}

fun AABB.corners() = arrayOf(
    Vec3(minX, minY, minZ),
    Vec3(minX, minY, maxZ),
    Vec3(minX, maxY, minZ),
    Vec3(minX, maxY, maxZ),
    Vec3(maxX, minY, minZ),
    Vec3(maxX, minY, maxZ),
    Vec3(maxX, maxY, minZ),
    Vec3(maxX, maxY, maxZ),
)

fun AABB.side(side: Direction, scale: Double = 0.5): Vec3 {
    val lengths = lengths
    val sideDirectionVec = side.step.toVec3d()
    return lengths * sideDirectionVec * scale + center
}

fun AABB.scale(multiplier: Double): AABB {
    return this.scale(multiplier, multiplier, multiplier)
}

fun AABB.scale(x: Double, y: Double, z: Double): AABB {
    val halflengthX = this.xsize * 0.5
    val halflengthY = this.ysize * 0.5
    val halflengthZ = this.zsize * 0.5

    return this.inflate(halflengthX * (x - 1.0), halflengthY * (y - 1.0), halflengthZ * (z - 1.0))
}

fun AABB.scale(multiplier: Float): AABB {
    return this.scale(multiplier, multiplier, multiplier)
}

fun AABB.scale(x: Float, y: Float, z: Float): AABB {
    val halflengthX = this.xsize * 0.5f
    val halflengthY = this.ysize * 0.5f
    val halflengthZ = this.zsize * 0.5f

    return this.inflate(halflengthX * (x - 1f), halflengthY * (y - 1f), halflengthZ * (z - 1f))
}

fun AABB.limitSize(x: Double, y: Double, z: Double): AABB {
    val halfX = min(xsize, x) / 2.0
    val halfY = min(ysize, y) / 2.0
    val halfZ = min(zsize, z) / 2.0
    val center = center

    return AABB(
        center.x - halfX, center.y - halfY, center.z - halfZ,
        center.x + halfX, center.y + halfY, center.z + halfZ,
    )
}

fun AABB.intersectsBlock(x: Int, y: Int, z: Int): Boolean {
    return intersects(x.toDouble(), y.toDouble(), z.toDouble(), x + 1.0, y + 1.0, z + 1.0)
}

fun AABB.intersectsBlock(pos: BlockPos): Boolean {
    return intersectsBlock(pos.x, pos.y, pos.z)
}

fun AABB.isInSight(
    posFrom: Vec3,
    rotation: Vec2f,
    range: Double = 8.0,
    tolerance: Double = 0.0
): Boolean {
    return isInSight(posFrom, rotation.toViewVec(), range)
}

fun AABB.isInSight(
    posFrom: Vec3,
    viewVec: Vec3,
    range: Double = 4.25,
    tolerance: Double = 0.0
): Boolean {
    val sightEnd = posFrom.add(viewVec.times(range))
    return inflate(tolerance).intersects(posFrom, sightEnd)
}
