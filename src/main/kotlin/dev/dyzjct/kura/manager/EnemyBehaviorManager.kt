package dev.dyzjct.kura.manager

import dev.dyzjct.kura.Kura
import dev.dyzjct.kura.event.eventbus.AlwaysListening
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.event.eventbus.listener
import dev.dyzjct.kura.event.events.ConnectionEvent
import dev.dyzjct.kura.event.events.PacketEvents
import dev.dyzjct.kura.event.events.TickEvent
import dev.dyzjct.kura.event.events.WorldEvent
import dev.dyzjct.kura.event.events.block.BlockBreakEvent
import dev.dyzjct.kura.module.modules.client.CombatSystem
import dev.dyzjct.kura.module.modules.client.PredictionChams
import dev.dyzjct.kura.module.modules.combat.AnchorAura
import dev.dyzjct.kura.module.modules.combat.HoleFiller
import dev.dyzjct.kura.util.combat.CrystalUtils
import dev.dyzjct.kura.util.world.hole.HoleSnapPathfinder
import dev.dyzjct.kura.util.world.hole.HoleSnapPathfinder.HolePath
import dev.dyzjct.kura.util.world.hole.HoleSnapPathfinder.TargetHole
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket
import net.minecraft.network.protocol.game.ClientboundExplodePacket
import net.minecraft.network.protocol.game.ClientboundHurtAnimationPacket
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.BlockItem
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.ServerExplosion
import net.minecraft.world.level.block.WebBlock
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.CollisionContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedDeque
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max

object EnemyBehaviorManager : AlwaysListening {
    enum class Intent { Unknown, ApproachingHole, InHole }

    enum class Model(val label: String) { Inertia("惯性"), KuraPath("Kura 路点"), NamidaNyx("Namida/Nyx"), FentanylDirect("Fentanyl 直奔") }

    data class Match(val samples: Int = 0, val errors: Map<Model, Double> = emptyMap(), val leaders: List<Model> = emptyList()) {
        val label get() = when {
            leaders.isEmpty() -> "未知"
            leaders.size == 1 && errors.size == 2 && leaders.first() != Model.Inertia -> "仅拟合: ${leaders.first().label}"
            leaders.size == 1 -> leaders.first().label
            else -> "相近: " + leaders.joinToString(" / ") { it.label }
        }
    }

    // Compare only simultaneous forecasts, never interpret a missing candidate as a loss.
    internal class ModelWindow {
        private val rows = ArrayDeque<Map<Model, Double>>()
        var match = Match(); private set
        fun clear() { if (rows.isNotEmpty()) { rows.clear(); match = Match() } }
        fun observe(errors: Map<Model, Double>) {
            if (errors.keys != rows.lastOrNull()?.keys) clear()
            if (errors.isEmpty()) return
            if (rows.size == 6) rows.removeFirst()
            rows.addLast(errors)
            val means = errors.keys.associateWith { m -> rows.sumOf { it.getValue(m) } / rows.size }
            val best = means.minBy { it.value }
            val leaders = if (rows.size < 3 || means.size < 2 || best.value > 0.09) emptyList() else means.keys.filter { m ->
                means.getValue(m) - best.value <= 0.035 || rows.count { it.getValue(m) - it.getValue(best.key) > 0.035 } < 2
            }
            match = Match(rows.size, means, leaders)
        }
    }

    private class Plan(val goal: Vec3?, val motion: Vec3, val speed: Double) {
        fun end(start: Vec3, ticks: Int, y: Double, extraSpeed: Double = 0.0) =
            goal?.let { directEndpoint(start, it, y, ticks, speed + extraSpeed) }
                ?: run {
                    val baseLen = motion.horizontalDistance()
                    val step = if (extraSpeed > 0.0 && baseLen > 0.03) {
                        val factor = (baseLen + extraSpeed) / baseLen
                        Vec3(motion.x * factor, 0.0, motion.z * factor)
                    } else {
                        motion
                    }
                    Vec3(start.x + step.x * ticks, y, start.z + step.z * ticks)
                }
    }

    enum class BurrowState { None, Possible, Overlapping }
    data class BurrowRead(val state: BurrowState = BurrowState.None, val cell: BlockPos? = null)

    data class Snapshot(
        val target: Player,
        val observedPos: Vec3,     // Latest network endpoint, not a render interpolation step
        val predictedPos: Vec3,    // Forecast at CombatSystem.predictTicks, NOT the eventual hole center
        val intent: Intent,
        val hole: TargetHole?,
        val waypoint: Vec3?,
        val predictionError: Double?, // Distance from the forecast issued forecastTicks ago
        val holeHits: Int,
        val resolvedCalls: Int,
        val advice: CombatAdvisor.Advice? = null,
        val match: Match = Match(),
        val netMoveGap: Int? = null,
        val interrupted: Boolean = false,
        val trajectory: List<Vec3> = emptyList(), // Network-space forecast for t+1 .. t+simHorizon
        val burrow: BurrowRead = BurrowRead(),
        val sampleTick: Int = target.tickCount,
        val forecastTicks: Int = CombatSystem.predictTicks,
        val boostSpeed: Double = 0.0,
        val motionSeed: Vec3 = Vec3.ZERO,
        val routeGoal: Vec3? = null,
        val routeSpeed: Double = 0.0
    )

    private data class ExplosionSignal(val center: Vec3, val radius: Double, val atMs: Long)

    @Volatile var current: Snapshot? = null
        private set
    private val tracks = ConcurrentHashMap<Int, Track>()
    private val snapshots = ConcurrentHashMap<Int, Snapshot>()
    private val pendingBoost = ConcurrentHashMap<Int, Double>()
    private val recentHurtMs = ConcurrentHashMap<Int, Long>()
    private val recentExplosions = ConcurrentLinkedDeque<ExplosionSignal>()

