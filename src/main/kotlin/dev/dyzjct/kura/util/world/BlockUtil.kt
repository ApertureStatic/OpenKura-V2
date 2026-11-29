package dev.dyzjct.kura.util.world

import dev.dyzjct.kura.util.world.isStrictDirection as checkStrictDirection
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.module.modules.client.CombatSystem
import dev.dyzjct.kura.module.modules.player.PacketMine
import dev.dyzjct.kura.util.entity.EntityUtils.boxCheck
import dev.dyzjct.kura.util.extension.fastCeil
import dev.dyzjct.kura.util.inventory.getEnchantmentLevel
import dev.dyzjct.kura.util.inventory.isTool
import dev.dyzjct.kura.util.inventory.slot.hotbarSlots
import dev.dyzjct.kura.util.inventory.slot.currentHotbarSlot
import dev.dyzjct.kura.util.inventory.slot.playerScreenHandlerSlots
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.FireBlock
import net.minecraft.world.item.enchantment.Enchantments
import net.minecraft.world.entity.Entity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.phys.HitResult
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3
import net.minecraft.world.level.ClipContext

typealias BlockUtils = BlockUtil

object BlockUtil {
    fun SafeClientEvent.getStrictFacing(pos: BlockPos): Direction {
        return getMiningSide(pos) ?: Direction.UP
    }

    fun SafeClientEvent.getNeighbor(pos: BlockPos): EasyBlock? {
        val hit = getPlacementHit(pos) ?: return null
        return EasyBlock(hit.blockPos, hit.direction)
    }

    fun SafeClientEvent.getAnchorBlock(pos: BlockPos, strictDirection: Boolean): AnchorBlock? {
        val click = getMiningSide(pos)
        for (side in Direction.entries) {
            val offsetPos = pos.relative(side)
            val oppositeSide = side.opposite
            if (strictDirection && !getVisibleSides(offsetPos, true).contains(oppositeSide)) continue
            if (world.getBlockState(offsetPos).isReplaceable) continue
            click?.let {
                return AnchorBlock(offsetPos, oppositeSide ?: Direction.UP, it)
            }
        }
        return null
    }

    @JvmStatic
    fun SafeClientEvent.calcBreakTime(pos: BlockPos, inventory: Boolean, currentSlotOnly: Boolean = false): Float {
        val blockState = world.getBlockState(pos)

        val hardness = blockState.getDestroySpeed(world, pos)
        val breakSpeed = getBreakSpeed(blockState, inventory, currentSlotOnly)

        if (breakSpeed == -1.0f) {
            return -1f
        }

        val relativeDamage = breakSpeed / hardness / 30.0f
        val ticks = (0.7f / relativeDamage).fastCeil()
        return ticks * 50f
    }

    @JvmStatic
    fun SafeClientEvent.getBreakSpeed(
        blockState: BlockState,
        inventory: Boolean = false,
        currentSlotOnly: Boolean = false
    ): Float {
        var maxSpeed = 1.0f
        val slots = when {
            currentSlotOnly -> listOf(player.currentHotbarSlot)
            inventory -> player.playerScreenHandlerSlots
            else -> player.hotbarSlots
        }
        for (slot in slots) {
            val stack = slot.item

            if (stack.isEmpty || !stack.item.isTool) {
                continue
            } else {
                var speed = stack.getDestroySpeed(blockState)

                if (speed <= 1.0f) {
                    continue
                } else {
                    val efficiency = stack.getEnchantmentLevel(Enchantments.EFFICIENCY)
                    if (efficiency > 0) {
                        speed += efficiency * efficiency + 1.0f
                    }
                }

                if (speed > maxSpeed) {
                    maxSpeed = speed
                }
            }
        }

        return maxSpeed
    }

    @JvmStatic
    fun SafeClientEvent.getBreakSpeedObi(blockState: BlockState): Float {
        var maxSpeed = 1.0f
        var speed = ItemStack(Items.DIAMOND_PICKAXE).getDestroySpeed(blockState)
        speed += 5 * 5 + 1.0f
        if (speed > maxSpeed) {
            maxSpeed = speed
        }
        return maxSpeed
    }

    fun SafeClientEvent.checkNearBlocksExtended(blockPos: BlockPos): BlockPosWithFacing? {
        var ret = checkNearBlocks(blockPos)
        if (ret != null) return ret
        ret = checkNearBlocks(blockPos.offset(-1, 0, 0))
        if (ret != null) return ret
        ret = checkNearBlocks(blockPos.offset(1, 0, 0))
        if (ret != null) return ret
        ret = checkNearBlocks(blockPos.offset(0, 0, 1))
        if (ret != null) return ret
        ret = checkNearBlocks(blockPos.offset(0, 0, -1))
        if (ret != null) return ret
        ret = checkNearBlocks(blockPos.offset(-2, 0, 0))
        if (ret != null) return ret
        ret = checkNearBlocks(blockPos.offset(2, 0, 0))
        if (ret != null) return ret
        ret = checkNearBlocks(blockPos.offset(0, 0, 2))
        if (ret != null) return ret
        ret = checkNearBlocks(blockPos.offset(0, 0, -2))
        if (ret != null) return ret
        ret = checkNearBlocks(blockPos.offset(0, -1, 0))
        val blockPos2 = blockPos.below()
        if (ret != null) return ret
        ret = checkNearBlocks(blockPos2.offset(1, 0, 0))
        if (ret != null) return ret
        ret = checkNearBlocks(blockPos2.offset(-1, 0, 0))
        if (ret != null) return ret
        ret = checkNearBlocks(blockPos2.offset(0, 0, 1))
        val blockPos3 = blockPos2.below()
        if (ret != null) return ret
        ret = checkNearBlocks(blockPos3.offset(1, 0, 0))
        if (ret != null) return ret
        ret = checkNearBlocks(blockPos3.offset(-1, 0, 0))
        if (ret != null) return ret
        ret = checkNearBlocks(blockPos3.offset(0, 0, 1))
        return ret ?: checkNearBlocks(blockPos3.offset(0, 0, -1))
    }

