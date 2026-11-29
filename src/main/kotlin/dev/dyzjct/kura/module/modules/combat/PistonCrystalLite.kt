package dev.dyzjct.kura.module.modules.combat

import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.event.events.TickEvent
import dev.dyzjct.kura.manager.CombatManager
import dev.dyzjct.kura.manager.HotbarManager
import dev.dyzjct.kura.manager.HotbarManager.spoofHotbarWithSetting
import dev.dyzjct.kura.manager.RotationManager
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.module.modules.client.CombatSystem
import dev.dyzjct.kura.module.modules.client.CombatSystem.swing
import dev.dyzjct.kura.module.modules.player.PacketMine
import dev.dyzjct.kura.module.modules.player.PacketMine.hookPos
import dev.dyzjct.kura.system.render.graphic.Render3DEngine
import dev.dyzjct.kura.util.combat.CalcContext
import dev.dyzjct.kura.util.combat.getTarget
import dev.dyzjct.kura.util.combat.isValidCombatTarget
import dev.dyzjct.kura.util.entity.EntityUtils
import dev.dyzjct.kura.util.extension.sendSequencedPacket
import dev.dyzjct.kura.util.math.toVec3dCenter
import dev.dyzjct.kura.util.player.updateController
import dev.dyzjct.kura.util.world.getHitVec
import dev.dyzjct.kura.util.world.getMiningSide
import dev.dyzjct.kura.util.world.getPlacementHit
import dev.dyzjct.kura.util.world.getVisibleSides
import dev.dyzjct.kura.util.world.isOf
import dev.dyzjct.kura.util.world.placeBlock
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.entity.boss.enderdragon.EndCrystal
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.Items
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.SignalGetter
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.RedstoneTorchBlock
import net.minecraft.world.level.block.RedstoneWallTorchBlock
import net.minecraft.world.level.block.SupportType
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.piston.PistonBaseBlock
import net.minecraft.world.level.block.piston.PistonHeadBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.material.FluidState
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape
import java.awt.Color
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min

