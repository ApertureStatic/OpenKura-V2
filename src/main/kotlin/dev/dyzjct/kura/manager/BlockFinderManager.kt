package dev.dyzjct.kura.manager

import dev.dyzjct.kura.util.concurrent.defaultScope
import dev.dyzjct.kura.util.math.distanceSqToCenter
import dev.dyzjct.kura.event.eventbus.AlwaysListening
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.event.eventbus.safeBackGroundTaskListener
import dev.dyzjct.kura.event.events.TickEvent
import dev.dyzjct.kura.module.modules.render.ChestESP
import dev.dyzjct.kura.module.modules.render.PortalESP
import dev.dyzjct.kura.module.modules.render.Xray
import dev.dyzjct.kura.util.time.TickTimer
import dev.dyzjct.kura.util.time.TimerUtils
import dev.dyzjct.kura.util.extension.sendSequencedPacket
import dev.dyzjct.kura.util.extension.sq
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.EndPortalBlock
import net.minecraft.world.level.block.NetherPortalBlock
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket
import net.minecraft.world.InteractionHand
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.max

object BlockFinderManager : AlwaysListening {
    val portalBlockList = CopyOnWriteArrayList<BlockPos>()
    val oreBlockList = CopyOnWriteArrayList<BlockPos>()
    val espBlockList = CopyOnWriteArrayList<BlockPos>()

    private val clickTimer = TimerUtils()
    private val oreBlocks = mutableListOf<Block>(
        Blocks.COAL_ORE,
        Blocks.DEEPSLATE_COAL_ORE,
        Blocks.IRON_ORE,
        Blocks.DEEPSLATE_IRON_ORE,
        Blocks.GOLD_ORE,
        Blocks.DEEPSLATE_GOLD_ORE,
        Blocks.LAPIS_ORE,
        Blocks.DEEPSLATE_LAPIS_ORE,
        Blocks.REDSTONE_ORE,
        Blocks.DEEPSLATE_REDSTONE_ORE,
        Blocks.DIAMOND_ORE,
        Blocks.DEEPSLATE_DIAMOND_ORE,
        Blocks.EMERALD_ORE,
        Blocks.DEEPSLATE_EMERALD_ORE,
        Blocks.NETHER_GOLD_ORE,
        Blocks.NETHER_QUARTZ_ORE,
        Blocks.ANCIENT_DEBRIS,
    )
    private val espBlocks = mutableListOf<Block>(
        Blocks.CHEST,
        Blocks.SHULKER_BOX,
    ) + Blocks.DYED_SHULKER_BOX.asList()


    fun onInit() {
        safeBackGroundTaskListener<TickEvent.Pre>(true) {
            if (PortalESP.isDisabled && Xray.isDisabled && ChestESP.isDisabled) return@safeBackGroundTaskListener
            val range = max(
                max(
                    if (PortalESP.isEnabled) PortalESP.distance else 0,
                    if (ChestESP.isEnabled) ChestESP.distance else 0
                ), if (Xray.isEnabled) Xray.distance else 0
            )
            defaultScope.launch { findBlocks(range, PortalESP.isEnabled, Xray.isEnabled, ChestESP.isEnabled) }
            portalBlockList.removeIf { it == null || player.distanceSqToCenter(it) > range.sq || world.isEmptyBlock(it) }
            espBlockList.removeIf { it == null || player.distanceSqToCenter(it) > range.sq || world.isEmptyBlock(it) }
            oreBlockList.removeIf { it == null || player.distanceSqToCenter(it) > range.sq || world.isEmptyBlock(it) }
        }
    }

    private suspend fun SafeClientEvent.findBlocks(
        distance: Int,
        portalMode: Boolean,
        xrayMode: Boolean,
        esp: Boolean
    ) =
        coroutineScope {
            launch {
                for (x in player.x.toInt() - distance..player.x.toInt() + distance) {
                    for (z in player.z.toInt() - distance..player.z.toInt() + distance) {
                        for (y in player.y.toInt() - distance..player.y.toInt() + distance) {
                            if (y !in -64..320) continue
                            val pos = BlockPos(x, y, z)
                            if (player.distanceSqToCenter(pos) > distance.sq) continue
                            if (world.isEmptyBlock(pos)) continue
                            if (xrayMode && Xray.wmBypass.value) {
                                if (clickTimer.tickAndReset(Xray.clickDelay)) {
                                    sendSequencedPacket(world) { sequence ->
                                        ServerboundPlayerActionPacket(
                                            ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK,
                                            pos,
                                            Direction.UP,
                                            sequence
                                        )
                                    }
                                    sendSequencedPacket(world) { sequence ->
                                        ServerboundPlayerActionPacket(
                                            ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK,
                                            pos,
                                            Direction.UP,
                                            sequence
                                        )
                                    }
                                    sendSequencedPacket(world) { sequence ->
                                        ServerboundPlayerActionPacket(
                                            ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK,
                                            pos,
                                            Direction.UP,
                                            sequence
                                        )
                                    }
                                    player.swing(InteractionHand.MAIN_HAND, player.mainHandItem.interactAnimation, false)
                                }
                            }
                            if (world.isEmptyBlock(pos)) continue
                            if (esp && ChestESP.wmBypass.value) {
                                if (clickTimer.tickAndReset(ChestESP.clickDelay)) {
                                    sendSequencedPacket(world) { sequence ->
                                        ServerboundPlayerActionPacket(
                                            ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK,
                                            pos,
                                            Direction.UP,
                                            sequence
                                        )
                                    }
                                    sendSequencedPacket(world) { sequence ->
                                        ServerboundPlayerActionPacket(
                                            ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK,
                                            pos,
                                            Direction.UP,
                                            sequence
                                        )
                                    }
                                    sendSequencedPacket(world) { sequence ->
                                        ServerboundPlayerActionPacket(
                                            ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK,
                                            pos,
                                            Direction.UP,
                                            sequence
                                        )
                                    }
                                    player.swing(InteractionHand.MAIN_HAND, player.mainHandItem.interactAnimation, false)
                                }
                            }
                            val blockState = world.getBlockState(pos) ?: continue
                            val block = blockState.block ?: continue
                            if ((portalMode && portalBlockList.contains(pos)) || (xrayMode && oreBlockList.contains(pos)) || (esp && espBlockList.contains(
                                    pos
                                ))
                            ) continue
                            when (block) {
                                is NetherPortalBlock -> if (portalMode) portalBlockList.add(pos)
                                is EndPortalBlock -> if (portalMode) portalBlockList.add(pos)
                                in oreBlocks -> if (xrayMode) oreBlockList.add(pos)
                                in espBlocks -> if (esp) espBlockList.add(pos)
                            }
                        }
                    }
                }
            }
        }
}
