package dev.dyzjct.kura.module.modules.combat

import dev.dyzjct.kura.util.math.toVec3dCenter
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.event.eventbus.listener
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.event.events.ConnectionEvent
import dev.dyzjct.kura.event.events.TickEvent
import dev.dyzjct.kura.event.events.WorldEvent
import dev.dyzjct.kura.manager.FriendManager
import dev.dyzjct.kura.manager.HotbarManager.findItemSlot
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.module.modules.client.CombatSystem
import dev.dyzjct.kura.module.modules.combat.HoleMiner.doHoleMine
import dev.dyzjct.kura.module.modules.player.PacketMine
import dev.dyzjct.kura.util.interfaces.Wrapper.mc
import dev.dyzjct.kura.util.world.getPlacementHit
import dev.dyzjct.kura.util.world.isPlaceable
import dev.dyzjct.kura.util.world.placeBlock
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Items
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.core.Direction
import java.util.UUID

object LogTrap : Module(name = "LogTrap", category = Category.COMBAT) {
    private val targetRange by dsetting("TargetRange", 8.0, 1.0, 12.0)
    private val placeDelay by isetting("PlaceDelay", 50, 0, 200)
    private val multiPlace by isetting("MultiPlace", 2, 1, 4)
    private val placeRange by dsetting("PlaceRange", 4.5, 1.0, 6.0)
    private val support by isetting("Support", 2, 0, 3)
    private val retryDelay by isetting("RetryDelay", 250, 50, 500)
    private val timeout by isetting("Timeout", 15, 1, 60)
    private val multitask by bsetting("Multitask", true)

    private data class Tracked(val entity: Player, val seenAt: Long)
    private data class Trap(val targetPos: BlockPos, val positions: List<BlockPos>, val box: AABB, val expiresAt: Long)

    private val tracked = mutableMapOf<UUID, Tracked>()
    private val traps = linkedMapOf<UUID, Trap>()
    private val pending = mutableMapOf<BlockPos, Long>()
    private var sessionWorld: ClientLevel? = null
    @Volatile private var session = 0L
    private var nextBatchAt = 0L

    override fun onEnable() {
        reset()
        sessionWorld = mc.level
    }

    override fun onDisable() = reset()

    init {
        listener<ConnectionEvent.Disconnect> { reset() }
        listener<WorldEvent.Unload> { reset() }
        onPacketReceive { event ->
            val packet = event.packet
            if (packet !is ClientboundPlayerInfoRemovePacket && packet !is ClientboundPlayerInfoUpdatePacket) return@onPacketReceive
            val expectedSession = session
            // Queue before vanilla removes the entity; access caches only on the client thread.
            mc.execute {
                if (!isEnabled || mc.level !== world || mc.player !== player ||
                    sessionWorld !== world || session != expectedSession || event.cancelled) return@execute
                when (packet) {
                    is ClientboundPlayerInfoRemovePacket -> {
                        val now = System.currentTimeMillis()
                        for (id in packet.profileIds) {
                            val target = tracked.remove(id) ?: continue
                            if (now - target.seenAt > 1000L || !validTarget(target.entity)) continue
                            val head = target.entity.blockPosition().above()
                            traps[id] = Trap(
                                target.entity.blockPosition(), listOf(head) + Direction.Plane.HORIZONTAL.map { head.relative(it) },
                                target.entity.boundingBox, now + timeout * 1000L
                            )
                        }
                    }
                    is ClientboundPlayerInfoUpdatePacket -> if (ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER in packet.actions()) {
                        for (entry in packet.newEntries()) {
                            val id = entry.profile()?.id ?: continue
                            traps.remove(id)
                            tracked.remove(id)
                        }
                    }
                }
            }
        }
        safeEventListener<TickEvent.Pre> {
            if (mc.level !== world || mc.player !== player) {
                reset()
                return@safeEventListener
            }
            if (sessionWorld !== world) {
                reset()
                sessionWorld = world
            }
            val now = System.currentTimeMillis()
            tracked.entries.removeIf { now - it.value.seenAt > 1000L || !validTarget(it.value.entity) }
            for (target in world.players().filter { it.isAlive && validTarget(it) }
                .sortedBy { player.distanceToSqr(it) }.take(CombatSystem.maxTargets)) {
                tracked[target.uuid] = Tracked(target, now)
            }
            traps.entries.removeIf { now >= it.value.expiresAt }
            pending.entries.removeIf { now >= it.value || !world.getBlockState(it.key).canBeReplaced() }
            getMineTarget()?.let { targetPos ->
                if (!PacketMine.isEnabled) PacketMine.enable()
                doHoleMine(targetPos)
            }
            place(now)
        }
    }

