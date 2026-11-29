package dev.dyzjct.kura.util.world.hole

import dev.dyzjct.kura.util.world.collidesWithAnyBlock
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.minecraft.world.level.Level

class HoleInfo(
    val origin: BlockPos,
    val center: Vec3,
    val boundingBox: AABB,
    val holePos: Array<BlockPos>,
    val surroundPos: Array<BlockPos>,
    val type: HoleType,
    val isTrapped: Boolean,
    val isFullyTrapped: Boolean
) {
    val isHole = type != HoleType.NONE
    val isSafe = type == HoleType.BEDROCK
    val isTwo = type == HoleType.TWO
    val isFour = type == HoleType.FOUR

    fun canEnter(world: Level, pos: BlockPos): Boolean {
        val headPosY = pos.y + 2
        if (origin.y >= headPosY) return false
        val box = boundingBox.inflate(0.0, headPosY - origin.y - 1.0, 0.0)
        return !world.collidesWithAnyBlock(box)
    }

    override fun equals(other: Any?) =
        this === other
                || other is HoleInfo
                && origin == other.origin

    override fun hashCode() =
        origin.hashCode()

    companion object {
        fun empty(pos: BlockPos) =
            HoleInfo(
                pos,
                Vec3.ZERO,
                emptyBox,
                emptyBlockPosArray,
                emptyBlockPosArray,
                HoleType.NONE,
                isTrapped = false,
                isFullyTrapped = false,
            )

        private val emptyBox = AABB(0.0, 0.0, 0.0, 1.0, 1.0, 1.0)

        private val emptyBlockPosArray = emptyArray<BlockPos>()
    }
}