    private fun observedPosition(target: Player): Vec3 {
        val actual = target.position()
        val interp = target.interpolation
        if (interp.hasActiveInterpolation()) {
            val dest = interp.target()?.position()
            if (dest != null && dest.x.isFinite() && dest.y.isFinite() && dest.z.isFinite() &&
                dest.distanceToSqr(actual) <= 16.0 &&
                (dest != Vec3.ZERO || actual.lengthSqr() <= 0.01)
            ) {
                return dest
            }
        }
        val codec = target.positionCodec.base
        if (codec.x.isFinite() && codec.y.isFinite() && codec.z.isFinite() &&
            codec.distanceToSqr(actual) <= 1.0 &&
            (codec != Vec3.ZERO || actual.lengthSqr() <= 0.01)
        ) {
            return codec
        }
        return actual
    }

    private fun isSanePrediction(actual: Vec3, predicted: Vec3, ticks: Int): Boolean {
        if (!predicted.x.isFinite() || !predicted.y.isFinite() || !predicted.z.isFinite()) return false
        val maxDist = ticks.coerceAtLeast(1) * 1.5 + 3.0
        return predicted.distanceToSqr(actual) <= maxDist * maxDist
    }

    fun forTarget(target: Player): Snapshot? = snapshots[target.id]?.takeIf {
        val mc = Minecraft.getInstance()
        val self = mc.player ?: return@takeIf false
        it.target === target && target !== self && !FriendManager.isTeammate(target) &&
            target.level() === mc.level && target.isAlive && !target.isRemoved &&
            !target.isSpectator && abs(self.tickCount - it.sampleTick) <= 2
    }

    /**
     * Thread-safe unified position forecast using the same DamageBoost & hole-intent engine as PredictionChams.
     */
    fun predictPos(target: Player, ticks: Int = CombatSystem.predictTicks): Vec3 {
        val actual = target.position()
        if (ticks <= 0) return actual
        val snap = forTarget(target) ?: return actual
        val traj = snap.trajectory
        val predicted = if (traj.isEmpty()) snap.observedPos else traj[(ticks - 1).coerceAtMost(traj.lastIndex)]
        return if (isSanePrediction(actual, predicted, ticks)) predicted else actual
    }

    /**
     * Thread-safe tick-by-tick trajectory forecast (t+1 .. t+ticks).
     */
    fun predictTrajectory(target: Player, ticks: Int = CombatSystem.predictTicks): List<Vec3> {
        val actual = target.position()
        if (ticks <= 0) return emptyList()
        val snap = forTarget(target) ?: return List(ticks) { actual }
        val traj = snap.trajectory
        if (traj.isEmpty()) {
            val base = if (isSanePrediction(actual, snap.observedPos, ticks)) snap.observedPos else actual
            return List(ticks) { base }
        }
        return List(ticks) { i ->
            val p = traj[i.coerceAtMost(traj.lastIndex)]
            if (isSanePrediction(actual, p, i + 1)) p else actual
        }
    }

    fun predictBox(target: Player, ticks: Int = CombatSystem.predictTicks): AABB {
        val pos = predictPos(target, ticks)
        return target.boundingBox.move(pos.subtract(target.position()))
    }

    /**
     * Simulates DamageBoost movement after an explosion (used for follow-up damage checks like TotemKill).
     */
    fun SafeClientEvent.predictDamageBoostSamples(
        target: Player,
        explosion: Vec3,
        ticks: Int
    ): List<Pair<Vec3, AABB>> {
        val steps = ticks.coerceAtLeast(1)
        val snap = forTarget(target)
        val start = snap?.observedPos ?: target.position()
        val baseOffset = start.subtract(target.position())
        val startBox = target.boundingBox.move(baseOffset)

        val offset = target.eyePosition.subtract(explosion)
        val dist = offset.length()
        val exposure = ServerExplosion.getSeenPercent(explosion, target)
        val blastPower = (1.0 - dist / 12.0).coerceAtLeast(0.0) * exposure *
            (1.0 - target.getAttributeValue(Attributes.EXPLOSION_KNOCKBACK_RESISTANCE))
        val horizRatio = if (dist > 1e-4) hypot(offset.x, offset.z) / dist else 1.0
        val kbImpulse = 0.0

        val baseSpeed = baseMoveSpeedFor(target)
        val maxBoost = baseSpeed
        var simBoost = 0.0
        val canBoost = false

        val normalTravel = !target.isInWater && !target.isInLava && !target.isFallFlying && !target.abilities.flying &&
            !target.isPassenger && !target.onClimbable() && !target.hasEffect(MobEffects.LEVITATION)
        val paused = false
        if (paused) {
            return List(steps) { start to startBox }
        }

        val seed = snap?.motionSeed ?: Vec3(
            (target.x - target.xo).coerceIn(-0.6, 0.6),
            (target.y - target.yo).coerceIn(-0.5, 0.5),
            (target.z - target.zo).coerceIn(-0.6, 0.6)
        )
        val routeGoal: Vec3? = null
        val routeSpeed = snap?.routeSpeed ?: baseSpeed
        val boostHurtThreshold = 9
        val boostDecay = 1.0

        val points = simulateBoosted(
            start = start,
            seed = seed,
            gravity = 0.0,
            slowFall = false,
            steps = steps,
            motionDecay = 1.0,
            stepBoost = { stepIdx ->
                val hurtOk = (10 - stepIdx) >= boostHurtThreshold
                val add = if (canBoost && hurtOk && simBoost > MIN_BOOST_THRESHOLD) {
                    simBoost.coerceAtMost(maxBoost)
                } else {
                    0.0
                }
                simBoost *= boostDecay
                if (simBoost < MIN_BOOST_THRESHOLD) simBoost = 0.0
                add
            },
            steer = { at, drift, addBoost ->
                if (routeGoal != null) {
                    directEndpoint(at, routeGoal, at.y, 1, routeSpeed + addBoost).subtract(at)
                } else {
                    applyHorizontalBoost(drift, addBoost)
                }
            },
            baseSteer = { at, drift ->
                if (routeGoal != null) {
                    directEndpoint(at, routeGoal, at.y, 1, routeSpeed).subtract(at)
                } else {
                    drift
                }
            },
            clip = { at, step ->
                val atBox = startBox.move(at.subtract(start))
                val full = atBox.move(step)
                val horiz = atBox.move(step.x, 0.0, step.z)
                val vert = atBox.move(0.0, step.y, 0.0)
                when {
                    world.noCollision(target, full) -> step
                    world.noCollision(target, horiz) -> Vec3(step.x, 0.0, step.z)
                    world.noCollision(target, vert) -> Vec3(0.0, step.y, 0.0)
                    else -> Vec3.ZERO
                }
            }
        )

        return points.map { pos -> pos to startBox.move(pos.subtract(start)) }
    }

