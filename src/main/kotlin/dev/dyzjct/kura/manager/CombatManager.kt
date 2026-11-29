package dev.dyzjct.kura.manager

import dev.dyzjct.kura.util.time.TickTimer
import dev.dyzjct.kura.util.combat.CalcContext
import dev.dyzjct.kura.util.combat.CrystalUtils.canPlaceCrystal
import dev.dyzjct.kura.util.combat.DamageReduction
import dev.dyzjct.kura.util.combat.MotionTracker
import dev.dyzjct.kura.util.concurrent.defaultScope
import dev.dyzjct.kura.util.concurrent.isActiveOrFalse
import dev.dyzjct.kura.util.concurrent.onMainThreadSafe
import dev.dyzjct.kura.util.math.distanceSqTo
import dev.dyzjct.kura.util.math.toBlockPos
import dev.dyzjct.kura.util.math.toVec3d
import dev.dyzjct.kura.util.player.updateController
import com.google.common.collect.MapMaker
import dev.dyzjct.kura.event.eventbus.*
import dev.dyzjct.kura.event.events.*
import dev.dyzjct.kura.event.events.entity.EntityEvent
import dev.dyzjct.kura.module.modules.client.CombatSystem
import dev.dyzjct.kura.module.modules.crystal.CrystalDamage
import dev.dyzjct.kura.module.modules.crystal.CrystalHelper.setAndAdd
import dev.dyzjct.kura.util.extension.fastFloor
import it.unimi.dsi.fastutil.ints.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.boss.enderdragon.EndCrystal
import net.minecraft.network.protocol.game.*
import net.minecraft.sounds.SoundSource
import net.minecraft.sounds.SoundEvents
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.sqrt

object CombatManager : AlwaysListening {

    // One published snapshot for the combat modules; only HolePush owns its lifecycle.
    @Volatile
    internal var holePush: HolePushState? = null

    internal data class HolePushState(
        val protectedBlocks: Set<BlockPos>, val reserved: Set<BlockPos>, val preAttack: PushTarget? = null
    )

    internal data class PushTarget(
        val enemy: Player,
        val destPos: Vec3,
        val destBox: AABB,
        val fromBox: AABB,
        val states: Map<BlockPos, BlockState>,
        val piston: BlockPos,
        val head: BlockPos,
        val facing: Direction,
        val placedAtMs: Long,
        val preferredCrystalBase: BlockPos?
    )

    internal fun protectsFromMining(pos: BlockPos): Boolean =
        holePush?.protectedBlocks?.contains(pos) == true

    private val damageReductionTimer = TickTimer()
    private val damageReductions = MapMaker().weakKeys().makeMap<LivingEntity, DamageReduction>()
    private val hurtTimeMap = Int2LongMaps.synchronize(Int2LongOpenHashMap()).apply { defaultReturnValue(-1L) }
    private val healthMap = Int2FloatMaps.synchronize(Int2FloatOpenHashMap()).apply { defaultReturnValue(Float.NaN) }

    var target: LivingEntity? = null
        get() {
            val current = field
            if (current != null && (!current.isAlive || current.isRemoved ||
                    current === Minecraft.getInstance().player ||
                    current is Player && FriendManager.isTeammate(current))) {
                field = null
            }

            return field
        }
        set(value) {
            if (value != field) {
                CombatEvent.UpdateTarget(field, value).post()
                field = value
            }
        }
    var targetList = emptySet<LivingEntity>()

    var trackerSelf: MotionTracker? = null; private set
    var trackerTarget: MotionTracker? = null

    var contextSelf: CalcContext? = null; private set
    var contextTarget: CalcContext? = null; private set

    private val crystalTimer = TickTimer()
    private val removeTimer = TickTimer()

    private var placeJob: Job? = null
    private var crystalJob: Job? = null

    private val placeMap0 = ConcurrentHashMap<BlockPos, CrystalDamage>()
    private val crystalMap0 = MapMaker().weakKeys().makeMap<EndCrystal, CrystalDamage>()
    val placeMap: Map<BlockPos, CrystalDamage>
        get() = placeMap0
    val crystalMap: Map<EndCrystal, CrystalDamage>
        get() = crystalMap0

    var placeList = emptyList<CrystalDamage>(); private set
    var crystalList = emptyList<Pair<EndCrystal, CrystalDamage>>(); private set

