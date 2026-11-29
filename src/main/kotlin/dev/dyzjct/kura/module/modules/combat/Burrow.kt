package dev.dyzjct.kura.module.modules.combat

import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.event.eventbus.listener
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.event.events.ConnectionEvent
import dev.dyzjct.kura.event.events.PacketEvents
import dev.dyzjct.kura.event.events.TickEvent
import dev.dyzjct.kura.manager.HotbarManager
import dev.dyzjct.kura.manager.RotationManager
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.module.modules.client.CombatSystem
import dev.dyzjct.kura.module.modules.client.CombatSystem.swing
import dev.dyzjct.kura.module.modules.movement.Blink
import dev.dyzjct.kura.module.modules.player.PacketMine
import dev.dyzjct.kura.util.player.RotationUtils
import dev.dyzjct.kura.util.time.TickTimer
import dev.dyzjct.kura.util.world.BurrowUtil
import dev.dyzjct.kura.util.world.placeBlock
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket.*
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.boss.enderdragon.EndCrystal
import net.minecraft.world.item.BlockItem
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import java.util.concurrent.ConcurrentHashMap
import java.util.function.Function
import kotlin.math.floor

/**
 * Port of Namida's Burrow: escape into the placement volume, then fill the
 * feet (and optionally head) blocks while the server still sees us at the
 * spoofed position.
 */
object Burrow : Module(name = "Burrow", description = "Clips yourself into a block.", category = Category.COMBAT) {
    private val rotate = msetting("RotateMode", RotateMode.Normal)
    private val grimRotation = bsetting("GrimRotation", false).isTrue { rotate.value != RotateMode.None }
    private val headFill = bsetting("HeadFill", false)
    private val headFillEnder = bsetting("HeadFillEnder", false).isTrue { headFill.value }
    private val enderChest = bsetting("EnderChest", true)
    private val inventory = bsetting("InventorySwap", true)
    private val packetPlace = bsetting("PacketPlace", true)
    private val sound = bsetting("Sound", true)
    private val strictDirection = bsetting("StrictDirection", true)
    private val breakCrystal = bsetting("Break", true)
    private val detectMine = bsetting("DetectMining", false)
    private val disable = bsetting("Disable", true)
    private val wait = bsetting("Wait", true).isTrue { disable.value }
    private val blocksPer = isetting("BlocksPer", 4, 1, 4)
    private val delay = isetting("Delay", 500, 0, 1000)
    private val moveRange = dsetting("MoveRange", 1.5, 0.5, 2.0, 0.05)
    private val placeRange = dsetting("PlaceRange", 4.5, 1.0, 6.0, 0.1)
    private val offset = dsetting("Offset", 3.0, -10.0, 10.0, 0.1)

    private val timer = TickTimer()
    private val attackTimer = TickTimer()
    private val mining = ConcurrentHashMap<Int, Pair<BlockPos, Long>>()
    private var currentPos: Vec3? = null

    @Volatile
    var isBurrowing = false
        private set

    init {
        // Namida's BreakManager keeps every breaker's current block; the local
        // packet copy keeps DetectMining working without requiring BreakESP.
        safeEventListener<PacketEvents.Receive>(alwaysListening = true) { event ->
            val packet = event.packet as? ClientboundBlockDestructionPacket ?: return@safeEventListener
            if (packet.progress == 255) mining.remove(packet.id)
            else mining[packet.id] = packet.pos.immutable() to System.currentTimeMillis()
        }

        listener<ConnectionEvent.Disconnect>(alwaysListening = true) {
            mining.clear()
            currentPos = null
            isBurrowing = false
        }

        safeEventListener<TickEvent.Post> {
            onUpdate()
        }
    }

    override fun onEnable() {
        timer.reset(-delay.value.toLong())
        attackTimer.reset(-ATTACK_DELAY)
    }

    override fun onDisable() {
        currentPos = null
        isBurrowing = false
    }

    private fun SafeClientEvent.onUpdate() {
        if (!timer.passed(delay.value)) return
        // Container swaps are only safe in our own inventory menu. Namida aborts
        // here through EntityUtil.inInventory; this is the Kura equivalent.
        if (inventory.value && !HotbarManager.run { canInventorySwap() }) return
        // Blink captures outgoing movement packets, which would queue the whole
        // escape path and make the placement land at the wrong position.
        if (Blink.isEnabled) return
        val box = player.boundingBox
        // Head blocks can keep intersecting the body after the floor has been mined.
        // That is a valid starting anchor even though vanilla no longer reports ground.
        if (!player.onGround() && getCollisions(box.deflate(1.0E-5)).isEmpty()) return
        val next = getPlan(box)
        if (next == null) {
            if (!wait.value && disable.value) disable()
            return
        }
        if (next.placements.isEmpty()) {
            if (disable.value) disable()
            return
        }
        execute(next)
    }