    private val needsAdvice get() = PredictionChams.isEnabled && PredictionChams.showSelfMove

    private val needsTracking: Boolean
        get() = PredictionChams.isEnabled ||
            (AnchorAura.isEnabled && AnchorAura.predictEnabled) ||
            (HoleFiller.isEnabled && HoleFiller.predictEnabled) ||
            CombatManager.target is Player

    private fun clearAll() {
        tracks.clear()
        snapshots.clear()
        pendingBoost.clear()
        recentHurtMs.clear()
        recentExplosions.clear()
        current = null
    }

    fun onInit() {
        listener<WorldEvent.Unload> { clearAll() }
        listener<ConnectionEvent.Disconnect> { clearAll() }

        listener<PacketEvents.Receive>(Int.MAX_VALUE) { event ->
            if (!needsTracking) return@listener
            val nowMs = System.currentTimeMillis()
            when (val packet = event.packet) {
                is ClientboundSetEntityMotionPacket -> {
                    val selfId = Minecraft.getInstance().player?.id
                    if (packet.id() != selfId) {
                        val m = packet.movement()
                        val horiz = hypot(m.x, m.z)
                        if (horiz > MIN_BOOST_THRESHOLD) {
                            pendingBoost.merge(packet.id(), horiz) { old, incoming -> max(old, incoming) }
                        }
                    }
                }

                is ClientboundExplodePacket -> {
                    recentExplosions.addLast(ExplosionSignal(packet.center(), packet.radius().toDouble(), nowMs))
                    while (recentExplosions.size > 16) recentExplosions.pollFirst()
                }

                is ClientboundHurtAnimationPacket -> {
                    recentHurtMs[packet.id()] = nowMs
                }

                is ClientboundDamageEventPacket -> {
                    recentHurtMs[packet.entityId()] = nowMs
                }
            }
        }

        listener<BlockBreakEvent> { event ->
            val state = current?.let { tracks[it.target.id] } ?: return@listener
            if (needsAdvice && event.breakerID == state.target.id &&
                state.target.level() === Minecraft.getInstance().level) state.observeBreak(event)
        }

        listener<TickEvent.Post>(101) { // Publish before HolePush (100) and the recorder (-100).
            val mc = Minecraft.getInstance()
            val self = mc.player
            val world = mc.level
            val nowMs = System.currentTimeMillis()
            while (true) {
                val first = recentExplosions.peekFirst() ?: break
                if (nowMs - first.atMs > 200L) recentExplosions.pollFirst() else break
            }

            if (!needsTracking || self == null || world == null) {
                if (tracks.isNotEmpty() || current != null || pendingBoost.isNotEmpty() || recentHurtMs.isNotEmpty() || recentExplosions.isNotEmpty()) {
                    clearAll()
                }
                return@listener
            }

            val primaryRange = maxOf(
                if (AnchorAura.isEnabled) AnchorAura.targetRangeValue else 0.0,
                if (HoleFiller.isEnabled) HoleFiller.trackingRange else 0.0,
                8.0
            )
            val trackingRange = maxOf(primaryRange, 16.0)
            val trackingRangeSq = trackingRange * trackingRange
            val primaryRangeSq = primaryRange * primaryRange

            val enemies = world.players().filter {
                it !== self && it.id != self.id && it.uuid != self.uuid &&
                    it.level() === world && it.isAlive && !it.isRemoved && !it.isSpectator &&
                    self.distanceToSqr(it) <= trackingRangeSq && !FriendManager.isTeammate(it)
            }

            if (enemies.isEmpty()) {
                if (tracks.isNotEmpty() || current != null) clearAll()
                return@listener
            }

            val activeIds = HashSet<Int>(enemies.size * 2)
            var primaryTarget: Player? = null
            var primaryDistSq = primaryRangeSq
            for (enemy in enemies) {
                activeIds.add(enemy.id)
                val distSq = self.distanceToSqr(enemy)
                if (distSq <= primaryDistSq) {
                    primaryDistSq = distSq
                    primaryTarget = enemy
                }
            }

            tracks.keys.retainAll(activeIds)
            snapshots.keys.retainAll(activeIds)
            pendingBoost.keys.retainAll(activeIds)
            recentHurtMs.keys.retainAll(activeIds)

            val simHorizon = CombatSystem.predictTicks.coerceIn(0, 20)

            val clientTick = self.tickCount
            for (enemy in enemies) {
                val isPrimary = enemy === primaryTarget
                val state = tracks[enemy.id]?.takeIf { it.target === enemy }
                    ?: Track(enemy, clientTick).also { tracks[enemy.id] = it }
                if (state.tick != clientTick || snapshots[enemy.id] == null) {
                    runCatching {
                        state.update(isPrimary, simHorizon, clientTick)
                    }.onSuccess { snap ->
                        snapshots[enemy.id] = snap
                    }.onFailure { err ->
                        Kura.logger.error("EnemyBehaviorManager update failed for ${enemy.name.string}", err)
                    }
                }
            }

            current = primaryTarget?.let { snapshots[it.id] }
        }
    }