    private const val PLACE_RANGE = 6
    private const val PLACE_RANGE_SQ = 36.0
    private const val CRYSTAL_RANGE_SQ = 144.0

    private const val MAX_RANGE_SQ = 256.0

    fun onInit() {
        safeEventListener<PacketEvents.Receive>(114514) { event ->
            when (event.packet) {
                is ClientboundSoundPacket -> {
                    if (event.packet.source != SoundSource.BLOCKS) return@safeEventListener
                    if (event.packet.sound != SoundEvents.GENERIC_EXPLODE) return@safeEventListener
                    val list = crystalList.asSequence()
                        .map(Pair<EndCrystal, CrystalDamage>::first)
                        .filter { it.distanceSqTo(event.packet.x, event.packet.y, event.packet.z) <= 144.0 }
                        .toList()

                    if (list.isNotEmpty()) {
                        onMainThreadSafe {
                            list.forEach {
                                world.removeEntity(it.id, Entity.RemovalReason.KILLED)
                            }
                        }
                    }
                    CrystalSetDeadEvent(event.packet.x, event.packet.y, event.packet.z, list).post()
                }

                is ClientboundHurtAnimationPacket -> {
                    hurtTimeMap[event.packet.id()] = System.currentTimeMillis()
                }

                is ClientboundEntityEventPacket -> {
                    when (event.packet.eventId.toInt()) {
                        3 -> {
                            (event.packet.getEntity(world) as? LivingEntity)?.let {
                                EntityEvent.Death(it).post()
                            }
                            if (event.packet.entityId == target?.id) {
                                target = null
                            }
                        }

                        2, 33, 36, 37 -> {
                            hurtTimeMap[event.packet.entityId] = System.currentTimeMillis()
                        }
                    }
                }

                is ClientboundRemoveEntitiesPacket -> {
                    event.packet.entityIds.forEach {
                        if (it == target?.id) target = null
                        hurtTimeMap.remove(it)
                        healthMap.remove(it)
                    }
                }
            }
        }

        listener<WorldEvent.Unload> {
            holePush = null
        }
        listener<ConnectionEvent.Disconnect> {
            holePush = null
            damageReductions.clear()
            hurtTimeMap.clear()
            healthMap.clear()

            target = null
            targetList = emptySet()

            trackerSelf = null
            trackerTarget = null

            contextSelf = null
            contextTarget = null

            placeMap0.clear()
            crystalMap0.clear()

            placeList = emptyList()
            crystalList = emptyList()
        }

        safeEventListener<WorldEvent.Entity.Add> { event ->
            when (event.entity) {
                is LocalPlayer -> {
                    damageReductions[event.entity] = DamageReduction(event.entity)
                }

                is EndCrystal -> {
                    val distSq = event.entity.distanceSqTo(player.eyePosition)
                    if (distSq > CRYSTAL_RANGE_SQ) return@safeEventListener
                    val crystalPos = BlockPos(
                        event.entity.x.fastFloor(),
                        event.entity.y.fastFloor() - 1,
                        event.entity.z.fastFloor()
                    )
                    getCrystalDamage(crystalPos)?.let {
                        CrystalSpawnEvent(event.entity.id, it).post()
                    }
                    val contextSelf = contextSelf ?: return@safeEventListener
                    val contextTarget = contextTarget

                    defaultScope.launch {
                        val blockPos = event.entity.blockPosition()
                        val mutableBlockPos = BlockPos.MutableBlockPos()
                        val crystalDamage = placeMap0.computeIfAbsent(blockPos) {
                            calculateDamage(
                                contextSelf,
                                contextTarget,
                                mutableBlockPos,
                                blockPos.toVec3d(0.5, 1.0, 0.5),
                                blockPos,
                                sqrt(distSq)
                            )
                        }

                        crystalMap0[event.entity] = crystalDamage
                    }
                }
            }
        }

        listener<WorldEvent.Entity.Remove> {
            when (it.entity) {
                is LivingEntity -> {
                    damageReductions.remove(it.entity)
                }

                is EndCrystal -> {
                    crystalMap0.remove(it.entity)
                }
            }

            if (it.entity === target) target = null
            hurtTimeMap.remove(it.entity.id)
            healthMap.remove(it.entity.id)
        }

        safeParallelListener<TickEvent.Post> {
            CombatManager.trackerSelf = null

            val targetTracker = trackerTarget
            if (targetTracker != null && FriendManager.isTeammate(targetTracker.entity)) {
                trackerTarget = null
            } else {
                targetTracker?.tick()
            }
        }

        safeEventListener<RunGameLoopEvent.Tick>(Int.MAX_VALUE) {
            val flag1 = damageReductionTimer.tickAndReset(2)
            val flag2 = crystalTimer.tickAndReset(2)

            if (flag1 || flag2) {
                playerController.updateController()

                if (flag1) {
                    EntityManager.players.forEach {
                        damageReductions[it] = DamageReduction(it)
                    }
                    target?.let {
                        damageReductions[it] = DamageReduction(it)
                    }
                }

                if (flag2) {
                    updateCrystalDamage()
                }
            }
        }
    }