object PistonCrystalLite : Module(
    name = "PistonCrystalLite",
    description = "Pushes an end crystal into the target with a piston.",
    category = Category.COMBAT
) {
    private val pause by msetting("Pause", PauseMode.Eating)
    private val strictDirection by bsetting("StrictDirection", false)
    private val airPlace by bsetting("AirPlace", false)
    private val usePacketMine by bsetting("PacketMine", true)
    private val targetRange by dsetting("TargetRange", 8.0, 1.0, 12.0, 0.1)
    private val placeRange by dsetting("PlaceRange", 5.5, 1.0, 8.0, 0.1)
    private val crystalRange by dsetting("CrystalRange", 6.0, 1.0, 8.0, 0.1)
    private val breakRange by dsetting("BreakRange", 5.5, 1.0, 8.0, 0.1)
    private val breakDelay by isetting("BreakDelay", 1, 0, 10)
    private val minDamage by fsetting("MinDamage", 6.0f, 0.0f, 36.0f, 0.5f)
    private val maxSelfDamage by fsetting("MaxSelfDamage", 12.0f, 0.0f, 36.0f, 0.5f)
    private val antiSuicide by bsetting("AntiSuicide", true)
    private val groundOnly by bsetting("GroundOnly", false)

    private var sessionWorld: ClientLevel? = null
    private var target: Player? = null
    private var cycle: CycleState? = null
    private var tick = 0
    private var nextCalcTick = 0
    private val failed = HashMap<BlockPos, Int>()
    var status: String = "Idle"
        private set

    init {
        safeEventListener<TickEvent.Post> {
            if (!isEnabled) return@safeEventListener
            if (sessionWorld !== world) {
                reset()
                sessionWorld = world
            }
            tick++
            failed.entries.removeIf { it.value <= tick }
            if (!player.isAlive || player.isSpectator) {
                clearCycle()
                return@safeEventListener
            }
            val paused = isPaused()
            cycle?.let {
                process(it, paused)
                return@safeEventListener
            }
            if (paused) {
                status = "Paused"
                return@safeEventListener
            }
            if (CombatManager.holePush != null || tick < nextCalcTick) return@safeEventListener
            nextCalcTick = tick + 4
            status = "No target"
            target = getTarget(targetRange)
            val enemy = target ?: return@safeEventListener
            if (!isValidCombatTarget(enemy, targetRange * targetRange)) {
                target = null
                status = "No target"
                return@safeEventListener
            }
            status = "No setup"
            val best = findBest(enemy) ?: return@safeEventListener
            if (best.damage < requiredDamage(enemy)) {
                status = "Low damage"
                return@safeEventListener
            }
            val activeCycle = CycleState(best, tick)
            cycle = activeCycle
            if (best.resetPower) startCleanup(activeCycle) else build(activeCycle)
        }

        onRender3D {
            val activeCycle = cycle ?: return@onRender3D
            val candidate = activeCycle.candidate
            Render3DEngine.drawBoxOutline(AABB(candidate.piston), Color(255, 190, 80, 140), 1.5f)
            Render3DEngine.drawBoxOutline(AABB(candidate.redstone), Color(255, 70, 70, 140), 1.5f)
            Render3DEngine.drawBoxOutline(AABB(candidate.crystal.below()), Color(255, 255, 255, 110), 1.2f)
        }
    }

    override fun onEnable() = reset()

    override fun onDisable() = reset()

    override fun getHudInfo(): String = cycle?.let { "%.1f".format(it.candidate.damage) } ?: status

    private fun reset() {
        clearCycle()
        sessionWorld = null
        tick = 0
        nextCalcTick = 0
        failed.clear()
        status = "Idle"
    }

    private fun clearCycle() {
        cycle = null
        target = null
        nextCalcTick = tick + 1
    }

    private fun finishCycle(reason: String, failedPlan: Boolean = false) {
        if (failedPlan) cycle?.let { failed[it.candidate.piston] = tick + 20 }
        clearCycle()
        status = reason
    }

    private fun SafeClientEvent.isPaused(): Boolean {
        if (groundOnly && !player.onGround()) return true
        return when (pause) {
            PauseMode.None -> false
            PauseMode.Eating -> player.isUsingItem
            PauseMode.Moving -> EntityUtils.isMoving()
            PauseMode.All -> player.isUsingItem || EntityUtils.isMoving()
            else -> false
        }
    }

    private fun requiredDamage(enemy: Player): Float =
        min(minDamage, enemy.health + enemy.absorptionAmount)

    private fun SafeClientEvent.safeDamage(damage: Float): Boolean =
        damage <= maxSelfDamage && (!antiSuicide || damage + 1.0f < player.health + player.absorptionAmount)

    private fun SafeClientEvent.retryDelay(): Int =
        ((connection.getPlayerInfo(player.uuid)?.latency ?: 0) / 50 + 4).coerceIn(6, 30)

    private fun SafeClientEvent.canInteractNow(): Boolean =
        !(CombatSystem.eating && player.isUsingItem) && !(PacketMine.isEnabled && PacketMine.onDoubleBreak)

    private fun SafeClientEvent.pistonItem(): Item? = when {
        spoofHotbarWithSetting(Items.PISTON, true) {} -> Items.PISTON
        spoofHotbarWithSetting(Items.STICKY_PISTON, true) {} -> Items.STICKY_PISTON
        else -> null
    }

    private fun powerItems(): List<Item> = listOf(Items.REDSTONE_BLOCK, Items.REDSTONE_TORCH)

    private fun isPower(state: BlockState): Boolean =
        state.isOf(Blocks.REDSTONE_BLOCK) || state.block is RedstoneTorchBlock

    private fun powerPositions(piston: BlockPos, facing: Direction): Set<BlockPos> = buildSet {
        for (side in Direction.entries) {
            if (side != facing) add(piston.relative(side))
        }
    }

    private fun pistonPowered(view: SignalGetter, piston: BlockPos, facing: Direction): Boolean {
        for (side in Direction.entries) {
            if (side != facing && view.hasSignal(piston.relative(side), side)) return true
        }
        if (view.hasSignal(piston, Direction.DOWN)) return true
        for (side in Direction.entries) {
            if (side != Direction.DOWN && view.hasSignal(piston.above().relative(side), side)) return true
        }
        return false
    }

    private fun stablePower(view: SignalGetter, pos: BlockPos, state: BlockState): Boolean {
        if (state.block !is RedstoneTorchBlock) return true
        if (!state.getValue(RedstoneTorchBlock.LIT) || !view.getFluidState(pos).isEmpty) return false
        val side = torchSide(state)
        val mount = pos.relative(side)
        val support = view.getBlockState(mount)
        val supported = !support.canBeReplaced() && if (side == Direction.DOWN) {
            support.isFaceSturdy(view, mount, Direction.UP, SupportType.CENTER)
        } else {
            support.isFaceSturdy(view, mount, side.opposite)
        }
        return supported && !view.hasSignal(mount, side)
    }

    private fun SafeClientEvent.canReuseTorch(piston: BlockPos, pos: BlockPos, state: BlockState): Boolean {
        return pos == piston.below() && state.block is RedstoneTorchBlock
            && world.getBlockState(piston).block !is PistonBaseBlock && stablePower(world, pos, state)
    }

    private fun SafeClientEvent.canPower(
        piston: BlockPos,
        facing: Direction,
        pos: BlockPos,
        state: BlockState
    ): Boolean {
        if (state.block is RedstoneTorchBlock && !world.getFluidState(pos).isEmpty) return false
        val base = world.getBlockState(piston).takeIf { it.block is PistonBaseBlock } ?: Blocks.PISTON.defaultBlockState()
        val before = mapOf(
            piston to base.setValue(PistonBaseBlock.FACING, facing).setValue(PistonBaseBlock.EXTENDED, false),
            piston.relative(facing) to Blocks.AIR.defaultBlockState(),
            pos to state
        )
        val view = PowerView(world, before)
        if (!stablePower(view, pos, state) || !pistonPowered(view, piston, facing)) return false
        if (pistonPowered(PowerView(world, before + (pos to Blocks.AIR.defaultBlockState())), piston, facing)) return false
        val after = before + mapOf(
            piston to before.getValue(piston).setValue(PistonBaseBlock.EXTENDED, true),
            piston.relative(facing) to Blocks.PISTON_HEAD.defaultBlockState().setValue(PistonHeadBlock.FACING, facing)
        )
        val extended = PowerView(world, after)
        return stablePower(extended, pos, state) && pistonPowered(extended, piston, facing)
    }

    private fun SafeClientEvent.pistonHit(piston: BlockPos): BlockHitResult? =
        getPlacementHit(piston, airPlace = airPlace, range = placeRange, strictDirection = strictDirection)

    private fun SafeClientEvent.powerHit(pos: BlockPos, state: BlockState, piston: BlockPos): BlockHitResult? {
        if (state.block is RedstoneTorchBlock) {
            val side = torchSide(state)
            val mount = pos.relative(side)
            val face = side.opposite
            if (strictDirection && face !in getVisibleSides(mount, true)) return null
            val hit = BlockHitResult(getHitVec(mount, face), face, mount, false)
            return hit.takeIf { inPlaceRange(it.location) }
        }
        return getPlacementHit(
            pos,
            airPlace = airPlace,
            range = placeRange,
            strictDirection = strictDirection,
            supports = setOf(piston)
        )
    }

    private fun SafeClientEvent.findBest(enemy: Player): Candidate? {
        if (!isValidCombatTarget(enemy)) return null
        val targetContext = CalcContext(this, enemy, enemy.position())
        val selfContext = CalcContext(this, player, player.position())
        val crystals = world.entitiesForRendering().filterIsInstance<EndCrystal>().filter { it.isAlive && !it.isRemoved }
        val targetDamageCache = HashMap<Vec3, Float>()
        val selfDamageCache = HashMap<Vec3, Float>()
        val hasPiston = pistonItem() != null
        val powerInventory = powerItems().associateWith { spoofHotbarWithSetting(it, true) {} }
        val hasCrystal = player.offhandItem.isOf(Items.END_CRYSTAL) || spoofHotbarWithSetting(Items.END_CRYSTAL, true) {}
        val damageThreshold = requiredDamage(enemy)
        val radius = ceil(crystalRange).toInt()
        val points = LinkedHashMap<BlockPos, Vec3>()

        for (pos in BlockPos.betweenClosed(
            enemy.blockPosition().offset(-radius, -radius, -radius),
            enemy.blockPosition().offset(radius, radius, radius)
        )) {
            val base = world.getBlockState(pos.below()).block
            if (base == Blocks.OBSIDIAN || base == Blocks.BEDROCK) {
                points[pos.immutable()] = Vec3(pos.x + 0.5, pos.y.toDouble(), pos.z + 0.5)
            }
        }
        for (crystal in crystals) {
            if (crystal.position().distanceToSqr(enemy.position()) <= crystalRange * crystalRange) {
                points[BlockPos.containing(crystal.position())] = crystal.position()
            }
        }

        fun isBetter(candidate: Candidate, selected: Candidate): Boolean {
            val aUsable = candidate.damage >= damageThreshold
            val bUsable = selected.damage >= damageThreshold
            if (aUsable != bUsable) return aUsable
            if (candidate.damage != selected.damage) return candidate.damage > selected.damage
            if (candidate.reusePiston != selected.reusePiston) return candidate.reusePiston
            return candidate.distance < selected.distance
        }

        var best: Candidate? = null

        for ((crystalPos, origin) in points) {
            if (origin.distanceToSqr(enemy.position()) > crystalRange * crystalRange) continue
            val existing = crystals.firstOrNull { it.position().distanceToSqr(origin) <= 0.0625 }
            val originInPlaceRange = inPlaceRange(origin)
            if (existing == null && !originInPlaceRange) continue
            val base = world.getBlockState(crystalPos.below()).block
            val canPlaceFreshCrystal = originInPlaceRange && hasCrystal && (base == Blocks.OBSIDIAN || base == Blocks.BEDROCK)
            if (existing == null && !canPlaceFreshCrystal) continue
            val placementBox = AABB(crystalPos).expandTowards(0.0, 1.0, 0.0)
            val crystalOriginBox = crystalBox(origin)

            for (piston in BlockPos.betweenClosed(crystalPos.offset(-2, 0, -2), crystalPos.offset(2, 1, 2))) {
                val pistonPos = piston.immutable()
                if ((failed[pistonPos] ?: 0) > tick) continue
                if (placementBox.intersects(AABB(pistonPos))) continue
                val state = world.getBlockState(pistonPos)
                val pistonPlaced = state.block is PistonBaseBlock
                if (!pistonPlaced && (!hasPiston || !inPlaceRange(pistonPos.toVec3dCenter()))) continue
                val powered = world.hasNeighborSignal(pistonPos) || world.hasNeighborSignal(pistonPos.above())
                val extended = pistonPlaced && state.getValue(PistonBaseBlock.EXTENDED)
                if (!pistonPlaced && abs(player.x - pistonPos.x) < 2.0
                    && abs(player.z - pistonPos.z) < 2.0
                    && (player.eyeY - pistonPos.y > 2.0 || pistonPos.y > player.eyeY)
                ) continue

                for (facing in Direction.Plane.HORIZONTAL) {
                    if (pistonPlaced && state.getValue(PistonBaseBlock.FACING) != facing) continue
                    val head = pistonPos.relative(facing)
                    if (!AABB(head).intersects(crystalOriginBox)) continue
                    if (!pistonPlaced && !canBlock(pistonPos)) continue
                    if (!pistonPlaced && pistonHit(pistonPos) == null) continue
                    val headState = world.getBlockState(head)
                    if (!headState.canBeReplaced() && !(extended
                            && (headState.block is PistonHeadBlock || headState.isOf(Blocks.MOVING_PISTON))
                            && headState.getValue(PistonHeadBlock.FACING) == facing)
                    ) continue
                    if (existing == null && !canCrystal(crystalPos, head.takeIf { extended })) continue

                    for ((item, available) in powerInventory) for (redstonePos in powerPositions(pistonPos, facing)) {
                        val torch = item == Items.REDSTONE_TORCH
                        val oldPower = world.getBlockState(redstonePos)
                        val existingPower = if (torch) oldPower.block is RedstoneTorchBlock else oldPower.isOf(Blocks.REDSTONE_BLOCK)
                        val reuseTorch = torch && canReuseTorch(pistonPos, redstonePos, oldPower)
                        val resetPower = extended || existingPower && !reuseTorch || !torch && powered
                        if (resetPower && (!existingPower || !torch && (!usePacketMine || !PacketMine.isEnabled))) continue
                        if (!inPlaceRange(redstonePos.toVec3dCenter())) continue
                        if (!existingPower && (!available || !canBlock(redstonePos, allowCrystals = torch))) continue
                        if (!torch && crystalOriginBox.intersects(AABB(redstonePos))) continue
                        if (torch && !oldPower.fluidState.isEmpty) continue

                        val powerState = when {
                            !torch -> Blocks.REDSTONE_BLOCK.defaultBlockState()
                            existingPower -> oldPower.setValue(RedstoneTorchBlock.LIT, true)
                            else -> Blocks.REDSTONE_TORCH.defaultBlockState()
                        }
                        if (!existingPower) {
                            val hit = powerHit(redstonePos, powerState, pistonPos) ?: continue
                            if (!inPlaceRange(hit.location)) continue
                        }
                        if (torch && !canPower(pistonPos, facing, redstonePos, powerState)) continue

                        val moved = moveCrystal(origin, pistonPos, facing, redstonePos, powerState) ?: continue
                        if (player.eyePosition.distanceToSqr(moved) > breakRange * breakRange) continue
                        val damage = targetDamageCache.getOrPut(moved) { targetContext.calcDamageWithTerrain(moved) }
                        val selfDamage = selfDamageCache.getOrPut(moved) { selfContext.calcDamageWithTerrain(moved) }
                        if (!safeDamage(selfDamage)) continue

                        val distance = player.eyePosition.distanceToSqr(pistonPos.toVec3dCenter())
                        val candidate = Candidate(
                            pistonPos, facing, redstonePos, crystalPos, origin, moved,
                            damage, selfDamage, distance, resetPower, powerState, pistonPlaced
                        )
                        val selected = best
                        if (selected == null || isBetter(candidate, selected)) best = candidate
                    }
                }
            }
        }

        return best
    }

    private fun SafeClientEvent.placeItemStep(item: Item, hit: BlockHitResult, facing: Direction? = null): Boolean =
        synchronized(HotbarManager) {
            if (!spoofHotbarWithSetting(item, true) {}) return@synchronized false
            playerController.updateController()
            RotationManager.withoutRotation { placeBlock(item, hit, facing = facing) }
        }

    private fun SafeClientEvent.placeCrystalStep(hit: BlockHitResult): Boolean =
        synchronized(HotbarManager) {
            val offhand = player.offhandItem.isOf(Items.END_CRYSTAL)
            if (!offhand && !spoofHotbarWithSetting(Items.END_CRYSTAL, true) {}) return@synchronized false
            playerController.updateController()
            RotationManager.withoutRotation {
                if (offhand) {
                    placeBlock(hit, InteractionHand.OFF_HAND, sneak = false)
                } else {
                    var ok = false
                    spoofHotbarWithSetting(Items.END_CRYSTAL) { ok = placeBlock(hit, sneak = false) }
                    ok
                }
            }
        }

    private fun SafeClientEvent.attackCrystal(crystal: EndCrystal) {
        RotationManager.rotateImmediately(crystal.boundingBox.center)
        playerController.attack(player, crystal)
        swing()
    }

    private fun SafeClientEvent.build(activeCycle: CycleState) {
        val candidate = activeCycle.candidate

        val state = world.getBlockState(candidate.piston)
        val pistonReady = state.block is PistonBaseBlock && state.getValue(PistonBaseBlock.FACING) == candidate.facing
        val existing = findCrystal(candidate)

        if ((existing == null && !inPlaceRange(candidate.origin))
            || (!pistonReady && !inPlaceRange(candidate.piston.toVec3dCenter()))
            || !inPlaceRange(candidate.redstone.toVec3dCenter())
        ) {
            finishCycle("Out of range", true)
            return
        }
        if (activeCycle.buildAttempts >= 6) {
            failed[candidate.piston] = tick + 20
            startCleanup(activeCycle)
            return
        }
        if (!pistonReady && !canBlock(candidate.piston)) {
            finishCycle("Piston blocked", true)
            return
        }

        val powerState = world.getBlockState(candidate.redstone)
        val powerReady = isPower(powerState)
        val torch = candidate.powerState.block is RedstoneTorchBlock
        val reuseTorch = torch && canReuseTorch(candidate.piston, candidate.redstone, powerState)
        val powered = if (torch) {
            pistonPowered(world, candidate.piston, candidate.facing)
        } else {
            world.hasNeighborSignal(candidate.piston) || world.hasNeighborSignal(candidate.piston.above())
        }
        if (pistonReady && state.getValue(PistonBaseBlock.EXTENDED) || (powered || powerReady) && !reuseTorch) {
            if (existing != null && pistonReady && (activeCycle.placedTick >= 0 || activeCycle.powerSentTick >= 0)) {
                if (activeCycle.placedTick < 0) activeCycle.placedTick = tick
                return
            }
            startCleanup(activeCycle)
            return
        }

        if (existing == null && !canCrystal(candidate.crystal)) {
            finishCycle("Crystal blocked", false)
            return
        }
        if (!reuseTorch && !powerReady && !canBlock(candidate.redstone, allowCrystals = torch)) {
            finishCycle("Power blocked", true)
            return
        }

        val piston = if (pistonReady) null else pistonItem()
        val pHit = when {
            pistonReady -> null
            candidate.torchBelow -> BlockHitResult(
                candidate.piston.toVec3dCenter().add(0.0, -0.5, 0.0),
                Direction.UP,
                candidate.redstone,
                false
            )
            else -> pistonHit(candidate.piston) ?: run {
                finishCycle("Piston unavailable", true)
                return
            }
        }
        val rHit = if (reuseTorch || powerReady) null else powerHit(candidate.redstone, candidate.powerState, candidate.piston) ?: run {
            finishCycle("Power unavailable", true)
            return
        }
        if (pHit != null && !inPlaceRange(pHit.location)
            || rHit != null && !inPlaceRange(rHit.location)
            || torch && !canPower(candidate.piston, candidate.facing, candidate.redstone, candidate.powerState)
        ) {
            finishCycle("Power unavailable", true)
            return
        }
        if (!canInteractNow()) {
            status = if (PacketMine.isEnabled && PacketMine.onDoubleBreak) "Wait mining" else "Paused"
            return
        }

        val cHit = BlockHitResult(candidate.origin, Direction.UP, candidate.crystal.below(), false)
        val needPower = !reuseTorch && !powerReady

        if (!pistonReady) {
            if (activeCycle.pistonSentTick >= 0 && tick - activeCycle.pistonSentTick < retryDelay()) {
                status = "Wait piston"
                return
            }
            if (piston != null && placeItemStep(piston, pHit!!, facing = candidate.facing)) {
                activeCycle.pistonSentTick = tick
                activeCycle.buildTick = tick
                activeCycle.buildAttempts++
                status = "Place piston"
            } else status = "Wait items"
            return
        }
        if (existing == null) {
            if (activeCycle.crystalSentTick >= 0 && tick - activeCycle.crystalSentTick < retryDelay()) {
                status = "Wait crystal"
                return
            }
            if (placeCrystalStep(cHit)) {
                activeCycle.crystalSentTick = tick
                activeCycle.buildTick = tick
                activeCycle.buildAttempts++
                status = "Place crystal"
            } else status = "Wait items"
            return
        }
        activeCycle.crystalId = existing.id
        if (needPower) {
            if (activeCycle.powerSentTick >= 0 && tick - activeCycle.powerSentTick < retryDelay()) {
                status = "Wait redstone"
                return
            }
            if (placeItemStep(candidate.powerItem, rHit!!)) {
                activeCycle.powerSentTick = tick
                activeCycle.buildTick = tick
                activeCycle.placedTick = tick
                activeCycle.buildAttempts++
                status = "Power piston"
            } else status = "Wait items"
            return
        }
        if (activeCycle.placedTick < 0) activeCycle.placedTick = tick
        status = "Wait push"
    }

    private fun SafeClientEvent.startCleanup(activeCycle: CycleState) {
        if (activeCycle.cleaning) return
        activeCycle.cleaning = true
        activeCycle.cleanupTick = tick
        activeCycle.torchMineTick = -1
        activeCycle.redstoneGoneTick = -1
        val candidate = activeCycle.candidate
        val isTorch = world.getBlockState(candidate.redstone).block is RedstoneTorchBlock
            || candidate.powerState.block is RedstoneTorchBlock
        if (!isTorch && (!usePacketMine || !PacketMine.isEnabled)) {
            finishCycle("Recalculating", true)
            return
        }
        status = "Reset redstone"
    }

    private fun SafeClientEvent.processCleanup(activeCycle: CycleState, paused: Boolean) {
        val candidate = activeCycle.candidate
        val powerState = world.getBlockState(candidate.redstone)
        if (powerState.block is RedstoneTorchBlock) {
            activeCycle.redstoneGoneTick = -1
            val torchTimeout = (retryDelay() * 2 + 10).coerceIn(20, 60)
            if (tick - activeCycle.cleanupTick >= torchTimeout) {
                finishCycle("Reset timed out", true)
                return
            }
            if (paused) {
                status = "Paused"
                return
            }
            if (activeCycle.torchMineTick >= 0 && tick - activeCycle.torchMineTick < 2) {
                status = "Breaking torch"
                return
            }
            val side = getMiningSide(candidate.redstone) ?: Direction.UP
            RotationManager.withoutRotation {
                RotationManager.rotateImmediately(getHitVec(candidate.redstone, side))
                sendSequencedPacket(world) { seq ->
                    ServerboundPlayerActionPacket(
                        ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK,
                        candidate.redstone,
                        side,
                        seq
                    )
                }
                swing()
            }
            activeCycle.torchMineTick = tick
            status = "Breaking torch"
            return
        }

        val mining = PacketMine.blockData?.takeIf { it.blockPos == candidate.redstone }
            ?: PacketMine.doubleData?.takeIf { it.blockPos == candidate.redstone }
        val timeout = ((mining?.breakTime ?: 1000f) / 50).toInt().plus(retryDelay() * 2).coerceIn(40, 200)
        if (isPower(powerState)) {
            if (!usePacketMine || !PacketMine.isEnabled || tick - activeCycle.cleanupTick >= timeout) {
                finishCycle("Reset timed out", true)
                return
            }
            activeCycle.redstoneGoneTick = -1
            if (!paused && mining == null) {
                hookPos(candidate.redstone)
            }
            status = if (paused) "Paused" else "Mining redstone"
            return
        }
        if (tick - activeCycle.cleanupTick >= timeout) {
            finishCycle("Reset timed out", true)
            return
        }
        if (activeCycle.powerSentTick >= 0 && tick - activeCycle.powerSentTick < retryDelay()) return
        if (activeCycle.redstoneGoneTick < 0) activeCycle.redstoneGoneTick = tick
        val piston = world.getBlockState(candidate.piston)
        if (piston.block is PistonBaseBlock && piston.getValue(PistonBaseBlock.EXTENDED)
            || world.getBlockState(candidate.piston.relative(candidate.facing)).isOf(Blocks.MOVING_PISTON)
        ) {
            if (tick - activeCycle.redstoneGoneTick >= retryDelay() + 4) {
                finishCycle("Piston stuck", true)
            }
            return
        }
        finishCycle("Ready")
    }

    private fun SafeClientEvent.process(activeCycle: CycleState, paused: Boolean) {
        val candidate = activeCycle.candidate
        val enemy = target
        if (enemy == null || !isValidCombatTarget(enemy, targetRange * targetRange)) {
            finishCycle("Target changed")
            return
        }
        if (activeCycle.cleaning) {
            processCleanup(activeCycle, paused)
            return
        }
        val maxCycleTicks = retryDelay() * 4 + breakDelay + 12
        if (tick - activeCycle.startTick >= maxCycleTicks) {
            failed[candidate.piston] = tick + 20
            startCleanup(activeCycle)
            return
        }
        val tracked = activeCycle.crystalId?.let { world.getEntity(it) as? EndCrystal }?.takeIf { it.isAlive && !it.isRemoved }
        if (activeCycle.attacked && tracked == null) {
            startCleanup(activeCycle)
            return
        }
        val crystal = tracked ?: findCrystal(candidate)
        activeCycle.crystalId = crystal?.id
        if (paused) {
            status = "Paused"
            return
        }
        if (activeCycle.placedTick < 0 || crystal == null) {
            build(activeCycle)
            return
        }

        val piston = world.getBlockState(candidate.piston)
        val power = world.getBlockState(candidate.redstone)
        val pistonReady = piston.block is PistonBaseBlock && piston.getValue(PistonBaseBlock.FACING) == candidate.facing
        val pushFinished = pistonReady && piston.getValue(PistonBaseBlock.EXTENDED)
            && !world.getBlockState(candidate.piston.relative(candidate.facing)).isOf(Blocks.MOVING_PISTON)
        if (pushFinished || crystal.position().distanceToSqr(candidate.moved) <= 0.16) {
            if (activeCycle.pushedTick < 0) activeCycle.pushedTick = tick
        }

        val inBreak = player.eyePosition.distanceToSqr(crystal.position()) <= breakRange * breakRange
        val selfSafe = inBreak && safeDamage(CalcContext(this, player, player.position()).calcDamageWithTerrain(crystal.position()))
        val damage = if (selfSafe) CalcContext(this, enemy, enemy.position()).calcDamageWithTerrain(crystal.position()) else 0.0f
        val lethalNow = selfSafe && damage >= enemy.health + enemy.absorptionAmount

        if (!activeCycle.attacked && !lethalNow) {
            if (!pistonReady && crystal.position().distanceToSqr(candidate.origin) <= 0.04) {
                if (activeCycle.buildTick >= 0 && tick - activeCycle.buildTick >= retryDelay()) {
                    build(activeCycle)
                } else {
                    status = "Wait piston"
                }
                return
            }
            if (tick - activeCycle.buildTick >= retryDelay()) {
                if (power.block is RedstoneTorchBlock && !stablePower(world, candidate.redstone, power)) {
                    status = "Torch unpowered"
                    startCleanup(activeCycle)
                    return
                }
                if (!pistonReady || !isPower(power)) {
                    build(activeCycle)
                    return
                }
            }
        }
        if (tick - activeCycle.placedTick < breakDelay || activeCycle.attacked && tick - activeCycle.attackedTick < breakDelay) return
        if (!inBreak) {
            status = "Out of break range"
            return
        }
        if (!selfSafe) {
            status = "Self damage"
            return
        }
        if (!lethalNow && damage < requiredDamage(enemy)) {
            status = "Low damage"
            if (activeCycle.pushedTick >= 0 && tick - activeCycle.pushedTick >= retryDelay()) {
                startCleanup(activeCycle)
            }
            return
        }
        attackCrystal(crystal)
        activeCycle.attacked = true
        activeCycle.attackedTick = tick
        status = "Wait explosion"
    }

    private fun SafeClientEvent.findCrystal(candidate: Candidate): EndCrystal? = world.entitiesForRendering()
        .filterIsInstance<EndCrystal>()
        .filter {
            if (!it.isAlive || it.isRemoved) return@filter false
            val path = candidate.moved.subtract(candidate.origin)
            val lenSq = path.lengthSqr()
            val closest = if (lenSq <= 1.0e-6) candidate.origin else {
                val progress = it.position().subtract(candidate.origin).dot(path) / lenSq
                candidate.origin.add(path.scale(progress.coerceIn(0.0, 1.0)))
            }
            it.position().distanceToSqr(closest) <= 0.36
        }
        .minByOrNull { it.position().distanceToSqr(candidate.moved) }

    private fun SafeClientEvent.canCrystal(pos: BlockPos, ignoredHead: BlockPos? = null): Boolean {
        if (world.isOutsideBuildHeight(pos) || !world.worldBorder.isWithinBounds(pos)) return false
        val base = world.getBlockState(pos.below()).block
        if (base != Blocks.OBSIDIAN && base != Blocks.BEDROCK) return false
        val space = world.getBlockState(pos)
        if (!space.isAir && pos != ignoredHead) return false
        if (CombatSystem.oldVersion && !world.getBlockState(pos.above()).isAir && pos.above() != ignoredHead) return false
        val box = AABB(pos).expandTowards(0.0, 1.0, 0.0)
        return world.getEntities(null, box) {
            it.isAlive && !it.isRemoved && !it.isSpectator && it !is ItemEntity
        }.isEmpty()
    }

    private fun SafeClientEvent.canBlock(pos: BlockPos, allowCrystals: Boolean = false): Boolean {
        if (world.isOutsideBuildHeight(pos) || !world.worldBorder.isWithinBounds(pos)) return false
        if (!world.getBlockState(pos).canBeReplaced()) return false
        return world.getEntities(null, AABB(pos)) {
            it.isAlive && !it.isRemoved && !it.isSpectator && it !is ItemEntity
                && !(allowCrystals && it is EndCrystal)
        }.isEmpty()
    }

    private fun SafeClientEvent.inPlaceRange(pos: Vec3): Boolean =
        player.eyePosition.distanceToSqr(pos) <= placeRange * placeRange

    private fun crystalBox(pos: Vec3): AABB = EntityTypes.END_CRYSTAL.dimensions.makeBoundingBox(pos)

    private fun movementArea(box: AABB, facing: Direction, delta: Double): AABB = when (facing) {
        Direction.EAST -> AABB(box.maxX, box.minY, box.minZ, box.maxX + delta, box.maxY, box.maxZ)
        Direction.WEST -> AABB(box.minX - delta, box.minY, box.minZ, box.minX, box.maxY, box.maxZ)
        Direction.SOUTH -> AABB(box.minX, box.minY, box.maxZ, box.maxX, box.maxY, box.maxZ + delta)
        Direction.NORTH -> AABB(box.minX, box.minY, box.minZ - delta, box.maxX, box.maxY, box.minZ)
        Direction.UP -> AABB(box.minX, box.maxY, box.minZ, box.maxX, box.maxY + delta, box.maxZ)
        Direction.DOWN -> AABB(box.minX, box.minY - delta, box.minZ, box.maxX, box.minY, box.maxZ)
    }

    private fun SafeClientEvent.moveCrystal(
        origin: Vec3,
        piston: BlockPos,
        facing: Direction,
        redstone: BlockPos,
        powerState: BlockState
    ): Vec3? {
        val direction = Vec3.atLowerCornerOf(facing.step)
        val headPos = piston.relative(facing)
        if (!AABB(headPos).intersects(crystalBox(origin))) return null
        val headBoxes = Blocks.PISTON_HEAD.defaultBlockState().setValue(PistonHeadBlock.FACING, facing)
            .getCollisionShape(world, headPos).toAabbs()
        var moved = origin
        for (progress in doubleArrayOf(0.0, 0.5)) {
            val box = crystalBox(moved)
            var push = 0.0
            for (local in headBoxes) {
                val movedLocal = local.move(Vec3.atLowerCornerOf(headPos).add(direction.scale(progress - 1.0)))
                val swept = movementArea(movedLocal, facing, 0.5)
                if (!swept.intersects(box)) continue
                val overlap = when (facing) {
                    Direction.EAST -> swept.maxX - box.minX
                    Direction.WEST -> box.maxX - swept.minX
                    Direction.SOUTH -> swept.maxZ - box.minZ
                    Direction.NORTH -> box.maxZ - swept.minZ
                    else -> 0.0
                }
                if (overlap > push) push = overlap
            }
            if (push <= 0.0) continue
            val movement = direction.scale(min(push, 0.5) + 0.01)
            val area = box.expandTowards(movement).inflate(0.01)
            val collisions = ArrayList<VoxelShape>()
            for (pos in BlockPos.betweenClosed(
                BlockPos.containing(area.minX, area.minY, area.minZ),
                BlockPos.containing(area.maxX, area.maxY, area.maxZ)
            )) {
                val shape = when (pos) {
                    piston -> Shapes.block()
                    headPos -> Shapes.empty()
                    redstone -> powerState.getCollisionShape(world, pos)
                    else -> world.getBlockState(pos).getCollisionShape(world, pos)
                }
                if (!shape.isEmpty) collisions.add(shape.move(pos.x.toDouble(), pos.y.toDouble(), pos.z.toDouble()))
            }
            val distance = if (facing.axis == Direction.Axis.X) movement.x else movement.z
            val clipped = Shapes.collide(facing.axis, box, collisions, distance)
            moved = moved.add(
                if (facing.axis == Direction.Axis.X) clipped else 0.0,
                0.0,
                if (facing.axis == Direction.Axis.Z) clipped else 0.0
            )
        }
        return moved.takeIf { it.distanceToSqr(origin) > 0.04 }
    }

    private fun torchSide(state: BlockState): Direction =
        if (state.isOf(Blocks.REDSTONE_WALL_TORCH)) state.getValue(RedstoneWallTorchBlock.FACING).opposite else Direction.DOWN

    private class PowerView(private val world: BlockGetter, private val states: Map<BlockPos, BlockState>) : SignalGetter {
        override fun getBlockState(pos: BlockPos): BlockState = states[pos] ?: world.getBlockState(pos)
        override fun getFluidState(pos: BlockPos): FluidState = getBlockState(pos).fluidState
        override fun getBlockEntity(pos: BlockPos): BlockEntity? = if (pos in states) null else world.getBlockEntity(pos)
        override fun getHeight(): Int = world.height
        override fun getMinY(): Int = world.minY
    }

    private data class Candidate(
        val piston: BlockPos,
        val facing: Direction,
        val redstone: BlockPos,
        val crystal: BlockPos,
        val origin: Vec3,
        val moved: Vec3,
        val damage: Float,
        val selfDamage: Float,
        val distance: Double,
        val resetPower: Boolean,
        val powerState: BlockState,
        val reusePiston: Boolean
    ) {
        val powerItem: Item get() = if (powerState.block is RedstoneTorchBlock) Items.REDSTONE_TORCH else Items.REDSTONE_BLOCK
        val torchBelow: Boolean get() = powerState.block is RedstoneTorchBlock && redstone == piston.below()
    }

    private class CycleState(val candidate: Candidate, val startTick: Int) {
        var cleaning = false
        var cleanupTick = 0
        var torchMineTick = -1
        var redstoneGoneTick = -1
        var buildTick = -1
        var placedTick = -1
        var buildAttempts = 0
        var pistonSentTick = -1
        var crystalSentTick = -1
        var powerSentTick = -1
        var crystalId: Int? = null
        var pushedTick = -1
        var attacked = false
        var attackedTick = 0
    }

    private enum class PauseMode { None, Eating, Moving, All }
}