    private const val DIRECT_SPEED = 0.2873
    private const val MIN_BOOST_THRESHOLD = 0.01

    private class Track(val target: Player, initialTick: Int) {
        var tick = -1
        private var lastPos = observedPosition(target)
        private var lastMove = initialTick
        private var velocity = Vec3.ZERO
        private var netStep: Vec3? = null
        private var stillTicks = 0
        private var lastSwing = -100
        private var wasSwinging = false
        private var lastHurt = target.hurtTime
        private var boostSpeed = 0.0
        private var normalHorizSpeed = DIRECT_SPEED
        private var lastBoostSuppressUntilTick = -100
        private var path: HolePath? = null
        private var direct: TargetHole? = null
        private var resistant: TargetHole? = null
        private var plans: Map<Model, Plan> = emptyMap()
        private val window = ModelWindow()
        private var directEvidence = 0
        private var waypoint = 0
        private var searchAfter = 0
        private var evidence = 0
        private val forecasts = HashMap<Int, Vec3>()
        private val review = HoleReview()
        private var mining: BlockPos? = null
        private var lastBreak = 0
        private var adviseAfter = 0
        private var selfCell: BlockPos? = null
        private var advice: CombatAdvisor.Advice? = null

        fun observeBreak(event: BlockBreakEvent) {
            val next = if (event.progress in 0..9) event.blockPos else if (mining == event.blockPos) null else return
            if (next != mining) adviseAfter = 0
            mining = next
            lastBreak = Minecraft.getInstance().player?.tickCount ?: target.tickCount
        }

