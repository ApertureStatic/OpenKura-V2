package dev.dyzjct.kura.module.modules.misc

import dev.dyzjct.kura.util.math.toVec3dCenter
import dev.dyzjct.kura.util.world.placeBlock
import dev.dyzjct.kura.util.concurrent.runSafe
import dev.dyzjct.kura.util.graphics.ESPRenderer
import dev.dyzjct.kura.util.inventory.slot.firstBlock
import dev.dyzjct.kura.util.inventory.slot.hotbarSlots
import dev.dyzjct.kura.util.math.distanceSqToCenter
import dev.dyzjct.kura.util.player.updateController
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.event.eventbus.StageType
import dev.dyzjct.kura.event.eventbus.safeConcurrentListener
import dev.dyzjct.kura.event.eventbus.safeParallelListener
import dev.dyzjct.kura.event.events.RunGameLoopEvent
import dev.dyzjct.kura.event.events.TickEvent
import dev.dyzjct.kura.manager.HotbarManager.spoofHotbar
import dev.dyzjct.kura.manager.SphereCalculatorManager
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.util.delegate.CachedValueN
import dev.dyzjct.kura.util.time.TimerUtils
import dev.dyzjct.kura.util.animation.Easing
import dev.dyzjct.kura.util.extension.sq
import dev.dyzjct.kura.util.world.BlockUtil.getNeighbor
import net.minecraft.world.level.block.Blocks
import net.minecraft.client.gui.screens.inventory.CraftingScreen
import net.minecraft.client.gui.screens.inventory.InventoryScreen
import net.minecraft.world.item.DyeColor
import net.minecraft.world.entity.player.StackedItemContents
import net.minecraft.world.inventory.CraftingMenu
import net.minecraft.world.item.crafting.display.SlotDisplayContext
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.network.protocol.game.ServerboundRecipeBookChangeSettingsPacket
import net.minecraft.world.inventory.RecipeBookType
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.world.InteractionHand
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import java.awt.Color
import java.util.concurrent.CopyOnWriteArrayList
import java.util.stream.Collectors

object AutoCraftBed : Module(name = "AutoCraftBed", category = Category.MISC) {
    private val craftDelay = isetting("CraftDelay", 5, 0, 1000)
    private var autoBedPVP = bsetting("AutoBedPVP", true)
    private var prioReady = bsetting("PrioReady", true)
    private var airPlace = bsetting("AirPlace", false)
    var placeRange = dsetting("PlaceRange", 3.5, 1.0, 6.0)
    private val manualCraft = bsetting("ManualCraft", false)
    private var color = csetting("BaseColor", Color(113, 67, 231, 120))
    private var lineColor = csetting("LineColor", Color(123, 234, 132))
    private var craftTask = CopyOnWriteArrayList<BlockPos>()
    private var craftNeeded = false
    private var placePos: BlockPos? = null
    private var craftTimer = TimerUtils()

    private val bedList = DyeColor.entries.map(Items.BED::pick).toSet()

    private val rawPosList = CachedValueN(50L) {
        runSafe {
            getPlaceablePos()
        } ?: emptyList()
    }

    override fun getHudInfo(): String {
        return placePos?.let { "Not Null" } ?: "Null"
    }

    private fun SafeClientEvent.getPlaceablePos(): List<BlockPos> {
        val positions = CopyOnWriteArrayList<BlockPos>()
        positions.addAll(
            SphereCalculatorManager.sphereList.stream()
                .filter { world.isInWorldBounds(it.above()) && world.worldBorder.isWithinBounds(it.above()) }
                .filter { player.distanceSqToCenter(it.above()) <= placeRange.value.sq }
                .filter { world.isEmptyBlock(it.above()) || world.getBlockState(it.above()).block == Blocks.CRAFTING_TABLE }.filter {
                    if (world.getBlockState(it.above()).block != Blocks.CRAFTING_TABLE) {
                        if (airPlace.value) true else getNeighbor(it.above()) != null
                    } else true
                }.sorted(Comparator.comparingInt { getSafeFactor(it.above()) }).collect(Collectors.toList())
        )
        return positions
    }

    private fun SafeClientEvent.getSafeFactor(blockPos: BlockPos): Int {
        if (world.getBlockState(blockPos).block == Blocks.CRAFTING_TABLE && prioReady.value && player.distanceSqToCenter(
                blockPos
            ) <= placeRange.value.sq
        ) {
            return 1145141919
        }
        var factor = 0
        for (facing in Direction.values()) {
            if (world.isEmptyBlock(blockPos.relative(facing))) continue
            factor++
        }
        return factor
    }

