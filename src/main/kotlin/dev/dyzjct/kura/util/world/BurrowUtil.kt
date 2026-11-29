package dev.dyzjct.kura.util.world

import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.Shapes
import java.util.function.Function
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** Geometry shared by burrow planning and its collision checks. */
object BurrowUtil {
    private const val EPSILON = 1.0E-6
    private val JUMP = doubleArrayOf(
        0.4199999868869781,
        0.7531999805212017,
        0.9999957640154541,
        1.1661092609382138
    )

    fun getPositions(box: AABB, y: Double): List<BlockPos> {
        val positions = LinkedHashSet<BlockPos>()
        positions.add(BlockPos.containing((box.minX + box.maxX) * 0.5, y, (box.minZ + box.maxZ) * 0.5))
        val minX = floor(box.minX + EPSILON).toInt()
        val maxX = floor(box.maxX - EPSILON).toInt()
        val minZ = floor(box.minZ + EPSILON).toInt()
        val maxZ = floor(box.maxZ - EPSILON).toInt()
        for (x in minX..maxX) {
            for (z in minZ..maxZ) {
                positions.add(BlockPos.containing(x.toDouble(), y, z.toDouble()))
            }
        }
        return positions.toList()
    }

    @JvmOverloads
    fun getPath(
        origin: Vec3,
        box: AABB,
        targets: List<AABB>,
        range: Double,
        collisions: Function<AABB, List<AABB>>,
        drop: Double = 0.0
    ): List<Vec3> {
        val paths = getPaths(origin, box, targets, range, collisions, drop)
        return if (paths.isEmpty()) emptyList() else paths.first()
    }

    fun getPaths(
        origin: Vec3,
        box: AABB,
        targets: List<AABB>,
        range: Double,
        collisions: Function<AABB, List<AABB>>,
        drop: Double
    ): List<List<Vec3>> {
        val paths = ArrayList<List<Vec3>>()
        if (targets.isEmpty()) return paths

        val vertical = ArrayList<Vec3>(JUMP.size)
        for (height in JUMP) {
            vertical.add(origin.add(0.0, height, 0.0))
        }
        if (drop == 0.0 && canMove(origin, box, vertical, collisions) && clears(box.move(0.0, JUMP[3], 0.0), targets)) {
            paths.add(vertical.toList())
        }

        // Clear the placement volume. Existing burrow blocks are not new placements.
        val exits = ArrayList<Vec3>()
        var minX = targets.first().minX
        var maxX = targets.first().maxX
        var minZ = targets.first().minZ
        var maxZ = targets.first().maxZ
        for (target in targets) {
            minX = min(minX, target.minX)
            maxX = max(maxX, target.maxX)
            minZ = min(minZ, target.minZ)
            maxZ = max(maxZ, target.maxZ)
        }
        exits.add(Vec3(minX - box.maxX - 0.002, 0.0, 0.0))
        exits.add(Vec3(maxX - box.minX + 0.002, 0.0, 0.0))
        exits.add(Vec3(0.0, 0.0, minZ - box.maxZ - 0.002))
        exits.add(Vec3(0.0, 0.0, maxZ - box.minZ + 0.002))
        for (x in doubleArrayOf(minX - box.maxX - 0.002, maxX - box.minX + 0.002)) {
            for (z in doubleArrayOf(minZ - box.maxZ - 0.002, maxZ - box.minZ + 0.002)) {
                exits.add(Vec3(x, 0.0, z))
            }
        }
        exits.sortBy { it.lengthSqr() }

        for (candidate in exits) {
            // SelfFill multiplies the displacement needed to clear the target, not
            // a normalized direction. At a two-block boundary this is about .3.
            val exit = candidate.scale(1.0933)
            if (exit.horizontalDistance() > range) continue
            val horizontal = doubleArrayOf(0.42132, 0.95, 1.03, 1.0933)
            val path = ArrayList<Vec3>()
            var samples = horizontal.size
            while (samples > 0) {
                path.clear()
                var previous = origin
                var velocityY = JUMP[0]
                var obstructed = false
                var landing = -1
                for (i in 0 until samples) {
                    // Preserve the original packet samples until an actual collision changes
                    // the jump. Reintegrating the unobstructed jump puts sample 3 above
                    // the block top (1.001335979 instead of 0.999995764).
                    if (!obstructed) {
                        velocityY = origin.y + JUMP[i] - previous.y
                    }
                    val current = box.move(previous.subtract(origin))
                    val shapes = collisions.apply(current.expandTowards(0.0, velocityY, 0.0).inflate(EPSILON))
                        .map { Shapes.create(it) }
                    val movementY = Shapes.collide(Direction.Axis.Y, current, shapes, velocityY)
                    // A completed landing would replace NCP's original setback. Finish
                    // the horizontal exit in the available airborne samples instead.
                    if (drop == 0.0 && i > 0 && velocityY < 0.0 && movementY > velocityY + EPSILON && previous.y > origin.y + EPSILON) {
                        landing = i
                        break
                    }
                    val scaled = origin.add(exit.scale(horizontal[i] / horizontal[samples - 1]))
                    val point = Vec3(scaled.x, previous.y + movementY, scaled.z)
                    if (abs(movementY - velocityY) > EPSILON) {
                        obstructed = true
                        velocityY = 0.0
                    }
                    velocityY = (velocityY - 0.08) * 0.98f
                    path.add(point)
                    previous = point
                }
                if (landing < 0) break
                // Recompute collisions along the shorter, rescaled route as well.
                samples = landing
            }
            if (path.isEmpty()) continue
            val height = path.last().y - origin.y
            if (drop != 0.0) {
                val descent = max(1, ceil(abs(drop - height) / 0.25).toInt())
                for (i in 1..descent) {
                    path.add(origin.add(exit).add(0.0, height + (drop - height) * i / descent, 0.0))
                }
            }
            val end = path.last()
            if (clears(box.move(end.subtract(origin)), targets) && canMove(origin, box, path, collisions, true)) {
                paths.add(path.toList())
            }
        }
        return paths.toList()
    }