        fun update(isPrimary: Boolean, simHorizon: Int, now: Int): Snapshot {
            val nowMs = System.currentTimeMillis()
            val pos = observedPosition(target)
            val delta = pos.subtract(lastPos)
            val moved = delta.lengthSqr() > 1.0e-8
            val gap = now - lastMove
            val world = target.level()

            val packetBoost = pendingBoost.remove(target.id) ?: 0.0
            val recentHurtPacket = recentHurtMs.remove(target.id)?.let { nowMs - it <= 250L } == true
            val hurtTriggered = target.hurtTime > lastHurt || recentHurtPacket
            val kbPacketArrived = packetBoost > MIN_BOOST_THRESHOLD

            var explosionBoost = 0.0
            if (false && !kbPacketArrived && (hurtTriggered || recentExplosions.isNotEmpty())) {
                val eye = target.eyePosition
                val kbResist = target.getAttributeValue(Attributes.EXPLOSION_KNOCKBACK_RESISTANCE)
                for (exp in recentExplosions) {
                    if (nowMs - exp.atMs > 150L) continue
                    val offset = eye.subtract(exp.center)
                    val dist = offset.length()
                    val diameter = (exp.radius * 2.0).coerceAtLeast(1.0)
                    if (dist < diameter && dist > 1e-4) {
                        val impact = (1.0 - dist / diameter).coerceAtLeast(0.0)
                        val horizRatio = hypot(offset.x, offset.z) / dist
                        val est = impact * (1.0 - kbResist) * horizRatio
                        if (est > explosionBoost) explosionBoost = est
                    }
                }
            }

            val kbImpulse = max(packetBoost, explosionBoost)
            if (kbPacketArrived || hurtTriggered) {
                lastBoostSuppressUntilTick = now + 3
            }

            val baseSpeed = baseMoveSpeedFor(target)
            val box = target.boundingBox.move(pos.subtract(target.position()))
            val inLiquidOrWeb = target.isInWater || target.isInLava || isInWeb(world, box)

            if (boostSpeed > 0.0) {
                boostSpeed = 0.0
            }

            // DamageBoost keeps the opponent moving along their own travel/hole path instead of interrupting it.
            val maxNormalDist = 2.5 * gap.coerceIn(1, 3)
            val teleportOrDiscontinuity = delta.lengthSqr() > maxNormalDist * maxNormalDist || (tick >= 0 && now != tick + 1)
            val interrupted = teleportOrDiscontinuity || hurtTriggered
            tick = now
            lastHurt = target.hurtTime

            val underfoot = BlockPos.containing(pos.add(0.0, 0.25, 0.0))
            val standing = (HoleSnapPathfinder.findHoleAt(world, pos, true) ?:
                directHoleAt(world, underfoot, underfoot.y))?.takeIf {
                target.onGround() && abs(pos.y - it.center.y) < 0.25
            }

            val holePredictEnabled = false
            val invalidPath = !holePredictEnabled || path?.let {
                val refreshed = HoleSnapPathfinder.findHoleContaining(world, it.target.origin, true)
                refreshed == null || refreshed.center != it.target.center || refreshed.isPartiallyTrapped ||
                    occupied(it.target) || !HoleSnapPathfinder.isPathStillClear(world, it, waypoint)
            } == true
            val reset = interrupted || gap > 5 || standing != null
            val invalidDirect = !holePredictEnabled || direct?.let {
                occupied(it) || directHoleAt(world, it.origin, underfoot.y)?.center != it.center
            } == true
            val invalidResistant = !holePredictEnabled || resistant?.let {
                val refreshed = HoleSnapPathfinder.findHoleContaining(world, it.origin, true)
                refreshed?.center != it.center || occupied(it) || !enterable(world, refreshed, underfoot.y)
            } == true
            if (reset || invalidResistant) resistant = null
            if (reset || invalidDirect || invalidResistant || invalidPath) {
                plans = emptyMap()
                window.clear()
            }
            if (reset || invalidDirect) {
                direct = null
                directEvidence = 0
            }
            if (reset || invalidPath) {
                path = null
                evidence = 0
                if (reset) velocity = Vec3.ZERO
            }
            if (interrupted) {
                forecasts.clear()
                boostSpeed = 0.0
                searchAfter = now + 4
            }

            val effectiveHurtTime = when {
                target.hurtTime > 0 -> target.hurtTime
                kbPacketArrived || hurtTriggered -> 10
                else -> 0
            }
            val boostWindowActive = false
            val maxBoost = baseSpeed
            val currentExtraBoost = if (boostWindowActive) boostSpeed.coerceAtMost(maxBoost) else 0.0

            if (moved && !interrupted && gap in 1..5 && standing == null) {
                val stepVel = delta.scale(1.0 / gap)
                val stepHoriz = stepVel.horizontalDistance()
                if (stepHoriz > 0.03 && !boostWindowActive && target.hurtTime == 0) {
                    normalHorizSpeed = stepHoriz.coerceIn(0.05, max(baseSpeed * 2.2, 0.65))
                }

                // Score the waypoint picked BEFORE this update; a new path cannot confirm itself.
                if (delta.horizontalDistance() < 0.03) window.clear() else if (plans.isNotEmpty()) {
                    window.observe(plans.mapValues { (_, plan) ->
                        plan.end(lastPos, gap, pos.y, currentExtraBoost).distanceTo(pos) / gap
                    })
                }
                path?.waypoints?.getOrNull(waypoint)?.let { wp ->
                    evidence = nextEvidence(evidence, velocity, delta, wp.pos.subtract(lastPos))
                }
                direct?.let {
                    val routeVec = it.center.subtract(lastPos)
                    val expected = minOf((DIRECT_SPEED + currentExtraBoost) * gap, routeVec.horizontalDistance())
                    directEvidence = if (abs(delta.horizontalDistance() - expected) <= (0.08 + currentExtraBoost * 0.35) * gap)
                        nextEvidence(directEvidence, velocity, delta, routeVec) else 0
                }
                velocity = stepVel
                if (holePredictEnabled && now >= searchAfter) {
                    val next = HoleSnapPathfinder.findBestPath(world, pos, target.onGround(), velocity.y,
                        range = 4, includeDouble = true, maxClimbHeight = 1.0, maxNodes = 96)
                        ?.takeUnless { it.target.isPartiallyTrapped || occupied(it.target) }
                    if (next?.target?.origin != path?.target?.origin) evidence = 0
                    val (nearest, safeHole) = nearestCenters(world, pos)
                    resistant = safeHole
                    if (nearest?.origin != direct?.origin) directEvidence = 0
                    direct = nearest
                    path = next
                    waypoint = 0
                    searchAfter = now + 8
                }
                path?.waypoints?.let { points ->
                    while (waypoint < points.lastIndex && points[waypoint].pos.distanceToSqr(pos) < 0.16) waypoint++
                }
                val unboostedHoriz = if (boostWindowActive) normalHorizSpeed else velocity.horizontalDistance()
                val speed = if (target.onGround()) baseSpeed else maxOf(baseSpeed, unboostedHoriz + 0.02)
                val inertiaVel = if (boostWindowActive && stepHoriz > normalHorizSpeed && stepHoriz > 1e-4) {
                    val scale = normalHorizSpeed / stepHoriz
                    Vec3(velocity.x * scale, velocity.y, velocity.z * scale)
                } else {
                    velocity
                }
                val nextPlans = buildMap {
                    put(Model.Inertia, Plan(null, inertiaVel, 0.0))
                    path?.waypoints?.getOrNull(waypoint)?.let { put(Model.KuraPath, Plan(it.pos, Vec3.ZERO, speed)) }
                    resistant?.let { put(Model.NamidaNyx, Plan(it.center, Vec3.ZERO, speed)) }
                    direct?.let { put(Model.FentanylDirect, Plan(it.center, Vec3.ZERO, DIRECT_SPEED)) }
                }
                if (nextPlans.keys != plans.keys) window.clear()
                plans = nextPlans
            }
            if (moved || interrupted) {
                lastPos = pos
                lastMove = now
            }
            if (interrupted || gap > 3) netStep = null
            if (moved && !interrupted && gap in 1..3) netStep = delta.scale(1.0 / gap)
            val prev = target.position().subtract(target.xo, target.yo, target.zo)
            // Suppress server knockback velocity (target.deltaMovement) while hurt/knockback is fresh so
            // real knockback direction & vertical lift never leak into DamageBoost prediction.
            val suppressReported = false
                (now <= lastBoostSuppressUntilTick || target.hurtTime > 0)
            val reported = if (suppressReported) Vec3.ZERO else target.deltaMovement
            val rawMotion = motionSeed(prev, netStep, reported, gap > 3 && !moved)
            val rawHoriz = rawMotion.horizontalDistance()
            val motion = if (boostWindowActive && rawHoriz > normalHorizSpeed && rawHoriz > 1e-4) {
                // Keep seed at unboosted baseline; simulateBoosted adds decaying DamageBoost per tick without double-counting.
                val scale = normalHorizSpeed / rawHoriz
                Vec3(rawMotion.x * scale, rawMotion.y, rawMotion.z * scale)
            } else {
                rawMotion
            }

            stillTicks = if (!interrupted && target.onGround() && rawHoriz < 0.07 &&
                delta.horizontalDistance() < 0.12 && abs(delta.y) < 0.10) (stillTicks + 1).coerceAtMost(3) else 0
            if (interrupted) lastSwing = -100 else if (target.isSwinging && !wasSwinging) lastSwing = now
            wasSwinging = target.isSwinging
            val recentSetup = stillTicks >= 2 && now - lastSwing <= 3 &&
                listOf(target.mainHandItem, target.offhandItem).any {
                    (it.item as? BlockItem)?.block?.defaultBlockState()?.let(CrystalUtils::isResistant) == true
                }
            val burrow = readBurrow(world, box, CollisionContext.of(target), recentSetup)
            if (burrow.state == BurrowState.Overlapping) {
                boostSpeed = 0.0
            }
            val paused = interrupted
            val match = window.match
            val winner = match.leaders.singleOrNull()
            val model = winner ?: when {
                directEvidence >= 2 && (match.leaders.isEmpty() || Model.FentanylDirect in match.leaders) -> Model.FentanylDirect
                evidence >= 2 && (match.leaders.isEmpty() || Model.KuraPath in match.leaders) -> Model.KuraPath
                else -> null
            }
            val goal = if (!holePredictEnabled) null else when (model) {
                Model.KuraPath -> path?.target
                Model.NamidaNyx -> resistant
                Model.FentanylDirect -> direct
                else -> null
            }
            val plan = plans[model]
            val normalTravel = !target.isInWater && !target.isInLava && !target.isFallFlying && !target.abilities.flying &&
                !target.isPassenger && !target.onClimbable() && !target.hasEffect(MobEffects.LEVITATION)
            val route = plan?.takeIf { goal != null && !paused && normalTravel }

            val canApplyBoost = false
            val hadHurt = effectiveHurtTime > 0
            var simBoost = boostSpeed
            val boostHurtThreshold = 9
            val boostDecay = 1.0

            val trajectory = if (simHorizon <= 0) {
                emptyList()
            } else if (paused) {
                List(simHorizon) { pos }
            } else {
                simulateBoosted(
                    start = pos,
                    seed = motion,
                    gravity = 0.0,
                    slowFall = false,
                    steps = simHorizon,
                    motionDecay = 1.0,
                    stepBoost = { stepIdx ->
                        val hurtOk = if (hadHurt) (effectiveHurtTime - stepIdx) >= boostHurtThreshold else true
                        val add = if (canApplyBoost && hurtOk && simBoost > MIN_BOOST_THRESHOLD) {
                            simBoost.coerceAtMost(maxBoost)
                        } else {
                            0.0
                        }
                        simBoost *= boostDecay
                        if (simBoost < MIN_BOOST_THRESHOLD) simBoost = 0.0
                        add
                    },
                    steer = { at, drift, addBoost ->
                        route?.end(at, 1, at.y, addBoost)?.subtract(at) ?: applyHorizontalBoost(drift, addBoost)
                    },
                    baseSteer = { at, drift ->
                        route?.end(at, 1, at.y, 0.0)?.subtract(at) ?: drift
                    },
                    clip = { at, step ->
                        val atBox = box.move(at.subtract(pos))
                        Entity.collideBoundingBox(target, step, atBox, world, world.getEntityCollisions(target, atBox.expandTowards(step)))
                    }
                )
            }

            val horizon = CombatSystem.predictTicks.coerceIn(0, 20)
            val predicted = if (horizon <= 0 || trajectory.isEmpty()) pos else trajectory[(horizon - 1).coerceAtMost(trajectory.lastIndex)]
            val error = forecasts.remove(now)?.distanceTo(pos)
            forecasts.keys.removeIf { it < now - 25 }
            if (!interrupted && horizon > 0) {
                forecasts[now + horizon] = predicted
            }
            val intent = when {
                standing != null -> Intent.InHole
                route != null && predicted.subtract(pos).horizontalDistance() > 0.02 -> Intent.ApproachingHole
                else -> Intent.Unknown
            }
            review.update(now, goal?.origin?.takeIf { intent == Intent.ApproachingHole }, standing?.origin, interrupted)
            val view = Snapshot(
                target = target,
                observedPos = pos,
                predictedPos = predicted,
                intent = intent,
                hole = standing ?: goal ?: path?.target ?: direct,
                waypoint = plan?.goal ?: path?.waypoints?.getOrNull(waypoint)?.pos,
                predictionError = error,
                holeHits = review.hits,
                resolvedCalls = review.resolved,
                match = match,
                netMoveGap = gap.takeIf { moved },
                interrupted = interrupted,
                trajectory = trajectory,
                burrow = burrow,
                sampleTick = now,
                forecastTicks = horizon,
                boostSpeed = boostSpeed,
                motionSeed = motion,
                routeGoal = route?.goal,
                routeSpeed = route?.speed ?: 0.0
            )
            val ctx = SafeClientEvent.instance
            if (!isPrimary || !needsAdvice || ctx == null || ctx.world !== world || ctx.player !== ctx.mc.player ||
                !ctx.player.isAlive || ctx.player.isSpectator || ctx.player.isCreative ||
                FriendManager.isTeammate(view.target)) {
                advice = null
                mining = null
                return view
            }
            val mined = mining
            if (mined != null && (now - lastBreak > 12 || world.isEmptyBlock(mined))) {
                mining = null
                adviseAfter = 0
            }
            val cell = ctx.player.blockPosition()
            if (advice == null || now >= adviseAfter || cell != selfCell || interrupted) {
                advice = CombatAdvisor.run { ctx.evaluate(view, mining) }
                selfCell = cell
                adviseAfter = now + 4
            }
            return view.copy(advice = advice)
        }