    private fun SafeClientEvent.getPlan(box: AABB): Plan? {
        val origin = player.position()
        val feetY = floor(origin.y + 0.5).toInt()
        val feet = BurrowUtil.getPositions(box, feetY.toDouble())
        val head = if (headFill.value) BurrowUtil.getPositions(box, (feetY + 1).toDouble()) else emptyList()
        val feetMaterial = getMaterial(false)
        val headMaterial = getMaterial(true)
        val desired = ArrayList<Placement>()
        // Complete the feet footprint before spending the placement budget on HeadFill.
        for (pos in feet) addTarget(desired, pos, feetMaterial)
        for (pos in head) addTarget(desired, pos, headMaterial)
        if (desired.isEmpty()) {
            val complete = hasFill(feet) && (!headFill.value || hasFill(head))
            return if (complete) Plan(origin, emptyList(), emptyList()) else null
        }

        var placements: List<Placement> = emptyList()
        var path: List<Vec3> = emptyList()
        val eyeHeight = player.getEyeHeight(player.pose).toDouble()
        for (target in desired) {
            if (placements.size >= blocksPer.value) break
            val candidate = placements + target
            val shapes = ArrayList<AABB>()
            for (placement in candidate) {
                shapes.addAll(getShape(placement.material.block.defaultBlockState(), placement.pos))
            }
            var accepted = false
            for (drop in dropCandidates) {
                for (route in BurrowUtil.getPaths(
                    origin,
                    box,
                    shapes,
                    moveRange.value,
                    Function { area -> getCollisions(area) },
                    drop
                )) {
                    val eye = route.last().add(0.0, eyeHeight, 0.0)
                    val resolved = ArrayList<Placement>(candidate.size)
                    var valid = true
                    val counts = HashMap<Int, Int>()
                    val supports = HashMap<BlockPos, BlockState>()
                    for (placement in candidate) {
                        val hit = findHit(placement.pos, eye, supports)
                        val slot = placement.material.slot
                        val count = (counts[slot] ?: 0) + 1
                        counts[slot] = count
                        if (hit == null || count > player.inventory.getItem(slot).count) {
                            valid = false
                            break
                        }
                        resolved.add(placement)
                        supports[placement.pos] = placement.material.block.defaultBlockState()
                    }
                    if (valid) {
                        placements = resolved
                        path = route
                        accepted = true
                        break
                    }
                }
                if (accepted) break
            }
        }
        return if (placements.isEmpty()) null else Plan(origin, path, placements)
    }

    private fun SafeClientEvent.addTarget(targets: MutableList<Placement>, pos: BlockPos, material: Material?) {
        if (material == null || !world.getBlockState(pos).canBeReplaced()) return
        if (world.isOutsideBuildHeight(pos)) return
        if (!world.worldBorder.isWithinBounds(pos) || (detectMine.value && isMining(pos))) return
        val blockers = world.getEntities(player, AABB(pos)) { it.isAlive && it.blocksBuilding }
        if (blockers.isNotEmpty()) {
            if (breakCrystal.value) {
                for (entity in blockers) {
                    if (entity is EndCrystal) attackWithDelay(entity)
                }
            }
            return
        }
        targets.add(Placement(pos.immutable(), material))
    }

    private fun SafeClientEvent.attackWithDelay(entity: EndCrystal) {
        // Namida's AntiCheat defaults: 0.2s break delay and a 3 block reach.
        if (!attackTimer.passed(ATTACK_DELAY)) return
        if (player.eyePosition.distanceTo(entity.boundingBox.center) > ATTACK_RANGE) return
        attackTimer.reset()
        playerController.attack(player, entity)
        swing()
        player.resetAttackStrengthTicker()
    }

    private fun isMining(pos: BlockPos): Boolean {
        if (PacketMine.isEnabled &&
            (PacketMine.blockData?.blockPos == pos || PacketMine.doubleData?.blockPos == pos)
        ) return true
        val now = System.currentTimeMillis()
        val iterator = mining.entries.iterator()
        while (iterator.hasNext()) {
            val (_, data) = iterator.next()
            if (now - data.second > MINING_TIMEOUT) {
                iterator.remove()
            } else if (data.first == pos) {
                return true
            }
        }
        return false
    }

