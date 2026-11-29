package dev.dyzjct.kura.util.combat.crystal

import net.minecraft.world.level.block.state.BlockState
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.util.Mth
import net.minecraft.world.phys.Vec3
import net.minecraft.world.level.Level
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

class CrystalBlockSnapshot private constructor(
    private val originX: Int,
    private val originY: Int,
    private val originZ: Int,
    private val size: Int,
    private val solid: BooleanArray,
    private val partial: Array<Array<AABB>?>
) {
    private var solids = false
    private val pending = ConcurrentLinkedQueue<PendingUpdate>()

    private data class PendingUpdate(
        val x: Int,
        val y: Int,
        val z: Int,
        val full: Boolean,
        val boxes: Array<AABB>?
    )

    init {
        recomputeSolids()
    }

    private fun recomputeSolids() {
        var any = false
        for (b in solid) {
            if (b) {
                any = true
                break
            }
        }
        if (!any) {
            for (arr in partial) {
                if (arr != null && arr.isNotEmpty()) {
                    any = true
                    break
                }
            }
        }
        solids = any
    }

    fun hasSolids(): Boolean = solids

    fun isUsable(): Boolean = size > 1

    fun enqueueUpdate(world: Level, pos: BlockPos, threshold: Float) {
        enqueueUpdate(world, pos, world.getBlockState(pos), threshold)
    }

    fun enqueueUpdate(world: Level, pos: BlockPos, state: BlockState, threshold: Float) {
        if (!covers(pos.x, pos.y, pos.z)) return

        var full = false
        var boxes: Array<AABB>? = null

        if (!state.isAir && state.block.explosionResistance >= threshold) {
            val shape = state.getCollisionShape(world, pos)
            if (!shape.isEmpty) {
                if (state.isCollisionShapeFullBlock(world, pos)) {
                    full = true
                } else {
                    val list = shape.toAabbs()
                    if (list.isNotEmpty()) {
                        boxes = Array(list.size) { i ->
                            list[i].move(pos.x.toDouble(), pos.y.toDouble(), pos.z.toDouble())
                        }
                    }
                }
            }
        }
        pending.add(PendingUpdate(pos.x, pos.y, pos.z, full, boxes))
    }

    fun applyPending() {
        while (true) {
            val u = pending.poll() ?: break
            val lx = u.x - originX
            val ly = u.y - originY
            val lz = u.z - originZ
            if (lx < 0 || ly < 0 || lz < 0 || lx >= size || ly >= size || lz >= size) continue

            val i = index(lx, ly, lz, size)
            solid[i] = u.full
            partial[i] = u.boxes
        }
        recomputeSolids()
    }

    fun patch(x: Int, y: Int, z: Int, fullCube: Boolean) {
        val lx = x - originX
        val ly = y - originY
        val lz = z - originZ
        if (lx < 0 || ly < 0 || lz < 0 || lx >= size || ly >= size || lz >= size) return

        val i = index(lx, ly, lz, size)
        solid[i] = fullCube
        partial[i] = null
        if (fullCube) solids = true
    }

    fun covers(x: Int, y: Int, z: Int): Boolean {
        val lx = x - originX
        val ly = y - originY
        val lz = z - originZ
        return lx in 0 until size && ly in 0 until size && lz in 0 until size
    }

    fun isSolid(x: Int, y: Int, z: Int): Boolean {
        val lx = x - originX
        val ly = y - originY
        val lz = z - originZ
        if (lx < 0 || ly < 0 || lz < 0 || lx >= size || ly >= size || lz >= size) return false
        return solid[index(lx, ly, lz, size)]
    }

    fun visible(start: Vec3, end: Vec3): Boolean =
        visible(start.x, start.y, start.z, end.x, end.y, end.z)

    fun visible(sx: Double, sy: Double, sz: Double, ex: Double, ey: Double, ez: Double): Boolean {
        val dx = ex - sx
        val dy = ey - sy
        val dz = ez - sz

        var x = Mth.floor(sx)
        var y = Mth.floor(sy)
        var z = Mth.floor(sz)
        val endX = Mth.floor(ex)
        val endY = Mth.floor(ey)
        val endZ = Mth.floor(ez)

        val stepX = Integer.signum(endX - x)
        val stepY = Integer.signum(endY - y)
        val stepZ = Integer.signum(endZ - z)

        val tDeltaX = if (dx == 0.0) Double.MAX_VALUE else abs(1.0 / dx)
        val tDeltaY = if (dy == 0.0) Double.MAX_VALUE else abs(1.0 / dy)
        val tDeltaZ = if (dz == 0.0) Double.MAX_VALUE else abs(1.0 / dz)

        var tMaxX = firstBoundary(sx, dx)
        var tMaxY = firstBoundary(sy, dy)
        var tMaxZ = firstBoundary(sz, dz)

        var guard = 0
        while (guard++ < 64) {
            if (x == endX && y == endY && z == endZ) return true

            if (tMaxX < tMaxY && tMaxX < tMaxZ) {
                x += stepX
                tMaxX += tDeltaX
            } else if (tMaxY < tMaxZ) {
                y += stepY
                tMaxY += tDeltaY
            } else {
                z += stepZ
                tMaxZ += tDeltaZ
            }

            val lx = x - originX
            val ly = y - originY
            val lz = z - originZ
            if (lx < 0 || ly < 0 || lz < 0 || lx >= size || ly >= size || lz >= size) {
                return false
            }

            val i = index(lx, ly, lz, size)
            if (solid[i]) return false

            val boxes = partial[i]
            if (boxes != null) {
                for (box in boxes) {
                    if (segmentHitsBox(sx, sy, sz, dx, dy, dz, box)) return false
                }
            }
        }
        return true
    }

    companion object {
        const val IGNORE_TERRAIN_THRESHOLD: Float = 600.0f
        const val VANILLA_THRESHOLD: Float = 0.0f

        @JvmField
        val EMPTY = CrystalBlockSnapshot(0, 0, 0, 1, BooleanArray(1), arrayOfNulls(1))

        @JvmStatic
        fun build(world: Level, center: Vec3, radius: Int): CrystalBlockSnapshot =
            build(world, center, radius, VANILLA_THRESHOLD)

        @JvmStatic
        fun build(world: Level, center: Vec3, radius: Int, threshold: Float): CrystalBlockSnapshot {
            val size = radius * 2 + 1
            val solid = BooleanArray(size * size * size)
            val partial = arrayOfNulls<Array<AABB>>(size * size * size)

            val ox = Mth.floor(center.x) - radius
            val oy = Mth.floor(center.y) - radius
            val oz = Mth.floor(center.z) - radius

            val pos = BlockPos.MutableBlockPos()

            for (x in 0 until size) {
                for (y in 0 until size) {
                    for (z in 0 until size) {
                        pos.set(ox + x, oy + y, oz + z)
                        if (world.isOutsideBuildHeight(pos)) continue

                        val state: BlockState = world.getBlockState(pos)
                        if (state.isAir) continue
                        if (state.block.explosionResistance < threshold) continue

                        val shape = state.getCollisionShape(world, pos)
                        if (shape.isEmpty) continue

                        val i = index(x, y, z, size)

                        if (state.isCollisionShapeFullBlock(world, pos)) {
                            solid[i] = true
                            continue
                        }

                        val list = shape.toAabbs()
                        if (list.isEmpty()) continue

                        partial[i] = Array(list.size) { k ->
                            list[k].move(pos.x.toDouble(), pos.y.toDouble(), pos.z.toDouble())
                        }
                    }
                }
            }
            return CrystalBlockSnapshot(ox, oy, oz, size, solid, partial)
        }

        private fun index(x: Int, y: Int, z: Int, size: Int): Int = (y * size + x) * size + z

        private fun segmentHitsBox(
            sx: Double, sy: Double, sz: Double,
            dx: Double, dy: Double, dz: Double,
            box: AABB
        ): Boolean {
            var tmin = 0.0
            var tmax = 1.0

            if (abs(dx) < 1.0e-9) {
                if (sx < box.minX || sx > box.maxX) return false
            } else {
                var t1 = (box.minX - sx) / dx
                var t2 = (box.maxX - sx) / dx
                if (t1 > t2) { val t = t1; t1 = t2; t2 = t }
                tmin = max(tmin, t1)
                tmax = min(tmax, t2)
                if (tmin > tmax) return false
            }

            if (abs(dy) < 1.0e-9) {
                if (sy < box.minY || sy > box.maxY) return false
            } else {
                var t1 = (box.minY - sy) / dy
                var t2 = (box.maxY - sy) / dy
                if (t1 > t2) { val t = t1; t1 = t2; t2 = t }
                tmin = max(tmin, t1)
                tmax = min(tmax, t2)
                if (tmin > tmax) return false
            }

            if (abs(dz) < 1.0e-9) {
                if (sz < box.minZ || sz > box.maxZ) return false
            } else {
                var t1 = (box.minZ - sz) / dz
                var t2 = (box.maxZ - sz) / dz
                if (t1 > t2) { val t = t1; t1 = t2; t2 = t }
                tmin = max(tmin, t1)
                tmax = min(tmax, t2)
                if (tmin > tmax) return false
            }

            return true
        }

        private fun firstBoundary(from: Double, delta: Double): Double {
            if (delta == 0.0) return Double.MAX_VALUE
            return if (delta > 0) {
                val next = floor(from) + 1.0
                (next - from) / delta
            } else {
                val next = floor(from)
                (from - next) / -delta
            }
        }
    }
}