        // Fentanyl HoleSnap (normal / Any): nearby ordinary single pits are candidates too;
        // steer directly toward the center rather than assuming the opponent follows our path.
        private fun nearestCenters(world: Level, pos: Vec3): Pair<TargetHole?, TargetHole?> {
            val cell = BlockPos.containing(pos.add(0.0, 0.25, 0.0))
            var direct: TargetHole? = null
            var safe: TargetHole? = null
            var bestSq = 25.0
            var safeSq = 16.0 // Namida/Nyx standalone: nearest enterable resistant pit by horizontal distance.
            for (p in BlockPos.betweenClosed(cell.offset(-5, -5, -5), cell.offset(5, 1, 5))) {
                val dx = p.x + 0.5 - pos.x
                val dz = p.z + 0.5 - pos.z
                val dy = p.y + 0.5 - pos.y
                val horizontalSq = dx * dx + dz * dz
                val d = horizontalSq + dy * dy
                if (d >= bestSq && (p.y > cell.y || horizontalSq > 25.0)) continue
                val candidate = directHoleAt(world, p, cell.y) ?: continue
                if (occupied(candidate)) continue
                if (d < bestSq) { direct = candidate; bestSq = d }
                val horizontal = candidate.center.subtract(pos).horizontalDistanceSqr()
                if (p.y <= cell.y && horizontal <= safeSq) {
                    val hole = HoleSnapPathfinder.findHoleContaining(world, p, true) ?: continue
                    if (enterable(world, hole, cell.y)) {
                        safe = hole
                        safeSq = horizontal
                    }
                }
            }
            return direct to safe
        }