    fun clears(box: AABB, targets: List<AABB>): Boolean {
        val contracted = box.deflate(EPSILON)
        for (target in targets) {
            if (contracted.intersects(target)) return false
        }
        return true
    }

    fun canMove(
        origin: Vec3,
        original: AABB,
        path: List<Vec3>,
        collisions: Function<AABB, List<AABB>>
    ): Boolean {
        return canMove(origin, original, path, collisions, false)
    }

    private fun canMove(
        origin: Vec3,
        original: AABB,
        path: List<Vec3>,
        collisions: Function<AABB, List<AABB>>,
        allowInitialOverlap: Boolean
    ): Boolean {
        var from = original.deflate(EPSILON)
        val initial = ArrayList<AABB>()
        for (obstacle in collisions.apply(from)) {
            if (from.intersects(obstacle)) initial.add(obstacle)
        }
        var previous = origin
        for (next in path) {
            if (!next.x.isFinite() || !next.y.isFinite() || !next.z.isFinite()) return false
            val delta = next.subtract(previous)
            val to = from.move(delta)
            for (obstacle in collisions.apply(from.minmax(to).inflate(EPSILON))) {
                // Escaping across a block boundary can increase overlap with one of the
                // initial blocks. Only those blocks are exempt until the body leaves them.
                if (obstacle !in initial && intersectsSweep(from, delta, obstacle)) return false
            }
            initial.removeIf { !to.intersects(it) }
            from = to
            previous = next
        }
        for (obstacle in collisions.apply(from)) {
            if (from.intersects(obstacle) && (!allowInitialOverlap || obstacle !in initial)) return false
        }
        return true
    }

    private fun intersectsSweep(from: AABB, delta: Vec3, block: AABB): Boolean {
        var enter = 0.0
        var leave = 1.0
        val low = doubleArrayOf(block.minX - from.maxX, block.minY - from.maxY, block.minZ - from.maxZ)
        val high = doubleArrayOf(block.maxX - from.minX, block.maxY - from.minY, block.maxZ - from.minZ)
        val movement = doubleArrayOf(delta.x, delta.y, delta.z)
        for (axis in 0 until 3) {
            val distance = movement[axis]
            if (abs(distance) < EPSILON) {
                if (low[axis] >= 0.0 || high[axis] <= 0.0) return false
            } else {
                val a = low[axis] / distance
                val b = high[axis] / distance
                enter = max(enter, min(a, b))
                leave = min(leave, max(a, b))
                if (enter >= leave - EPSILON) return false
            }
        }
        return enter < 1.0 && leave > 0.0
    }

    fun isVisibleSide(eye: Vec3, support: BlockPos, side: Direction): Boolean {
        return when (side) {
            Direction.DOWN -> eye.y <= support.y + EPSILON
            Direction.UP -> eye.y >= support.y + 1.0 - EPSILON
            Direction.NORTH -> eye.z <= support.z + EPSILON
            Direction.SOUTH -> eye.z >= support.z + 1.0 - EPSILON
            Direction.WEST -> eye.x <= support.x + EPSILON
            Direction.EAST -> eye.x >= support.x + 1.0 - EPSILON
        }
    }
}
