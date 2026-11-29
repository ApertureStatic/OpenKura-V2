package dev.dyzjct.kura.module.modules.combat

import dev.dyzjct.kura.util.world.getPlacementHit
import dev.dyzjct.kura.util.world.placeBlock
import dev.dyzjct.kura.util.time.TickTimer
import dev.dyzjct.kura.util.time.TimerUtils
import dev.dyzjct.kura.util.time.TimeUnit
import dev.dyzjct.kura.util.chat.ChatUtil
import dev.dyzjct.kura.util.combat.CrystalUtils
import dev.dyzjct.kura.util.concurrent.onMainThread
import dev.dyzjct.kura.util.concurrent.runSafe
import dev.dyzjct.kura.util.concurrent.runSynchronized
import dev.dyzjct.kura.util.entity.EntityUtils
import dev.dyzjct.kura.util.entity.EntityUtils.preventEntitySpawning
import dev.dyzjct.kura.util.world.hole.HoleType
import dev.dyzjct.kura.util.world.hole.SurroundUtils.betterPosition
import dev.dyzjct.kura.util.math.distanceSqTo
import dev.dyzjct.kura.util.math.isInSight
import dev.dyzjct.kura.util.math.vector.Vec2f
import dev.dyzjct.kura.util.world.*
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.event.eventbus.listener
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.event.events.*
import dev.dyzjct.kura.event.events.block.BlockBreakEvent
import dev.dyzjct.kura.event.events.player.PlayerMoveEvent
import dev.dyzjct.kura.manager.CrystalManager
import dev.dyzjct.kura.manager.EntityManager
import dev.dyzjct.kura.manager.HoleManager
import dev.dyzjct.kura.manager.HotbarManager.findItemSlot
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.module.modules.client.CombatSystem
import dev.dyzjct.kura.module.modules.crystal.CrystalHelper.realSpeed
import dev.dyzjct.kura.module.modules.movement.Step
import dev.dyzjct.kura.module.modules.player.PacketMine
import dev.dyzjct.kura.util.extension.EnumMap
import dev.dyzjct.kura.util.extension.sq
import dev.dyzjct.kura.util.extension.synchronized
import it.unimi.dsi.fastutil.longs.Long2LongMaps
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap
import it.unimi.dsi.fastutil.longs.LongOpenHashSet
import it.unimi.dsi.fastutil.longs.LongSets
import net.minecraft.world.entity.boss.enderdragon.EndCrystal
import net.minecraft.world.item.Items
import net.minecraft.network.chat.Component
import net.minecraft.world.InteractionHand
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.core.Direction