        private fun enterable(world: Level, hole: TargetHole, fromY: Int) = !hole.isPartiallyTrapped &&
            !world.getBlockCollisions(null, hole.boundingBox.expandTowards(0.0, (fromY + 2.0 - hole.boundingBox.maxY).coerceAtLeast(0.0), 0.0)).iterator().hasNext()

        // Occupancy is about blockers that matter to the predicted target. The local player and
        // teammates are not blockers: counting them made forecasts treat our own side as hostile.
        private fun occupied(hole: TargetHole) = target.level().players().any {
            it !== target && it !== Minecraft.getInstance().player && it.isAlive && !it.isRemoved &&
                !it.isSpectator && !FriendManager.isTeammate(it) && it.boundingBox.intersects(hole.boundingBox)
        }
    }

    private fun baseMoveSpeedFor(target: Player): Double {
        var speed = DIRECT_SPEED
        target.getEffect(MobEffects.SPEED)?.let {
            speed *= 1.0 + 0.2 * (it.amplifier + 1)
        }
        target.getEffect(MobEffects.SLOWNESS)?.let {
            speed /= 1.0 + 0.2 * (it.amplifier + 1)
        }
        return speed
    }

    private fun applyHorizontalBoost(drift: Vec3, addBoost: Double): Vec3 {
        if (addBoost <= 0.0) return drift
        val horiz = drift.horizontalDistance()
        if (horiz <= 0.03) return drift
        val factor = (horiz + addBoost) / horiz
        return Vec3(drift.x * factor, drift.y, drift.z * factor)
    }

    private fun isInWeb(world: BlockGetter, box: AABB): Boolean {
        val shrunk = box.inflate(-1.0e-4)
        val minX = floor(shrunk.minX).toInt()
        val maxX = floor(shrunk.maxX).toInt()
        val minY = floor(shrunk.minY).toInt()
        val maxY = floor(shrunk.maxY).toInt()
        val minZ = floor(shrunk.minZ).toInt()
        val maxZ = floor(shrunk.maxZ).toInt()
        val mutable = BlockPos.MutableBlockPos()
        for (x in minX..maxX) {
            for (y in minY..maxY) {
                for (z in minZ..maxZ) {
                    if (world.getBlockState(mutable.set(x, y, z)).block is WebBlock) {
                        return true
                    }
                }
            }
        }
        return false
    }

    // Remote players interpolate packets; deltaMovement may be zero or persist past an impulse.
    // Use the per-tick network displacement when fresh, never blindly add velocity to displacement.
    internal fun motionSeed(prev: Vec3, net: Vec3?, reported: Vec3, stale: Boolean): Vec3 {
        val observed = net?.lerp(prev, 0.2) ?: prev
        if (stale && prev.lengthSqr() < 1e-6) return Vec3.ZERO
        val step = when {
            reported.lengthSqr() < 1e-6 -> observed
            net == null && !stale && prev.lengthSqr() < 1e-6 -> reported
            reported.distanceToSqr(observed) < 0.16 -> observed.lerp(reported, 0.2)
            else -> observed
        }
        return Vec3(step.x.coerceIn(-1.5, 1.5), step.y.coerceIn(-3.9, 1.5), step.z.coerceIn(-1.5, 1.5))
    }

    internal fun simulate(
        start: Vec3,
        seed: Vec3,
        gravity: Double,
        slowFall: Boolean,
        steer: (Vec3, Vec3) -> Vec3,
        clip: (Vec3, Vec3) -> Vec3
    ): List<Vec3> = simulateBoosted(
        start = start,
        seed = seed,
        gravity = gravity,
        slowFall = slowFall,
        steps = CombatSystem.predictTicks.coerceAtLeast(1),
        motionDecay = 1.0,
        stepBoost = { 0.0 },
        steer = { at, drift, _ -> steer(at, drift) },
        baseSteer = steer,
        clip = clip
    )

