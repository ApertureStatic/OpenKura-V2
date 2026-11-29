package dev.dyzjct.kura.util.combat.crystal

import dev.dyzjct.kura.util.world.isOf
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.entity.boss.enderdragon.EndCrystal
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.util.Mth
import net.minecraft.world.phys.Vec3
import net.minecraft.world.level.Level

class CrystalPositionCache {
    private var cached: List<BlockPos> = emptyList()
    private var lastBuild = 0L
    private var dirty = true
    private var lastCenter: Vec3? = null

    fun get(world: Level, eye: Vec3, placeRange: Double, allowCrystalOccupied: Boolean): List<BlockPos> {
        val now = System.currentTimeMillis()
        val since = now - lastBuild

        val moved = lastCenter == null || lastCenter!!.distanceToSqr(eye) > MOVE_SQR
        val timedOut = since >= REBUILD_INTERVAL_MS

        if (dirty) {
            if (since < MIN_REBUILD_INTERVAL_MS) return cached
        } else if (!moved && !timedOut) {
            return cached
        }

        cached = build(world, eye, placeRange, allowCrystalOccupied)
        lastCenter = eye
        lastBuild = now
        dirty = false
        return cached
    }

    fun invalidate() {
        dirty = true
    }

    private fun build(world: Level, eye: Vec3, placeRange: Double, allowCrystalOccupied: Boolean): List<BlockPos> {
        val radius = Mth.ceil(placeRange)
        val rangeSq = placeRange * placeRange

        val center = BlockPos.containing(eye)
        val cx = center.x
        val cy = center.y
        val cz = center.z

        val out = ArrayList<BlockPos>(256)
        val pos = BlockPos.MutableBlockPos()

        for (dx in -radius..radius) {
            for (dy in -radius..radius) {
                for (dz in -radius..radius) {
                    val x = cx + dx
                    val y = cy + dy
                    val z = cz + dz

                    pos.set(x, y, z)
                    val base = world.getBlockState(pos)
                    if (!base.isOf(Blocks.OBSIDIAN) && !base.isOf(Blocks.BEDROCK)) continue

                    val ex = x + 0.5
                    val ey = y + 1.0
                    val ez = z + 0.5
                    if (eye.distanceToSqr(ex, ey, ez) > rangeSq) continue

                    pos.set(x, y + 1, z)
                    if (!usableSpace(world, pos)) continue
                    if (!entityFree(world, x, y, z, allowCrystalOccupied)) continue

                    out.add(BlockPos(x, y, z))
                }
            }
        }
        return out
    }

    private fun usableSpace(world: Level, pos: BlockPos): Boolean {
        if (world.isOutsideBuildHeight(pos)) return false
        val state = world.getBlockState(pos)
        if (!state.fluidState.isEmpty) return false
        if (state.isOf(Blocks.COBWEB)) return false
        return state.canBeReplaced()
    }

    private fun entityFree(world: Level, x: Int, y: Int, z: Int, allowCrystalOccupied: Boolean): Boolean {
        val box = AABB(x.toDouble(), y + 1.0, z.toDouble(), x + 1.0, y + 2.0, z + 1.0)
        for (entity in world.getEntities(null, box)) {
            if (entity !is EndCrystal || !entity.isAlive) continue
            if (!allowCrystalOccupied) return false
        }
        return true
    }

    companion object {
        private const val REBUILD_INTERVAL_MS = 1000L
        private const val MIN_REBUILD_INTERVAL_MS = 120L
        private const val MOVE_SQR = 4.0
    }
}