    private fun SafeClientEvent.hasFill(positions: List<BlockPos>): Boolean {
        for (pos in positions) {
            val state = world.getBlockState(pos)
            if (state.canBeReplaced() || getShape(state, pos).isEmpty()) return false
        }
        return positions.isNotEmpty()
    }

    private fun SafeClientEvent.getMaterial(head: Boolean): Material? {
        val blocks = when {
            head && headFillEnder.value -> arrayOf(Blocks.ENDER_CHEST)
            enderChest.value -> arrayOf(Blocks.CRYING_OBSIDIAN, Blocks.OBSIDIAN, Blocks.ENDER_CHEST)
            else -> arrayOf(Blocks.CRYING_OBSIDIAN, Blocks.OBSIDIAN)
        }
        for (block in blocks) {
            val slot = findBlockSlot(block) ?: continue
            val stack = player.inventory.getItem(slot)
            val item = stack.item
            if (!stack.isEmpty && item is BlockItem && item.block == block) return Material(block, slot)
        }
        return null
    }

    private fun SafeClientEvent.findBlockSlot(block: Block): Int? {
        // Kura has no PriorHotbar switch. Use the fullest matching stack so a
        // nearly empty hotbar stack cannot starve the placement budget; ties
        // stay on the hotbar to avoid an unnecessary container swap.
        val maxSlot = if (inventory.value) 35 else 8
        var bestSlot = -1
        var bestCount = 0
        for (slot in 0..maxSlot) {
            val stack = player.inventory.getItem(slot)
            val item = stack.item
            if (!stack.isEmpty && item is BlockItem && item.block == block && stack.count > bestCount) {
                bestSlot = slot
                bestCount = stack.count
            }
        }
        return if (bestSlot >= 0) bestSlot else null
    }

    private fun SafeClientEvent.findHit(pos: BlockPos, eye: Vec3, placed: Map<BlockPos, BlockState>): Hit? {
        val rangeSq = placeRange.value * placeRange.value
        var bestHit: Hit? = null
        var bestDistSq = Double.MAX_VALUE
        for (direction in Direction.entries) {
            val support = pos.relative(direction)
            val state = placed[support] ?: world.getBlockState(support)
            if (state.canBeReplaced() || state.getCollisionShape(world, support).isEmpty) continue
            val side = direction.opposite
            if (strictDirection.value && !BurrowUtil.isVisibleSide(eye, support, side)) continue
            val hit = Vec3.atCenterOf(support).add(side.stepX * 0.5, side.stepY * 0.5, side.stepZ * 0.5)
            val distSq = eye.distanceToSqr(hit)
            if (distSq > rangeSq || distSq >= bestDistSq) continue
            bestDistSq = distSq
            bestHit = Hit(support, side, hit)
        }
        return bestHit
    }

    private fun SafeClientEvent.getShape(state: BlockState, pos: BlockPos): List<AABB> {
        return state.getCollisionShape(world, pos).toAabbs().map { it.move(pos) }
    }

    private fun SafeClientEvent.getCollisions(box: AABB): List<AABB> {
        val collisions = ArrayList<AABB>()
        for (shape in world.getBlockCollisions(player, box)) collisions.addAll(shape.toAabbs())
        for (shape in world.getEntityCollisions(player, box)) collisions.addAll(shape.toAabbs())
        if (!world.worldBorder.isWithinBounds(box)) collisions.add(box)
        return collisions
    }