    internal fun simulateBoosted(
        start: Vec3,
        seed: Vec3,
        gravity: Double,
        slowFall: Boolean,
        steps: Int,
        motionDecay: Double,
        stepBoost: (Int) -> Double,
        steer: (Vec3, Vec3, Double) -> Vec3,
        baseSteer: (Vec3, Vec3) -> Vec3,
        clip: (Vec3, Vec3) -> Vec3
    ): List<Vec3> = buildList {
        if (steps <= 0) return@buildList
        var pos = start
        var motion = seed
        repeat(steps) { stepIdx ->
            val addBoost = stepBoost(stepIdx)
            val horizontal = steer(pos, motion, addBoost)
            val baseHoriz = if (addBoost > 0.0) baseSteer(pos, motion) else horizontal
            val g = if (slowFall && motion.y <= 0.0) minOf(gravity, 0.01) else gravity
            val dy = if (gravity > 0.0 || motion.y != 0.0) (motion.y - g) * 0.98 else 0.0
            val actual = clip(pos, Vec3(horizontal.x, dy, horizontal.z))
            pos = pos.add(actual)
            add(pos)
            val nextX = if (addBoost > 0.0) {
                if (abs(actual.x - horizontal.x) < 1e-5) baseHoriz.x * motionDecay
                else actual.x.coerceIn(-abs(baseHoriz.x), abs(baseHoriz.x)) * motionDecay
            } else {
                actual.x * motionDecay
            }
            val nextZ = if (addBoost > 0.0) {
                if (abs(actual.z - horizontal.z) < 1e-5) baseHoriz.z * motionDecay
                else actual.z.coerceIn(-abs(baseHoriz.z), abs(baseHoriz.z)) * motionDecay
            } else {
                actual.z * motionDecay
            }
            motion = Vec3(nextX, if (abs(actual.y - dy) < 1e-6) dy else 0.0, nextZ)
        }
    }

    internal fun readBurrow(world: BlockGetter, box: AABB, context: CollisionContext, recentSetup: Boolean): BurrowRead {
        val feet = AABB(box.minX + 0.02, box.minY + 0.02, box.minZ + 0.02,
            box.maxX - 0.02, minOf(box.minY + 0.40, box.maxY), box.maxZ - 0.02)
        for (cell in BlockPos.betweenClosed(BlockPos.containing(feet.minX, feet.minY, feet.minZ),
            BlockPos.containing(feet.maxX, feet.maxY, feet.maxZ))) {
            val state = world.getBlockState(cell)
            if (CrystalUtils.isResistant(state) && state.getCollisionShape(world, cell, context)
                    .toAabbs().any { it.move(cell).intersects(feet) }) return BurrowRead(BurrowState.Overlapping, cell.immutable())
        }
        val cell = BlockPos.containing(box.center.x, box.minY, box.center.z)
        if (recentSetup && world.getBlockState(cell).canBeReplaced() &&
            world.getBlockState(cell.below()).isFaceSturdy(world, cell.below(), Direction.UP)) {
            return BurrowRead(BurrowState.Possible, cell)
        }
        return BurrowRead()
    }

    private fun directHoleAt(world: Level, pos: BlockPos, fromY: Int): TargetHole? {
        if (!world.isInWorldBounds(pos) || !world.hasChunkAt(pos) || !world.isEmptyBlock(pos)) return null
        val floor = pos.below()
        if (!world.getBlockState(floor).isFaceSturdy(world, floor, Direction.UP) ||
            (1..(fromY - pos.y + 1).coerceIn(2, 4)).any { !world.isEmptyBlock(pos.above(it)) }) return null
        return when (Direction.Plane.HORIZONTAL.count { !world.isEmptyBlock(pos.relative(it)) }) {
            4 -> pos.immutable().let { TargetHole(it, listOf(it), Vec3.atBottomCenterOf(it), false, false, false) }
            3 -> HoleSnapPathfinder.findHoleContaining(world, pos, true)?.takeIf { it.isDouble && !it.isPartiallyTrapped }
            else -> null
        }
    }

    internal fun directEndpoint(start: Vec3, center: Vec3, forecastY: Double, ticks: Int): Vec3 {
        return directEndpoint(start, center, forecastY, ticks, DIRECT_SPEED)
    }

    private fun directEndpoint(start: Vec3, center: Vec3, forecastY: Double, ticks: Int, speed: Double): Vec3 {
        val offset = center.subtract(start)
        val distance = offset.horizontalDistance()
        val fraction = if (distance > 0.0) (speed * ticks.coerceAtLeast(0) / distance).coerceAtMost(1.0) else 0.0
        return Vec3(start.x + offset.x * fraction, forecastY, start.z + offset.z * fraction)
    }

    // One call per approach, not per tick. Resolve against the first entered hole within 20 ticks.
    internal class HoleReview {
        var hits = 0; private set
        var resolved = 0; private set
        private var pending: BlockPos? = null
        private var previous: BlockPos? = null
        private var deadline = 0

        fun update(now: Int, call: BlockPos?, entered: BlockPos?, interrupted: Boolean) {
            if (interrupted) pending = null
            pending?.let {
                if (entered != null || now >= deadline) {
                    if (entered == it && now <= deadline) hits++
                    resolved++
                    pending = null
                }
            }
            if (!interrupted && pending == null && call != null && call != previous) {
                pending = call
                deadline = now + 20
            }
            previous = call
        }
    }

    // A shared straight segment is not evidence of intent. Require a turn better explained by
    // the route than by inertia, then a second independent movement update along that route.
    internal fun nextEvidence(previous: Int, inertia: Vec3, actual: Vec3, route: Vec3): Int {
        fun alignment(a: Vec3, b: Vec3) = (a.x * b.x + a.z * b.z) / (a.horizontalDistance() * b.horizontalDistance())
        if (actual.horizontalDistance() < 0.03 || route.horizontalDistance() < 0.1) return 0
        val alongRoute = alignment(actual, route)
        if (alongRoute < 0.9) return 0
        if (previous > 0) return 2
        if (inertia.horizontalDistance() < 0.03) return 0
        return if (alongRoute - alignment(actual, inertia) > 0.12) 1 else 0
    }
}