    fun getCrystalDamage(crystal: EndCrystal) =
        crystalMap0[crystal] ?: getCrystalDamage(crystal.blockPosition())

    fun getCrystalDamage(blockPos: BlockPos) =
        contextSelf?.let { contextSelf ->
            placeMap0.computeIfAbsent(blockPos) {
                val crystalPos = blockPos.toVec3d(0.5, 1.0, 0.5)
                val dist = contextSelf.entity.eyePosition.distanceTo(crystalPos)
                calculateDamage(contextSelf, contextTarget, BlockPos.MutableBlockPos(), crystalPos, it, dist)
            }
        }

    fun getDamageReduction(entity: LivingEntity) =
        damageReductions[entity]

    fun getHurtTime(entity: LivingEntity): Long {
        synchronized(hurtTimeMap) {
            var hurtTime = hurtTimeMap[entity.id]

            if (hurtTime == -1L) {
                val hurtTimeTicks = entity.hurtTime
                if (hurtTimeTicks != 0) {
                    hurtTime = System.currentTimeMillis() - hurtTimeTicks * 50L
                    hurtTimeMap[entity.id] = hurtTime
                }
            }

            return hurtTime
        }
    }

    private fun SafeClientEvent.updateCrystalDamage() {
        val flag1 = !placeJob.isActiveOrFalse
        val flag2 = !crystalJob.isActiveOrFalse

        if (flag1 || flag2) {
            val contextSelf = CalcContext(this, player, player.position())

            val target = target
            val contextTarget = target?.let {
                val predictPos = if (it is Player && !FriendManager.isTeammate(it)) {
                    EnemyBehaviorManager.predictPos(it, CombatSystem.predictTicks)
                } else {
                    trackerTarget
                        ?.takeIf { t -> t.entity === it && !FriendManager.isTeammate(it) }
                        ?.calcPosAhead(CombatSystem.predictTicks) ?: it.position()
                }
                CalcContext(this, it, predictPos)
            }

            val remove = removeTimer.tickAndReset(100)

            CombatManager.contextSelf = contextSelf
            CombatManager.contextTarget = contextTarget

            if (flag1) {
                placeJob = defaultScope.launch {
                    updatePlaceMap(contextSelf, contextTarget, remove)
                    updatePlaceList()
                }
            }
            if (flag2) {
                crystalJob = defaultScope.launch {
                    updateCrystalMap(contextSelf, contextTarget, remove)
                    updateCrystalList()
                }
            }
        }

        damageReductionTimer.reset(2 / -4)
    }