    private fun SafeClientEvent.checkNearBlocks(blockPos: BlockPos): BlockPosWithFacing? {
        if (world.getBlockState(blockPos.offset(0, -1, 0)).isSolid && boxCheck(
                AABB(
                    blockPos.offset(
                        0,
                        -1,
                        0
                    )
                )
            ) && blockPos.offset(0, -1, -1) != PacketMine.blockData?.blockPos
        ) return BlockPosWithFacing(
            blockPos.offset(
                0, -1, 0
            ), Direction.UP
        ) else if (world.getBlockState(blockPos.offset(-1, 0, 0)).isSolid && boxCheck(
                AABB(
                    blockPos.offset(
                        -1,
                        0,
                        0
                    )
                )
            ) && blockPos.offset(-1, 0, 0) != PacketMine.blockData?.blockPos
        ) return BlockPosWithFacing(
            blockPos.offset(
                -1, 0, 0
            ), Direction.EAST
        ) else if (world.getBlockState(
                blockPos.offset(
                    1, 0, 0
                )
            ).isSolid && boxCheck(AABB(blockPos.offset(1, 0, 0))) && blockPos.offset(1, 0, 0) != PacketMine.blockData?.blockPos
        ) return BlockPosWithFacing(blockPos.offset(1, 0, 0), Direction.WEST) else if (world.getBlockState(
                blockPos.offset(0, 0, 1)
            ).isSolid && boxCheck(AABB(blockPos.offset(0, 0, 1))) && blockPos.offset(0, 0, 1) != PacketMine.blockData?.blockPos
        ) return BlockPosWithFacing(blockPos.offset(0, 0, 1), Direction.NORTH) else if (world.getBlockState(
                blockPos.offset(0, 0, -1)
            ).isSolid && boxCheck(AABB(blockPos.offset(0, 0, -1))) && blockPos.offset(
                0,
                0,
                -1
            ) != PacketMine.blockData?.blockPos
        ) return BlockPosWithFacing(blockPos.offset(0, 0, -1), Direction.SOUTH)
        return null
    }

    fun SafeClientEvent.canBreak(pos: BlockPos, air: Boolean): Boolean {
        val blockState = world.getBlockState(pos) ?: return false
        val blackListBlocks = arrayOf(
            Blocks.AIR,
            Blocks.BEDROCK,
            Blocks.END_PORTAL_FRAME,
            Blocks.END_PORTAL,
            Blocks.WATER,
            Blocks.WATER_CAULDRON,
            Blocks.LAVA,
            Blocks.LAVA_CAULDRON,
            Blocks.FIRE
        )
        return when (blockState.block) {
            Blocks.AIR -> air
            is FireBlock -> false
            else -> blockState.getDestroySpeed(world, pos) != -1.0f && !blackListBlocks.contains(blockState.block)
        }
    }

    fun SafeClientEvent.canSee(x: Double, y: Double, z: Double): Boolean {
        return runCatching {
            val playerPos = player.position().add(0.0, player.eyeHeight.toDouble(), 0.0)
            val entityPos = Vec3(x, y, z)

            val canSeeFeet = world.clip(
                ClipContext(
                    playerPos, entityPos, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player
                )
            ).type === HitResult.Type.MISS

            val canSeeEyes = world.clip(
                ClipContext(
                    playerPos,
                    entityPos,
                    ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE,
                    player
                )
            ).type === HitResult.Type.MISS

            canSeeFeet || canSeeEyes
        }.getOrDefault(false)
    }

    fun SafeClientEvent.canSeeEntity(entity: Entity): Boolean {
        return runCatching {
            val playerPos = player.position().add(0.0, player.eyeHeight.toDouble(), 0.0)
            val entityPos = entity.position().add(0.0, entity.eyeHeight.toDouble(), 0.0)

            val canSeeFeet = world.clip(
                ClipContext(
                    playerPos, entityPos, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player
                )
            ).type === HitResult.Type.MISS

            val canSeeEyes = world.clip(
                ClipContext(
                    playerPos,
                    entityPos,
                    ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE,
                    player
                )
            ).type === HitResult.Type.MISS

            canSeeFeet || canSeeEyes
        }.getOrDefault(false)
    }

    fun SafeClientEvent.findDirection(blockPos: BlockPos): Direction? {
        for (direction in Direction.entries) {
            if (isStrictDirection(blockPos, direction)) return direction
        }
        return null
    }

    fun SafeClientEvent.isStrictDirection(pos: BlockPos, side: Direction): Boolean =
        checkStrictDirection(pos, side)

    data class BlockPosWithFacing(val position: BlockPos, val facing: Direction)

    class EasyBlock(var blockPos: BlockPos, var face: Direction)

    class AnchorBlock(var blockPos: BlockPos, var face: Direction, var clickFace: Direction)
}
