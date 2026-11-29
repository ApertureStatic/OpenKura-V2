package dev.dyzjct.kura.module.modules.movement

import dev.dyzjct.kura.Kura
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.event.eventbus.StageType
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.event.events.player.PlayerMotionEvent
import dev.dyzjct.kura.event.events.player.PlayerMoveEvent
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.util.concurrent.runSafe
import dev.dyzjct.kura.util.entity.EntityUtils
import dev.dyzjct.kura.util.math.RandomUtil
import dev.dyzjct.kura.util.time.TimerUtils
import dev.dyzjct.kura.util.world.hole.HoleSnapPathfinder
import dev.dyzjct.kura.util.world.hole.HoleSnapPathfinder.HolePath
import dev.dyzjct.kura.util.world.hole.HoleSnapPathfinder.TargetHole
import dev.dyzjct.kura.util.world.hole.HoleSnapPathfinder.Waypoint
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.MoverType
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.player.Player
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

object HoleSnap :
    Module(name = "HoleSnap", description = "Move to the hole.", category = Category.MOVEMENT) {
    private var range = isetting("Range", 5, 1, 50)
    private var timerVal = fsetting("TimerVal", 3.4f, 1f, 4f)
    private var timeoutTicks = isetting("TimeOutTicks", 60, 0, 1000)
    private var doubleHoles = bsetting("DoubleHoles", true)
    private var jumpOnLand = bsetting("JumpOnLand", true)
    private var tp = bsetting("TP", false)
    private var toggleStep = bsetting("EnableStep", true)
    private var disableStrafe = bsetting("DisableSpeed", false)
    private var antiAim = bsetting("AntiAim", true)

    private var packetListReset = TimerUtils()
    private var holePos: Vec3? = null
    private var currentPath: HolePath? = null
    private var waypointIndex = 0
    private var segmentStart: Vec3 = Vec3.ZERO
    private var timerBypassing = false
    val isSnapping get() = isEnabled && timerBypassing && holePos != null

    private var normalLookPos = 0
    private var rotationMode = 1
    private var enabledTicks = 0
    private var stuckTicks = 0
    private var repathCooldown = 0
    private var lastPitch = 0f
    private var lastYaw = 0f
    private var normalPos = 0
    private var wasOnGround = false
    private var lastPosX = 0.0
    private var lastPosZ = 0.0
    private var enabledStepBySnap = false
    private var enabledBlinkBySnap = false

    private val Entity.motionSpeed get() = hypot(deltaMovement.x, deltaMovement.z)
    private val Player.isFlying: Boolean
        get() = this.isFallFlying || this.abilities.flying

    override fun onEnable() {
        runSafe {
            lastYaw = player.yRot
            lastPitch = player.xRot
            wasOnGround = player.onGround()
            lastPosX = player.x
            lastPosZ = player.z
            currentPath = null
            holePos = null
            waypointIndex = 0
            stuckTicks = 0
            enabledTicks = 0
            repathCooldown = 0
            enabledStepBySnap = false
            enabledBlinkBySnap = false
            if (toggleStep.value && Step.isDisabled) {
                Step.enable()
                enabledStepBySnap = true
            }
            if (tp.value && Blink.isDisabled) {
                Blink.enable()
                enabledBlinkBySnap = true
            }
        }
    }

    override fun onDisable() {
        holePos = null
        currentPath = null
        waypointIndex = 0
        stuckTicks = 0
        enabledTicks = 0
        repathCooldown = 0
        wasOnGround = false
        rotationMode = 1
        timerBypassing = false
        packetListReset.reset()
        Kura.TICK_TIMER = 1.0f
        if (toggleStep.value && enabledStepBySnap && Step.isEnabled) {
            Step.disable()
        }
        enabledStepBySnap = false
        if (tp.value && enabledBlinkBySnap && Blink.isEnabled) {
            Blink.disable()
        }
        enabledBlinkBySnap = false
    }

    init {
        onPacketReceive { event ->
            if (event.packet is ClientboundPlayerPositionPacket) {
                disable()
            }
        }

        onPacketSend { event ->
            if (event.packet is ServerboundUseItemOnPacket && rotationMode == 1) {
                normalPos++
                if (normalPos > 20) {
                    rotationMode = if (normalLookPos > 20) 3 else 2
                }
            } else if (event.packet is ServerboundUseItemOnPacket && rotationMode == 2) {
                normalLookPos++
                if (normalLookPos > 20) {
                    rotationMode = if (normalPos > 20) 3 else 1
                }
            }
        }

        safeEventListener<PlayerMotionEvent> { event ->
            if (event.stageType != StageType.START) return@safeEventListener

            if (packetListReset.passed(1000)) {
                normalPos = 0
                normalLookPos = 0
                lastYaw = player.yRot
                lastPitch = player.xRot
                packetListReset.reset()
            }
            if (timerBypassing && antiAim.value) {
                when (rotationMode) {
                    1 -> {
                        if (EntityUtils.isMoving() || player.motionSpeed > 0.01) {
                            event.setRotation(lastYaw, lastPitch)
                        }
                    }

                    2 -> {
                        event.setRotation(
                            lastYaw + RandomUtil.nextFloat(1f, 3f),
                            lastPitch + RandomUtil.nextFloat(1f, 5f)
                        )
                    }

                    3 -> {
                        event.setRotation(
                            lastYaw + RandomUtil.nextFloat(1f, 3f),
                            lastPitch + RandomUtil.nextFloat(1f, 5f)
                        )
                    }
                }
            }
        }

        safeEventListener<PlayerMoveEvent> { event ->
            if (event.type != MoverType.SELF) return@safeEventListener

            if (timeoutTicks.value > 0 && ++enabledTicks > timeoutTicks.value) {
                disable()
                return@safeEventListener
            }

            if (!player.isAlive || player.isFlying) {
                resetSnapState()
                return@safeEventListener
            }

            val justLanded = !wasOnGround && player.onGround()
            wasOnGround = player.onGround()

            // Finish immediately if already arrived at our active target hole
            currentPath?.let { existing ->
                if (isAtTarget(existing.target)) {
                    stopHorizontal(event)
                    disable()
                    return@safeEventListener
                }
            }

            val path = resolvePath(justLanded)
            if (path == null) {
                val standingHole = HoleSnapPathfinder.findHoleAt(world, player.position(), doubleHoles.value)
                if (standingHole != null && isAtTarget(standingHole)) {
                    stopHorizontal(event)
                    disable()
                    return@safeEventListener
                }
                resetSnapState()
                return@safeEventListener
            }

            if (isAtTarget(path.target)) {
                stopHorizontal(event)
                disable()
                return@safeEventListener
            }

            advanceWaypoints(path)
            val waypoint = path.waypoints[waypointIndex]

            Kura.TICK_TIMER = timerVal.value
            if (Speed.isEnabled && disableStrafe.value) {
                Speed.disable()
            }
            if (toggleStep.value && Step.isDisabled) {
                Step.enable()
                enabledStepBySnap = true
            }

            val targetPos = waypoint.pos
            val dx = targetPos.x - player.x
            val dz = targetPos.z - player.z
            val distXZ = hypot(dx, dz)
            val dy = targetPos.y - player.y

            val actualSpeed = hypot(player.x - lastPosX, player.z - lastPosZ)
            lastPosX = player.x
            lastPosZ = player.z

            val insideTargetFloor = isInsideHoleFloor(path.target)
            val stepEnabled = Step.isEnabled && (toggleStep.value || !enabledStepBySnap)
            val needsStepOnlyClimb = dy > 1.25 && stepEnabled && Step.effectiveStepHeight >= dy
            val canJumpNow = player.onGround()
                && !player.isInWater
                && !player.isInLava
                && !insideTargetFloor
                && !needsStepOnlyClimb
                && hasJumpHeadroom(waypoint)

            val shouldJump = canJumpNow && (
                (jumpOnLand.value && justLanded)
                    || waypoint.isGapJump
                    || (dy > 0.6 && (!stepEnabled || player.horizontalCollision || player.maxUpStep().toDouble() < dy))
                    || (player.horizontalCollision && distXZ > 0.2)
                )

            if (shouldJump) {
                val jumpY = player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.JUMP_STRENGTH)
                player.setDeltaMovement(player.deltaMovement.x, jumpY, player.deltaMovement.z)
                event.vec.y = jumpY
                wasOnGround = false
                stuckTicks = 0
            }

            timerBypassing = true
            if (distXZ > 0.005) {
                val baseSpeed = player.applySpeedPotionEffects(0.2873)
                val airSpeed = max(max(player.motionSpeed, actualSpeed) + 0.02, baseSpeed)
                val moveSpeed = if (player.onGround() && !shouldJump) baseSpeed else airSpeed
                val cappedSpeed = min(moveSpeed, distXZ)

                val dirX = dx / distXZ
                val dirZ = dz / distXZ
                event.vec.x = dirX * cappedSpeed
                event.vec.z = dirZ * cappedSpeed
                player.setDeltaMovement(event.vec.x, player.deltaMovement.y, event.vec.z)
            } else {
                event.vec.x = 0.0
                event.vec.z = 0.0
                player.setDeltaMovement(0.0, player.deltaMovement.y, 0.0)
            }
            event.cancelled = true

            // Only count stuck ticks when not rising from a jump
            val risingFromJump = !player.onGround() && player.deltaMovement.y > 0.0
            if (player.horizontalCollision && actualSpeed < 0.05 && !shouldJump && !risingFromJump) {
                stuckTicks++
                if (stuckTicks == 3 || stuckTicks == 7) {
                    currentPath = null
                    repathCooldown = 0
                }
                if (stuckTicks > 12) {
                    disable()
                    return@safeEventListener
                }
            } else if (actualSpeed >= 0.05 || shouldJump) {
                stuckTicks = 0
            }
        }
    }

    private fun SafeClientEvent.resolvePath(justLanded: Boolean): HolePath? {
        if (repathCooldown > 0) repathCooldown--

        val existing = currentPath
        if (existing != null) {
            val holeValid = HoleSnapPathfinder.isHoleValid(world, existing.target, doubleHoles.value)
            val pathClear = holeValid && HoleSnapPathfinder.isPathStillClear(world, existing, waypointIndex)
            val drifted = !pathClear || hasDriftedOffPath(existing, justLanded)

            if (!drifted) {
                holePos = existing.target.center
                return existing
            }
        }

        if (existing == null && repathCooldown > 0 && !justLanded) {
            return null
        }

        val maxClimbHeight = if (toggleStep.value || Step.isEnabled) {
            max(1.25, Step.effectiveStepHeight)
        } else {
            1.25
        }

        val newPath = HoleSnapPathfinder.findBestPath(
            world = world,
            startPos = player.position(),
            playerOnGround = player.onGround(),
            playerVelY = player.deltaMovement.y,
            range = range.value,
            includeDouble = doubleHoles.value,
            maxClimbHeight = maxClimbHeight
        )

        currentPath = newPath
        waypointIndex = 0
        segmentStart = player.position()
        holePos = newPath?.target?.center
        repathCooldown = if (newPath == null) 5 else 2
        return newPath
    }

    private fun SafeClientEvent.hasDriftedOffPath(path: HolePath, justLanded: Boolean): Boolean {
        if (waypointIndex >= path.waypoints.size) return true
        val wp = path.waypoints[waypointIndex]

        // Vertical drift check (fell below path or knocked far above)
        val minExpectedY = min(segmentStart.y, wp.pos.y)
        val maxExpectedY = max(segmentStart.y, wp.pos.y)
        if (player.y < minExpectedY - 0.85 || player.y > maxExpectedY + 1.8) {
            return true
        }

        // Perpendicular distance to current XZ segment
        val perpDist = distanceToSegmentXZ(player.x, player.z, segmentStart.x, segmentStart.z, wp.pos.x, wp.pos.z)
        val maxDrift = if (justLanded) 0.65 else 1.1
        return perpDist > maxDrift
    }

    private fun SafeClientEvent.advanceWaypoints(path: HolePath) {
        while (waypointIndex < path.waypoints.lastIndex) {
            val wp = path.waypoints[waypointIndex]
            val distXZ = hypot(wp.pos.x - player.x, wp.pos.z - player.z)

            val reached = when {
                wp.isClimb -> distXZ < 0.35 && player.y >= wp.pos.y - 0.15
                wp.isDrop -> distXZ < 0.25 && player.y <= wp.pos.y + 0.35
                wp.isGapJump -> distXZ < 0.35 && player.y >= wp.pos.y - 0.2 && player.y <= wp.pos.y + 0.6
                else -> abs(wp.pos.x - player.x) < 0.2 && abs(wp.pos.z - player.z) < 0.2 && abs(player.y - wp.pos.y) < 0.65
            }

            if (reached) {
                segmentStart = wp.pos
                waypointIndex++
                continue
            }

            // If player already landed directly on/near the next waypoint, skip ahead cleanly
            val nextWp = path.waypoints[waypointIndex + 1]
            val nextDistXZ = hypot(nextWp.pos.x - player.x, nextWp.pos.z - player.z)
            if (nextDistXZ < 0.25 && abs(player.y - nextWp.pos.y) < 0.35) {
                segmentStart = player.position()
                waypointIndex++
                continue
            }

            break
        }
    }

    private fun SafeClientEvent.hasJumpHeadroom(waypoint: Waypoint): Boolean {
        val abovePlayer = AABB(
            player.x - 0.29,
            player.y + 1.8,
            player.z - 0.29,
            player.x + 0.29,
            player.y + 2.35,
            player.z + 0.29
        )
        if (world.getBlockCollisions(null, abovePlayer).iterator().hasNext()) {
            return false
        }

        // Avoid bonking into a 2-block-tall doorway lintel immediately ahead when walking flat
        val distXZ = hypot(waypoint.pos.x - player.x, waypoint.pos.z - player.z)
        if (waypoint.pos.y <= player.y + 0.2 && distXZ in 0.2..1.4) {
            val stepX = player.x + (waypoint.pos.x - player.x) / distXZ * min(distXZ, 0.75)
            val stepZ = player.z + (waypoint.pos.z - player.z) / distXZ * min(distXZ, 0.75)
            val aheadHead = AABB(
                stepX - 0.28,
                player.y + 1.8,
                stepZ - 0.28,
                stepX + 0.28,
                player.y + 2.35,
                stepZ + 0.28
            )
            if (world.getBlockCollisions(null, aheadHead).iterator().hasNext()) {
                return false
            }
        }

        return true
    }

    private fun SafeClientEvent.isAtTarget(target: TargetHole): Boolean {
        return player.onGround()
            && abs(player.y - target.center.y) < 0.2
            && abs(player.x - target.center.x) < 0.18
            && abs(player.z - target.center.z) < 0.18
    }

    private fun SafeClientEvent.isInsideHoleFloor(target: TargetHole): Boolean {
        val box = target.boundingBox
        return abs(player.y - target.center.y) < 0.25
            && player.x >= box.minX + 0.15
            && player.x <= box.maxX - 0.15
            && player.z >= box.minZ + 0.15
            && player.z <= box.maxZ - 0.15
    }

    private fun SafeClientEvent.stopHorizontal(event: PlayerMoveEvent) {
        event.vec.x = 0.0
        event.vec.z = 0.0
        player.setDeltaMovement(0.0, player.deltaMovement.y, 0.0)
        event.cancelled = true
        resetSnapState()
    }

    private fun resetSnapState() {
        timerBypassing = false
        holePos = null
        Kura.TICK_TIMER = 1.0f
    }

    private fun distanceToSegmentXZ(
        px: Double,
        pz: Double,
        ax: Double,
        az: Double,
        bx: Double,
        bz: Double
    ): Double {
        val vx = bx - ax
        val vz = bz - az
        val lenSq = vx * vx + vz * vz
        if (lenSq < 1e-6) return hypot(px - ax, pz - az)
        val t = (((px - ax) * vx + (pz - az) * vz) / lenSq).coerceIn(0.0, 1.0)
        val cx = ax + t * vx
        val cz = az + t * vz
        return hypot(px - cx, pz - cz)
    }

    private fun LivingEntity.applySpeedPotionEffects(speed: Double): Double {
        return this.getEffect(MobEffects.SPEED)?.let {
            speed * this.speedEffectMultiplier
        } ?: speed
    }

    private val LivingEntity.speedEffectMultiplier: Double
        get() = this.getEffect(MobEffects.SPEED)?.let {
            1.0 + (it.amplifier + 1.0) * 0.2
        } ?: 1.0
}