    private fun SafeClientEvent.updatePlaceMap(contextSelf: CalcContext, contextTarget: CalcContext?, remove: Boolean) {
        val eyePos = player.eyePosition
        val flooredPos = player.position()
        val mutableBlockPos = BlockPos.MutableBlockPos()

        placeMap0.values.removeIf { crystalDamage ->
            remove && (crystalDamage.crystalPos.distanceToSqr(eyePos) > MAX_RANGE_SQ
                    || !canPlaceCrystal(crystalDamage.blockPos, null)
                    || contextTarget != null
                    && (crystalDamage.crystalPos.distanceToSqr(contextTarget.predictPos) > MAX_RANGE_SQ
                    || !contextTarget.checkColliding(crystalDamage.crystalPos)))
        }

        placeMap0.replaceAll { blockPos, crystalDamage ->
            calculateDamage(
                contextSelf,
                contextTarget,
                mutableBlockPos,
                blockPos.toVec3d(0.5, 1.0, 0.5),
                blockPos,
                eyePos.distanceTo(crystalDamage.crystalPos)
            )
        }

        val blockPos = BlockPos.MutableBlockPos()

        for (x in -PLACE_RANGE..PLACE_RANGE) {
            for (y in -PLACE_RANGE..PLACE_RANGE) {
                for (z in -PLACE_RANGE..PLACE_RANGE) {
                    blockPos.setAndAdd(flooredPos.toBlockPos(), x, y, z)
                    if (blockPos.y !in 0..255) continue

                    val crystalX = blockPos.x + 0.5
                    val crystalY = blockPos.y + 1.0
                    val crystalZ = blockPos.z + 0.5

                    val distSq = eyePos.distanceSqTo(crystalX, crystalY, crystalZ)
                    if (distSq > PLACE_RANGE_SQ) continue
                    if (placeMap0.containsKey(blockPos)) continue
                    if (!canPlaceCrystal(blockPos, null)) continue

                    val crystalPos = Vec3(crystalX, crystalY, crystalZ)
                    if (contextTarget != null) {
                        if (contextTarget.predictPos.distanceToSqr(crystalPos) > CRYSTAL_RANGE_SQ) continue
                        if (!contextTarget.checkColliding(crystalPos)) continue
                    }

                    val immutablePos = blockPos.immutable()
                    placeMap0[immutablePos] = calculateDamage(
                        contextSelf,
                        contextTarget,
                        mutableBlockPos,
                        crystalPos,
                        immutablePos,
                        sqrt(distSq)
                    )
                }
            }
        }
    }

    private fun SafeClientEvent.updateCrystalMap(
        contextSelf: CalcContext,
        contextTarget: CalcContext?,
        remove: Boolean
    ) {
        val eyePos = player.eyePosition
        val mutableBlockPos = BlockPos.MutableBlockPos()

        if (remove) {
            crystalMap0.keys.removeIf {
                it.distanceSqTo(eyePos) > MAX_RANGE_SQ
            }
        }

        crystalMap0.replaceAll { _, crystalDamage ->
            placeMap0.computeIfAbsent(crystalDamage.blockPos) {
                calculateDamage(
                    contextSelf,
                    contextTarget,
                    mutableBlockPos,
                    it.toVec3d(0.5, 1.0, 0.5),
                    it,
                    eyePos.distanceTo(crystalDamage.crystalPos)
                )
            }
        }

        for (entity in EntityManager.entity) {
            if (!entity.isAlive) continue
            if (entity !is EndCrystal) continue

            val distSq = entity.distanceSqTo(eyePos)
            if (distSq > CRYSTAL_RANGE_SQ) continue

            crystalMap0.computeIfAbsent(entity) {
                placeMap0.computeIfAbsent(entity.blockPosition()) {
                    calculateDamage(
                        contextSelf,
                        contextTarget,
                        mutableBlockPos,
                        it.toVec3d(0.5, 1.0, 0.5),
                        it,
                        sqrt(distSq)
                    )
                }
            }
        }
    }

    private fun calculateDamage(
        contextSelf: CalcContext,
        contextTarget: CalcContext?,
        mutableBlockPos: BlockPos.MutableBlockPos,
        crystalPos: Vec3,
        blockPos: BlockPos,
        distance: Double
    ): CrystalDamage {
        val selfDamage = max(
            contextSelf.calcDamage(crystalPos, true, mutableBlockPos),
            contextSelf.calcDamage(crystalPos, false, mutableBlockPos)
        )
        val targetDamage = contextTarget?.calcDamage(crystalPos, true, mutableBlockPos) ?: 0.0f
        return CrystalDamage(
            crystalPos,
            blockPos,
            selfDamage,
            targetDamage,
            distance,
            contextSelf.currentPos.distanceTo(crystalPos)
        )
    }

    private fun updatePlaceList() {
        placeList = placeMap.values
            .sortedByDescending { it.targetDamage }
    }

    private fun updateCrystalList() {
        crystalList = crystalMap.entries
            .map { it.toPair() }
            .sortedByDescending { it.second.targetDamage }
    }
}
