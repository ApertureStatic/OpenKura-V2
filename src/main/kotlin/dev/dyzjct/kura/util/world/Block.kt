package dev.dyzjct.kura.util.world

import dev.dyzjct.kura.util.interfaces.MinecraftWrapper
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap
import net.minecraft.world.level.block.AbstractCandleBlock
import net.minecraft.world.level.block.AbstractCauldronBlock
import net.minecraft.world.level.block.DiodeBlock
import net.minecraft.world.level.block.AnvilBlock
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.ButtonBlock
import net.minecraft.world.level.block.CakeBlock
import net.minecraft.world.level.block.CartographyTableBlock
import net.minecraft.world.level.block.CaveVines
import net.minecraft.world.level.block.ComposterBlock
import net.minecraft.world.level.block.CraftingTableBlock
import net.minecraft.world.level.block.DoorBlock
import net.minecraft.world.level.block.DragonEggBlock
import net.minecraft.world.level.block.FenceBlock
import net.minecraft.world.level.block.FenceGateBlock
import net.minecraft.world.level.block.FlowerPotBlock
import net.minecraft.world.level.block.GrindstoneBlock
import net.minecraft.world.level.block.LeverBlock
import net.minecraft.world.level.block.LightBlock
import net.minecraft.world.level.block.LoomBlock
import net.minecraft.world.level.block.NoteBlock
import net.minecraft.world.level.block.RedstoneWireBlock
import net.minecraft.world.level.block.RespawnAnchorBlock
import net.minecraft.world.level.block.StonecutterBlock
import net.minecraft.world.level.block.SweetBerryBushBlock
import net.minecraft.world.level.block.TntBlock
import net.minecraft.world.level.block.TrapDoorBlock
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.world.entity.player.Player
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.world.level.Level
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack

fun BlockState.isOf(expected: Block): Boolean = block === expected

fun ItemStack.isOf(expected: Item): Boolean = item === expected

val shulkerList: Set<Block> = (Blocks.DYED_SHULKER_BOX.asList() + Blocks.SHULKER_BOX).toSet()

val blockBlacklist: Set<Block> = hashSetOf(
    Blocks.ENDER_CHEST,
    Blocks.CHEST,
    Blocks.TRAPPED_CHEST,
    Blocks.BARREL,
    Blocks.FURNACE,
    Blocks.BLAST_FURNACE,
    Blocks.SMOKER,
    Blocks.CRAFTING_TABLE,
    Blocks.CARTOGRAPHY_TABLE,
    Blocks.FLETCHING_TABLE,
    Blocks.SMITHING_TABLE,
    Blocks.LOOM,
    Blocks.GRINDSTONE,
    Blocks.STONECUTTER,
    Blocks.ANVIL,
    Blocks.CHIPPED_ANVIL,
    Blocks.DAMAGED_ANVIL,
    Blocks.BREWING_STAND,
    Blocks.HOPPER,
    Blocks.DROPPER,
    Blocks.DISPENSER,
    Blocks.CRAFTER,
    Blocks.BEACON,
    Blocks.ENCHANTING_TABLE,
    Blocks.LECTERN,
    Blocks.RESPAWN_ANCHOR
).apply {
    addAll(shulkerList)
}

private val hashMap = Object2IntOpenHashMap<Block>().apply { defaultReturnValue(-1) }

inline val Block.isInteractable: Boolean
    get() = this is EntityBlock ||
        this is CraftingTableBlock ||
        this is AnvilBlock ||
        this is CartographyTableBlock ||
        this is GrindstoneBlock ||
        this is LoomBlock ||
        this is StonecutterBlock ||
        this is DoorBlock ||
        this is TrapDoorBlock ||
        this is FenceGateBlock ||
        this is ButtonBlock ||
        this is LeverBlock ||
        this is DiodeBlock ||
        this is NoteBlock ||
        this is RespawnAnchorBlock ||
        this is DragonEggBlock ||
        this is CakeBlock ||
        this is AbstractCandleBlock ||
        this is AbstractCauldronBlock ||
        this is ComposterBlock ||
        this is FlowerPotBlock ||
        this is SweetBerryBushBlock ||
        this is CaveVines ||
        this is FenceBlock ||
        this is TntBlock ||
        this is RedstoneWireBlock ||
        this is LightBlock ||
        blockBlacklist.contains(this)

inline val BlockState.isInteractable: Boolean
    get() = this.block.isInteractable

inline val BlockState.isBlacklisted: Boolean
    get() = this.block.isInteractable

inline val BlockState.isLiquidBlock: Boolean
    get() = liquid()

inline val BlockState.isWater: Boolean
    get() = this.block == Blocks.WATER

inline val BlockState.isFullBox: Boolean
    get() = MinecraftWrapper.world?.let {
        val shape = getCollisionShape(it, BlockPos.ZERO)
        !shape.isEmpty && shape.bounds() == AABB(BlockPos.ZERO)
    } ?: false

inline fun Level.getBlockState(x: Int, y: Int, z: Int): BlockState {
    return if (isOutsideBuildHeight(y)) {
        Blocks.AIR.defaultBlockState()
    } else {
        val chunk = getChunk(x shr 4, z shr 4)
        return if (chunk.isEmpty) Blocks.AIR.defaultBlockState() else chunk.getBlockState(BlockPos(x, y, z))
    }
}

inline fun Level.isAir(x: Int, y: Int, z: Int): Boolean {
    return getBlockState(x, y, z).block == Blocks.AIR
}

inline fun Level.isAir(pos: BlockPos): Boolean {
    return getBlockState(pos).block == Blocks.AIR
}

inline fun Level.getBlock(pos: BlockPos): Block =
    this.getBlockState(pos).block

fun BlockPos.aroundBlock(radius: Int): List<BlockPos> {
    val result = mutableListOf<BlockPos>()
    for (x in -radius..radius) for (y in -radius..radius) for (z in -radius..radius) {
        result.add(this.offset(x, y, z))
    }
    return result
}

inline fun ClientLevel.getSelectedBox(pos: BlockPos): AABB =
    this.getBlockState(pos).getShape(this, pos).bounds()

inline fun ClientLevel.getCollisionBox(pos: BlockPos): AABB =
    this.getBlockState(pos).getCollisionShape(this, pos).bounds()

inline val BlockState.isReplaceable: Boolean
    get() = canBeReplaced()

inline fun Level.notBlockExpandY(entityPlayer: Player, blockType: Block, expandY: Int): Boolean {
    return getBlockState(entityPlayer.blockPosition().above(expandY)).block != blockType
}

inline fun Level.notBlock(entityPlayer: Player, blockType: Block): Boolean {
    return getBlockState(entityPlayer.blockPosition()).block != blockType
}

inline fun Level.notBlock(pos: BlockPos, blockType: Block): Boolean {
    return getBlockState(pos).block != blockType
}