    private fun reset() {
        session++
        tracked.clear()
        traps.clear()
        pending.clear()
        sessionWorld = null
        nextBatchAt = 0L
    }

    // Removed entities still describe a logout; health excludes actual deaths.
    private fun SafeClientEvent.validTarget(entity: Player): Boolean =
        entity !== player && entity.level() === world && entity.health > 0f && !entity.isRemoved &&
            !entity.isSpectator && !FriendManager.isTeammate(entity) &&
            player.distanceTo(entity) <= targetRange

    internal fun SafeClientEvent.getMineTarget(): BlockPos? {
        if (!isEnabled || sessionWorld !== world || !player.isAlive || player.isSpectator ||
            (!multitask && player.isUsingItem)) return null
        val now = System.currentTimeMillis()
        return traps.entries.asSequence()
            .filter { now < it.value.expiresAt && world.getPlayerByUUID(it.key) == null }
            .map { it.value.targetPos }
            .filter { player.distanceToSqr(it.toVec3dCenter()) <= targetRange * targetRange }
            .minByOrNull { player.distanceToSqr(it.toVec3dCenter()) }
    }

    private fun isMining(pos: BlockPos): Boolean = PacketMine.isEnabled &&
        (PacketMine.blockData?.blockPos == pos || PacketMine.doubleData?.blockPos == pos)

    private fun SafeClientEvent.place(now: Long) {
        if (!isEnabled || !player.isAlive || player.isSpectator || (!multitask && player.isUsingItem) ||
            now < nextBatchAt || traps.isEmpty() || findItemSlot(Items.OBSIDIAN) == null) return
        val range = placeRange
        var sent = 0
        for ((id, trap) in traps) {
            if (now >= trap.expiresAt || world.getPlayerByUUID(id) != null) continue
            val plans = linkedSetOf<BlockPos>()
            for (pos in trap.positions) {
                supportPath(pos, range)?.let { plans.addAll(it) }
            }
            for (pos in plans) {
                if (sent >= multiPlace) return
                if (System.currentTimeMillis() >= trap.expiresAt) break
                if (!canPlace(pos)) continue
                if (placeBlock(pos, Items.OBSIDIAN, range = range)) {
                    val sentAt = System.currentTimeMillis()
                    pending[pos] = sentAt + retryDelay
                    nextBatchAt = sentAt + placeDelay
                    sent++
                }
            }
        }
    }

    private fun SafeClientEvent.canPlace(pos: BlockPos): Boolean =
        pos !in pending && !isMining(pos) && !world.isOutsideBuildHeight(pos) &&
            world.worldBorder.isWithinBounds(pos) && world.isPlaceable(pos) &&
            traps.values.none { pos !in it.positions && it.box.intersects(AABB(pos)) }

    private fun SafeClientEvent.supportPath(target: BlockPos, range: Double): List<BlockPos>? {
        val queue = ArrayDeque<List<BlockPos>>()
        val visited = hashSetOf(target)
        queue.addLast(listOf(target))
        while (queue.isNotEmpty()) {
            val path = queue.removeFirst()
            val pos = path.last()
            if (!canPlace(pos)) continue
            if (getPlacementHit(pos, range = range) != null) return path.asReversed()
            if (path.size > support) continue
            for (side in Direction.entries) {
                val next = pos.relative(side)
                if (visited.add(next)) queue.addLast(path + next)
            }
        }
        return null
    }
}