object Surround : Module(
    name = "Surround",
    description = "Continually places obsidian around your feet",
    category = Category.COMBAT
) {
    private var placeDelay = isetting("PlaceDelay", 50, 0, 1000)
    private var multiPlace = isetting("MultiPlace", 2, 1, 5)
    private var groundCheck = bsetting("GroundCheck", true)
    private var autoCenter = bsetting("AutoCenter", true)
    private var rotation = bsetting("Rotation", false)
    private var checkRotation = bsetting("CheckRotation", false)
    private var enableInHole = bsetting("EnableInHole", false)
    private var inHoleTimeout = isetting("InHoleTimeOut", 50, 1, 100).isTrue(enableInHole)
    private var superSafe = bsetting("SuperSafe", false)
    private var attackCrystal = bsetting("AttackCrystal", false)
    private val placing = EnumMap<SurroundOffset, List<PlaceInfo>>().synchronized()
    private val placingSet = LongOpenHashSet()
    private val pendingPlacing = Long2LongMaps.synchronize(Long2LongOpenHashMap()).apply { defaultReturnValue(-1L) }
    private val placed = LongSets.synchronize(LongOpenHashSet())
    private val toggleTimer = TickTimer(TimeUnit.TICKS)
    private var placeTimer = TickTimer()
    private var safeTimer = TimerUtils()
    private var holePos: BlockPos? = null
    private var enableTicks = 0
    private var minePos: BlockPos? = null
    private var mineName: Component? = null

    override fun onDisable() {
        placeTimer.reset(-114514L)
        toggleTimer.reset()

        placing.clear()
        placingSet.clear()
        pendingPlacing.clear()
        placed.clear()

        holePos = null
        enableTicks = 0
    }

    override fun onEnable() {
        runSafe {
            if (autoCenter.value) {
                EntityUtils.autoCenter()
            }
        }
    }

    init {
        safeEventListener<CrystalSetDeadEvent> { event ->
            if (event.crystals.none { it.distanceSqTo(player.position()) < 6.0 }) return@safeEventListener
            var placeCount = 0

            placing.runSynchronized {
                val iterator = values.iterator()
                while (iterator.hasNext()) {
                    val list = iterator.next()
                    var allPlaced = true

                    loop@ for (placeInfo in list) {
                        if (event.crystals.none {
                                CrystalUtils.placeBoxIntersectsCrystalBox(
                                    placeInfo.placedPos, it
                                )
                            }) continue

                        val long = placeInfo.placedPos.asLong()
                        if (placed.contains(long)) continue
                        allPlaced = false

                        if (System.currentTimeMillis() <= pendingPlacing[long]) continue
                        if (!checkRotation(placeInfo)) continue

                        placeBlock(placeInfo)
                        placeCount++
                        if (placeCount >= multiPlace.value) return@safeEventListener
                    }

                    if (allPlaced) iterator.remove()
                }
            }
        }

        safeEventListener<WorldEvent.ServerBlockUpdate> { event ->
            val pos = event.pos
            if (!event.newState.isReplaceable) {
                val long = pos.asLong()
                if (placingSet.contains(long)) {
                    pendingPlacing.remove(long)
                    placed.add(long)
                }
            } else {
                val relative = pos.subtract(player.betterPosition)
                if (SurroundOffset.values().any { it.offset == relative } && checkColliding(pos)) {
                    if (safeTimer.tickAndReset(50L)) {
                        for (entity in EntityManager.entity) {
                            if (entity !is EndCrystal) continue
                            if (!entity.boundingBox.intersects(AABB(pos))) continue
                            if (entity.distanceSqTo(player.position()) > 5.sq) continue
                            if (!entity.isAlive || !attackCrystal.value) continue
                            playerController.attack(player, entity)
                            player.swing(InteractionHand.MAIN_HAND, player.mainHandItem.attackAnimation, false)
                        }
                    }
                    getNeighbor(pos)?.let { placeInfo ->
                        if (checkRotation(placeInfo)) {
                            placingSet.add(placeInfo.placedPos.asLong())
                            placeBlock(placeInfo)
                        }
                    }
                }
            }
        }

        safeEventListener<TickEvent.Pre> {
            enableTicks++
        }

        listener<StepEvent> {
            placing.clear()
            placingSet.clear()
            pendingPlacing.clear()
            placed.clear()
            holePos = null
        }

        safeEventListener<RunGameLoopEvent.Tick>(true) {
            if (groundCheck.value) {
                if (!player.onGround) {
                    if (isEnabled) disable()
                    return@safeEventListener
                }
            }

            var playerPos = player.betterPosition
            val isInHole =
                player.onGround && player.realSpeed < 0.1 && HoleManager.getHoleInfo(playerPos).type == HoleType.OBBY

            if (isDisabled) {
                enableInHoleCheck(isInHole)
                return@safeEventListener
            }

            if (!world.getBlockState(playerPos.below())
                    .getCollisionShape(world, playerPos).isEmpty && world.getBlockState(playerPos.below())
                    .getCollisionShape(world, playerPos).isEmpty
            ) {
                playerPos = world.getGroundPos(player).above()
            }

            if (isInHole || holePos == null) {
                holePos = playerPos
            }

            updatePlacingMap(playerPos)

            if (placing.isNotEmpty() && placeTimer.tickAndReset(placeDelay.value)) {
                runPlacing()
            }

            minePos?.let { mine ->
                mineName?.let { name ->
                    if (player.name == name) return@safeEventListener
                    val slot = getSlot() ?: run {
                        disable()
                        return@safeEventListener
                    }
                    if (isInHole && superSafe.value) {
                        if (CombatSystem.eating && player.isUsingItem) return@let
                        for (face in Direction.entries) {
                            val safePos = mine.relative(face)
                            if (safePos == playerPos || !world.isAir(safePos)) continue
                            if (world.isPlaceable(safePos) && safeTimer.tickAndReset(placeDelay.value)) {
                                placeBlock(safePos, Items.OBSIDIAN, airPlace = true, rotate = rotation.value)
                            }
                        }
                    }
                }
            }
        }

        safeEventListener<PlayerMoveEvent> {
            if (Step.isEnabled && EntityUtils.isMoving()) disable()
        }

        safeEventListener<BlockBreakEvent> { event ->
            minePos = event.blockPos
            world.getEntity(event.breakerID)?.let {
                mineName = it.name
            }
        }
    }

    private fun enableInHoleCheck(isInHole: Boolean) {
        if (enableInHole.value && isInHole) {
            if (toggleTimer.tickAndReset(inHoleTimeout.value)) {
                enable()
            }
        } else {
            toggleTimer.reset()
        }
    }

    private fun SafeClientEvent.updatePlacingMap(playerPos: BlockPos) {
        pendingPlacing.runSynchronized {
            keys.removeIf {
                if (!world.getBlockState(BlockPos.of(it)).isReplaceable) {
                    placed.add(it)
                    true
                } else {
                    false
                }
            }
        }

        if (placing.isEmpty() && (pendingPlacing.isEmpty() || pendingPlacing.runSynchronized { values.all { System.currentTimeMillis() > it } })) {
            placing.clear()
            placed.clear()
        }

        val tempPosition: MutableMap<BlockPos, SurroundOffset> = HashMap()

        for (surroundOffset in SurroundOffset.entries) {
            val offsetPos = playerPos.offset(surroundOffset.offset)
            if (!world.getBlockState(offsetPos).isReplaceable) continue

            if (isEntityIntersecting(offsetPos)) {
                for (offset in SurroundOffset.entries) {
                    val extendedOffset = offsetPos.offset(offset.offset)

                    if (extendedOffset == playerPos) {
                        continue
                    }
                    if (!isEntityIntersecting(extendedOffset)) {
                        tempPosition[extendedOffset] = offset
                    } else {
                        for (offsetTry in SurroundOffset.entries) {
                            val tryPos = extendedOffset.offset(offsetTry.offset)
                            if (tryPos == playerPos) {
                                continue
                            }
                            if (isEntityIntersecting(tryPos)) continue
                            if (!world.isAir(tryPos)) continue
                            tempPosition[tryPos] = surroundOffset
                        }
                    }
                }
            } else {
                tempPosition[offsetPos] = surroundOffset
            }

        }

        tempPosition.forEach {
            getNeighborSequence(it.key, 2, 5.0f, false)?.let { list ->
                placing[it.value] = list
                list.forEach { placeInfo ->
                    placingSet.add(placeInfo.placedPos.asLong())
                }
            }
        }

    }

    private fun isEntityIntersecting(pos: BlockPos): Boolean {
        for (target in EntityManager.players) {
            if (target.boundingBox.intersects(AABB(pos))) {
                return true
            }
        }

        return false
    }

    private fun SafeClientEvent.runPlacing() {
        var placeCount = 0

        placing.runSynchronized {
            val iterator = placing.values.iterator()
            while (iterator.hasNext()) {
                val list = iterator.next()
                var allPlaced = true
                loop@ for (placeInfo in list) {
                    val long = placeInfo.placedPos.asLong()
                    if (PacketMine.blockData?.blockPos == placeInfo.placedPos) continue
                    if (placed.contains(long)) continue
                    allPlaced = false

                    if (System.currentTimeMillis() <= pendingPlacing[long]) continue
                    if (!checkRotation(placeInfo)) continue

                    if (safeTimer.tickAndReset(50)) {
                        for (entity in EntityManager.entity) {
                            if (entity !is EndCrystal) continue
                            if (!entity.isAlive) continue
                            if (!entity.boundingBox.intersects(AABB(placeInfo.placedPos))) continue
                            if (!attackCrystal.value) continue
                            playerController.attack(player, entity)
                            player.swing(InteractionHand.MAIN_HAND, player.mainHandItem.attackAnimation, false)
                            safeTimer.reset()
                        }
                    }
                    placeBlock(placeInfo)
                    placeCount++
                    if (placeCount >= multiPlace.value) return
                }

                if (allPlaced) iterator.remove()
            }
        }
    }

    private fun SafeClientEvent.getNeighbor(pos: BlockPos): PlaceInfo? {
        val hit = getPlacementHit(pos) ?: return null
        return PlaceInfo(hit.blockPos, hit.direction, player.eyePosition.distanceTo(hit.location),
            getHitVecOffset(hit.direction), hit.location, pos)
    }

    private fun checkColliding(pos: BlockPos): Boolean {
        val box = AABB(pos)

        return EntityManager.entity.none {
            it.isAlive && it.preventEntitySpawning && it.boundingBox.intersects(box)
        }
    }

    private fun SafeClientEvent.placeBlock(placeInfo: PlaceInfo) {
        getSlot() ?: run {
            disable()
            return
        }

        onMainThread {
            if (placeBlock(Items.OBSIDIAN, placeInfo.hitResult, rotate = rotation.value,
                    renderPos = placeInfo.placedPos, sound = true)) {
                pendingPlacing[placeInfo.placedPos.asLong()] = System.currentTimeMillis() + 50L
            }
        }
    }

    private fun SafeClientEvent.getSlot(): Int? = findItemSlot(Items.OBSIDIAN).also {
        if (it == null) ChatUtil.sendMessage("No obsidian available for the global switch mode!")
    }

    private fun SafeClientEvent.checkRotation(placeInfo: PlaceInfo): Boolean {
        if (!checkRotation.value) return true
        var eyeHeight = player.getEyeHeight(player.pose)
        if (!player.isShiftKeyDown) eyeHeight -= 0.08f
        return !rotation.value || AABB(placeInfo.pos).isInSight(
            CrystalManager.position.add(
                0.0, eyeHeight.toDouble(), 0.0
            ), Vec2f(player.yRot, player.xRot)
        )
    }

    private enum class SurroundOffset(val offset: BlockPos) {
        DOWN(BlockPos(0, -1, 0)), NORTH(BlockPos(0, 0, -1)), EAST(BlockPos(1, 0, 0)), SOUTH(BlockPos(0, 0, 1)), WEST(
            BlockPos(-1, 0, 0)
        )
    }
}
