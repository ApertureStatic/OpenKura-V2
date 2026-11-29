package dev.dyzjct.kura.module.modules.player

import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3
import kotlin.math.abs

object HitboxDesync : Module(name = "HitboxDesync", category = Category.PLAYER) {
    private const val MAGIC_OFFSET = 0.20000996883537

    init {
        onMotion {
            val f = player.horizontalFacing
            val bb = player.boundingBox
            val center: Vec3 = bb.center
            val offset = Vec3(f.unitVector)
            val fin = merge(Vec3.of(BlockPos.containing(center)).add(.5, 0.0, .5).add(offset.multiply(MAGIC_OFFSET)), f)
            player.setPosition(
                if (fin.x == 0.0) player.x else fin.x,
                player.y,
                if (fin.z == 0.0) player.z else fin.z
            )
            disable()
        }
    }

    private fun merge(a: Vec3, facing: Direction): Vec3 {
        return Vec3(
            a.x * abs(facing.unitVector.x()),
            a.y * abs(facing.unitVector.y()),
            a.z * abs(facing.unitVector.z())
        )
    }
}