    init {
        safeParallelListener<TickEvent.Post> {
            rawPosList.updateForce()
        }

        safeConcurrentListener<RunGameLoopEvent.Tick> {
            val targetBlocks = rawPosList.get()
            if (targetBlocks.isEmpty()) return@safeConcurrentListener
            if (craftNeeded && autoBedPVP.value) {
                for (pos in targetBlocks) {
                    if (world.getBlockState(pos.above()).block == Blocks.CRAFTING_TABLE && !prioReady.value) continue
                    if (placePos != null && world.getBlockState(pos.above()).block != Blocks.CRAFTING_TABLE) break
                    placePos = pos.above()
                    break
                }
            } else {
                placePos = null
            }
        }

        onLoop {
            if (autoBedPVP.value) {
                if (craftNeeded && mc.gui.screen() !is CraftingScreen) {
                    placePos?.let { pos ->
                        if (world.getBlockState(pos).block != Blocks.CRAFTING_TABLE && player.distanceSqToCenter(pos) <= placeRange.value.sq) {
                            player.hotbarSlots.firstBlock(Blocks.CRAFTING_TABLE)?.let { slot ->
                                var placed = false
                                spoofHotbar(slot) {
                                    placed = placeBlock(pos, airPlace = true, range = placeRange.value.toDouble())
                                }
                                if (placed && !craftTask.contains(pos)) {
                                    craftTask.add(pos)
                                }
                            } ?: {
                                placePos = null
                            }
                        }
                    }
                }
            }
        }

        onMotion { event ->
            craftNeeded = !player.inventory.nonEquipmentItems.any { it.item in bedList }
            var smart = 0
            for (slot in 0..36) {
                if (player.inventory.getItem(slot) == ItemStack.EMPTY) {
                    smart++
                }
            }
            if (autoBedPVP.value) {
                placePos?.let { pos ->
                    for (slot in 0..36) {
                        if (mc.gui.screen() is CraftingScreen) break
                        if (world.getBlockState(pos).block == Blocks.CRAFTING_TABLE && prioReady.value) {
                            playerController.useItemOn(
                                player, InteractionHand.MAIN_HAND, BlockHitResult(
                                    pos.toVec3dCenter(), Direction.UP, pos, false
                                )
                            )
                            connection.send(
                                ServerboundRecipeBookChangeSettingsPacket(
                                    RecipeBookType.CRAFTING, true, false
                                )
                            )
                            placePos = null
                            break
                        }
                    }
                }
                if (craftTask.isNotEmpty()) {
                    craftTask.forEach { pos ->
                        if (mc.gui.screen() !is CraftingScreen && player.distanceSqToCenter(pos) <= placeRange.value.sq) {
                            playerController.useItemOn(
                                player, InteractionHand.MAIN_HAND, BlockHitResult(
                                    pos.toVec3dCenter(), Direction.UP, pos, false
                                )
                            )
                            connection.send(
                                ServerboundRecipeBookChangeSettingsPacket(
                                    RecipeBookType.CRAFTING, true, false
                                )
                            )
                            placePos = null
                            craftTask.clear()
                        } else {
                            craftTask.clear()
                        }
                    }
                }
            }
            if (event.stageType == StageType.END) {
                val menu = player.containerMenu as? CraftingMenu ?: return@onMotion
                if (mc.gui.screen() !is CraftingScreen) return@onMotion
                val result = menu.getSlot(0).item
                if (!manualCraft.value && result.item in bedList) {
                    playerController.handleContainerInput(menu.containerId, 0, 0, ContainerInput.QUICK_MOVE, player)
                    smart--
                } else if (result.isEmpty && smart <= 0) {
                    player.closeContainer()
                } else if (result.isEmpty && craftTimer.tickAndReset(craftDelay.value)) {
                    val contents = StackedItemContents()
                    player.inventory.fillStackedContents(contents)
                    menu.fillCraftSlotsStackedContents(contents)
                    val context = SlotDisplayContext.fromLevel(world)
                    val recipe = player.recipeBook.collections.asSequence().flatMap { it.recipes.asSequence() }
                        .firstOrNull { it.canCraft(contents) && it.resultItems(context).any { stack -> stack.item in bedList } }
                        ?: return@onMotion
                    playerController.handlePlaceRecipe(menu.containerId, recipe.id(), false)
                }
            }
        }

        onRender3D { event ->
            val scale = if (placePos != null) {
                Easing.OUT_CUBIC.inc(Easing.toDelta(System.currentTimeMillis(), 300))
            } else {
                Easing.IN_CUBIC.dec(Easing.toDelta(System.currentTimeMillis(), 300))
            }
            placePos?.let { pos ->
                val esp = ESPRenderer()
                esp.aFilled = (color.value.alpha * scale).toInt()
                esp.aOutline = (lineColor.value.alpha * scale).toInt()
                esp.add(pos, color.value, lineColor.value)
                esp.render(event.matrices, false)
            }
        }
    }
}