    private fun SafeClientEvent.execute(next: Plan) {
        timer.reset()
        val oldSlot = player.inventory.selectedSlot
        var placed = 0
        val supports = HashMap<BlockPos, BlockState>()
        val restoreRotation = RotationUtils.serverRotation
        val eyeHeight = player.getEyeHeight(player.pose).toDouble()
        isBurrowing = true
        currentPos = next.origin
        // Other modules may have queued a rotation for this tick. The escape
        // packets carry no rotation, and our placement rotation must not be
        // replaced by their queue, so pause the global rotation manager here.
        RotationManager.withoutRotation {
            try {
                val end = next.path.lastOrNull() ?: next.origin
                for (point in next.path) {
                    // A horizontal component does not make a jump grounded. The server
                    // detects takeoff from an ascending move with onGround=false.
                    sendPos(point, false)
                    currentPos = point
                }
                for (placement in next.placements) {
                    if (!world.getBlockState(placement.pos).canBeReplaced()) continue
                    val activePos = currentPos ?: continue
                    val hit = findHit(placement.pos, activePos.add(0.0, eyeHeight, 0.0), supports) ?: continue
                    if (!place(placement, hit, oldSlot, supports.containsKey(hit.support), activePos)) continue
                    supports[placement.pos] = placement.material.block.defaultBlockState()
                    placed++
                }
                if (placed > 0) {
                    val y = Math.round(next.origin.y).toDouble() + (3 + offset.value).toInt()
                    sendPos(Vec3(end.x, y, end.z), true)
                    sendPos(Vec3(end.x, y + 0.2, end.z), true)
                }
            } finally {
                if (rotate.value != RotateMode.None) {
                    connection.send(Rot(restoreRotation.yaw, restoreRotation.pitch, false, false))
                }
                currentPos = null
                isBurrowing = false
            }
        }
        if (placed > 0 && disable.value) disable()
    }

    private fun SafeClientEvent.sendPos(point: Vec3, onGround: Boolean) {
        // The route was checked at the spoofed positions. Local collision flags
        // describe the original burrow and must not be attached to this movement.
        connection.send(Pos(point.x, point.y, point.z, onGround, false))
    }

    private fun SafeClientEvent.place(
        placement: Placement,
        hit: Hit,
        oldSlot: Int,
        pendingSupport: Boolean,
        activePos: Vec3
    ): Boolean {
        val slot = placement.material.slot
        val swapped = slot != oldSlot
        // Hotbar items are a plain selection change; only inventory slots need
        // the container SWAP predicted by HotbarManager.
        val useInventorySwap = inventory.value && slot >= 9
        if (swapped) {
            if (useInventorySwap) {
                if (!HotbarManager.run { inventorySwap(slot, oldSlot) }) return false
            } else {
                if (slot !in 0..8) return false
                HotbarManager.run { doSwap(slot) }
            }
        }
        try {
            if (rotate.value != RotateMode.None) {
                val eye = activePos.add(0.0, player.getEyeHeight(player.pose).toDouble(), 0.0)
                val angle = RotationUtils.getRotationToVec2f(eye, hit.point)
                // Keep the rotation packet at our last spoofed position instead of
                // undoing the escape movement with the local position.
                if (grimRotation.value) {
                    connection.send(
                        PosRot(activePos.x, activePos.y, activePos.z, angle.x, angle.y, false, false)
                    )
                } else {
                    connection.send(Rot(angle.x, angle.y, false, false))
                }
            }
            val hitResult = BlockHitResult(hit.point, hit.side, hit.support, false)
            val accepted = placeBlock(
                hitResult,
                InteractionHand.MAIN_HAND,
                rotate = false,
                packet = packetPlace.value || pendingSupport,
                sneak = false,
                swing = true,
                renderPos = placement.pos,
                sound = false
            )
            if (accepted && sound.value) {
                world.playSound(
                    player,
                    placement.pos,
                    SoundEvents.STONE_PLACE,
                    SoundSource.BLOCKS,
                    1.0f,
                    0.8f
                )
            }
            return accepted
        } finally {
            if (swapped) {
                if (useInventorySwap) {
                    HotbarManager.run { inventorySwap(slot, oldSlot, restore = true) }
                    if (CombatSystem.inventorySync &&
                        mc.gui.screen() == null &&
                        player.containerMenu === player.inventoryMenu &&
                        player.containerMenu.carried.isEmpty
                    ) {
                        connection.send(ServerboundContainerClosePacket(player.containerMenu.containerId))
                    }
                } else {
                    HotbarManager.run { doSwap(oldSlot) }
                }
            }
        }
    }

    private data class Material(val block: Block, val slot: Int)
    private data class Hit(val support: BlockPos, val side: Direction, val point: Vec3)
    private data class Placement(val pos: BlockPos, val material: Material)
    private data class Plan(val origin: Vec3, val path: List<Vec3>, val placements: List<Placement>)
    private enum class RotateMode { Normal, None }

    private val dropCandidates = doubleArrayOf(0.0, -0.8, -1.05)

    private const val ATTACK_DELAY = 200L
    private const val ATTACK_RANGE = 3.0
    private const val MINING_TIMEOUT = 4000L
}
