package dev.dyzjct.kura.module.modules.movement

import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.util.time.TimerUtils
import dev.dyzjct.kura.event.events.player.PlayerMotionEvent
import dev.dyzjct.kura.event.events.player.PlayerMoveEvent
import dev.dyzjct.kura.event.events.player.PlayerTravelEvent
import dev.dyzjct.kura.event.eventbus.StageType
import dev.dyzjct.kura.util.interfaces.DisplayEnum
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.util.player.MovementUtils.calcMoveYaw
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.projectile.FireworkRocketEntity
import net.minecraft.world.item.Items
import net.minecraft.util.Mth
import net.minecraft.world.phys.Vec3
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket
import kotlin.math.*

object ElytraFly : Module(name = "ElytraFly", category = Category.MOVEMENT) {
    private val mode = msetting("Mode", Mode.Legacy)
    private val boostControl by bsetting("Accel", true).enumIs(mode, Mode.Control)
    private val speed by dsetting("Speed", 1.0, 0.1, 10.0).enumIs(mode, Mode.Legacy)
    private val upPitch by dsetting("UpPitch", 0.0, 0.0, 90.0).enumIs(mode, Mode.Legacy)
    private val upFactor by dsetting("UpFactor", 1.0, 0.0, 10.0).enumIs(mode, Mode.Legacy)
    private val fallSpeed by dsetting("FallSpeed", 1.0, 0.0, 10.0).enumIs(mode, Mode.Legacy)
    private val downSpeed by dsetting("DownSpeed", 1.0, 0.1, 10.0).enumIs(mode, Mode.Legacy)
    private val speedLimit by bsetting("SpeedLimit", true).enumIs(mode, Mode.Legacy)
    private val maxSpeed by dsetting("MaxSpeed", 2.5, 0.1, 10.0).enumIs(mode, Mode.Legacy).isTrue { speedLimit }
    private val noDrag by bsetting("NoDrag", false).enumIs(mode, Mode.Legacy)
    private val slowCheck by bsetting("SlowCheck", false).enumIs(mode, Mode.Legacy)
    private val upSpeed by dsetting("UPSpeed", 0.1, 0.01, 1.0).enumIs(mode, Mode.Legacy).isTrue { slowCheck }
    private val bypassXin by bsetting("BypassXin", false).enumIs(mode, Mode.Legacy)
    private val bypassAccel by dsetting("BypassAccel", 0.27, 0.01, 1.0).enumIs(mode, Mode.Legacy).isTrue { bypassXin }
    private val bypassMax by dsetting("BypassMax", 10.0, 0.1, 50.0).enumIs(mode, Mode.Legacy).isTrue { bypassXin }
    private val turtleBypass by bsetting("TurtleBypass", false).enumIs(mode, Mode.Legacy).isTrue { bypassXin }
    private val autoStart by bsetting("AutoStart", true)
    private val timeout by dsetting("Timeout", 0.0, 0.0, 1.0).isTrue { autoStart }
    private val instantFlyTimer = TimerUtils()
    private var rampedSpeed = 0.0
    private var bypassBoost = 0.0
    private var lastFlightSpeed = 0.0
    private var wasGliding = false
    private var wasBypassGliding = false
    @Volatile
    private var correctionPending = false

    override fun onEnable() {
        resetLegacy()
    }

    override fun onDisable() {
        resetLegacy()
    }

    override fun onLogout() {
        resetLegacy()
    }

    private fun resetLegacy() {
        rampedSpeed = 0.0
        bypassBoost = 0.0
        lastFlightSpeed = 0.0
        wasGliding = false
        wasBypassGliding = false
        correctionPending = false
        instantFlyTimer.reset()
    }

    init {
        onPacketReceive {
            if (mode.value == Mode.Legacy && it.packet is ClientboundPlayerPositionPacket) {
                correctionPending = true
            }
        }

        safeEventListener<PlayerMotionEvent> {
            if (it.stageType == StageType.START && shouldControlFlight()) {
                it.setRotation(controlYaw(), controlPitch())
            }
        }

        safeEventListener<PlayerMoveEvent> {
            if (!shouldControlFlight() || !boostControl || shouldFreezeControl()) return@safeEventListener
            val yaw = Math.toRadians(controlYaw().toDouble())
            val x = it.vec.x - sin(yaw) * 0.0264444413
            val z = it.vec.z + cos(yaw) * 0.0264444413
            player.setDeltaMovement(x, player.deltaMovement.y, z)
            it.vec = Vec3(x, it.vec.y, z)
            it.cancel()
        }

        safeEventListener<PlayerTravelEvent> {
            if (correctionPending) resetLegacy()
            val chest = player.getItemBySlot(EquipmentSlot.CHEST)
            if (player.isSpectator || !player.isAlive || player.isPassenger() || player.abilities.flying ||
                chest.item != Items.ELYTRA || chest.maxDamage - chest.damageValue <= 1 ||
                player.isInWater || player.isInLava || player.onClimbable() ||
                player.hasEffect(MobEffects.LEVITATION)
            ) {
                resetLegacy()
                return@safeEventListener
            }
            if (!player.isFallFlying || player.onGround) {
                rampedSpeed = 0.0
                bypassBoost = 0.0
                lastFlightSpeed = 0.0
                wasGliding = false
                wasBypassGliding = false
                if (player.onGround) instantFlyTimer.reset()
                else if (autoStart && player.deltaMovement.y < 0.0 && instantFlyTimer.tickAndReset(timeout * 1000.0) &&
                    player.tryToStartFallFlying()
                ) {
                    // Start locally before sending; duplicate requests can stop server-side gliding.
                    connection.send(ServerboundPlayerCommandPacket(player, ServerboundPlayerCommandPacket.Action.START_FALL_FLYING))
                }
                return@safeEventListener
            }
            if (mode.value == Mode.Control) {
                resetLegacy()
                if (shouldFreezeControl()) it.cancel()
                return@safeEventListener
            }
            if (it.cancelled) resetLegacy()
            else legacyFlight(it)
        }
    }

    override fun getHudInfo(): String = mode.value.name

    fun shouldControlFlight(): Boolean {
        val player = mc.player ?: return false
        val chest = player.getItemBySlot(EquipmentSlot.CHEST)
        return isEnabled && mode.value == Mode.Control && !player.isSpectator && !player.isPassenger() &&
            player.isFallFlying && chest.item == Items.ELYTRA && chest.maxDamage - chest.damageValue > 1
    }

    fun shouldFreezeControl(): Boolean {
        if (!shouldControlFlight()) return false
        val input = mc.player!!.input
        return input.moveVector.y == 0f && input.moveVector.x == 0f &&
            mc.options.keyJump.isDown == mc.options.keyShift.isDown
    }

    fun controlYaw(): Float {
        var yaw = mc.player?.yRot ?: return 0f
        val forward = mc.options.keyUp.isDown
        val back = mc.options.keyDown.isDown
        val left = mc.options.keyLeft.isDown
        val right = mc.options.keyRight.isDown
        if (forward && !back) {
            if (left && !right) yaw -= 45f
            else if (right && !left) yaw += 45f
        } else if (back && !forward) {
            yaw += 180f
            if (left && !right) yaw += 45f
            else if (right && !left) yaw -= 45f
        } else if (left && !right) yaw -= 90f
        else if (right && !left) yaw += 90f
        return Mth.wrapDegrees(yaw)
    }

    fun controlPitch(): Float {
        val player = mc.player ?: return 0f
        val boosted = mc.level?.entitiesForRendering()?.any {
            it is FireworkRocketEntity && it.isAlive && !it.isRemoved &&
                it.entityData.get(FireworkRocketEntity.DATA_ATTACHED_TO_TARGET).orElse(-1) == player.id
        } == true
        val moving = player.input.moveVector.y != 0f || player.input.moveVector.x != 0f
        val jumping = mc.options.keyJump.isDown && !mc.options.keyShift.isDown
        val sneaking = mc.options.keyShift.isDown && !mc.options.keyJump.isDown
        if (jumping) return if (boosted && !moving) -90f else -50f
        if (sneaking) return if (boosted && !moving) 90f else 50f
        return if (boosted) 0f else 0.1f
    }

    fun controlVector(): Vec3 = Vec3.directionFromRotation(controlPitch(), controlYaw())

    private enum class Mode(override val displayName: CharSequence) : DisplayEnum {
        Legacy("Legacy"),
        Control("Control")
    }

    private fun SafeClientEvent.legacyFlight(event: PlayerTravelEvent) {
        val jump = player.input.keyPresses.jump()
        val sneak = player.input.keyPresses.shift()
        val moving = player.input.moveVector.y != 0f || player.input.moveVector.x != 0f
        val yaw = player.calcMoveYaw()
        val inputX = if (moving) -sin(yaw) else 0.0
        val inputZ = if (moving) cos(yaw) else 0.0
        val look = Vec3.directionFromRotation(-upPitch.toFloat(), player.yRot)
        val lookDist = hypot(look.x, look.z)
        var x = player.deltaMovement.x
        var y = player.deltaMovement.y
        var z = player.deltaMovement.z
        val motionDist = hypot(x, z)
        val slowed = (player.getEffect(MobEffects.SLOWNESS)?.amplifier ?: -1) >= 5 &&
            (player.getEffect(MobEffects.RESISTANCE)?.amplifier ?: -1) >= 3
        val bypass = bypassXin && (turtleBypass || !slowed)
        val targetSpeed = if (jump) min(speed, 3.0) else speed

        // Compare against the last applied motion, not the configured speed or climb target.
        val interrupted = !moving || player.horizontalCollision || motionDist < 1.0E-4 ||
            lastFlightSpeed > 0.0 && motionDist < lastFlightSpeed * 0.5
        if (slowCheck && slowed && moving) {
            if (!wasGliding || interrupted || motionDist < rampedSpeed * 0.5) rampedSpeed = 0.0
            wasGliding = true
            rampedSpeed = min(rampedSpeed + upSpeed, targetSpeed)
        } else {
            wasGliding = false
            rampedSpeed = 0.0
        }
        val baseSpeed = if (slowCheck && slowed) rampedSpeed else targetSpeed
        if (!bypass || interrupted || !wasBypassGliding || slowCheck && slowed && rampedSpeed < targetSpeed) {
            bypassBoost = 0.0
        } else if (jump) {
            // Climbing consumes horizontal momentum; do not bank unused acceleration.
            bypassBoost = min(bypassBoost, max(0.0, motionDist - baseSpeed))
        } else {
            bypassBoost += bypassAccel
        }
        bypassBoost = bypassBoost.coerceIn(0.0, max(0.0, bypassMax - baseSpeed))
        wasBypassGliding = bypass && moving && !player.horizontalCollision
        val controlSpeed = if (bypass) min(baseSpeed + bypassBoost, bypassMax) else baseSpeed

        if (sneak) y = -downSpeed
        else if (!jump) y = -3.0E-11 * fallSpeed
        if (jump) {
            if (motionDist > upFactor / 10.0 && lookDist > 1.0E-8) {
                val lift = motionDist * 0.01325
                y += lift * 3.2
                x -= look.x * lift / lookDist
                z -= look.z * lift / lookDist
            } else {
                x = inputX * controlSpeed
                z = inputZ * controlSpeed
            }
        }
        if (lookDist > 1.0E-8) {
            x += (look.x / lookDist * motionDist - x) * 0.1
            z += (look.z / lookDist * motionDist - z) * 0.1
        }
        if (!jump) {
            x = inputX * controlSpeed
            z = inputZ * controlSpeed
        }
        // Keep Nyx Control's per-axis drag factors.
        if (!noDrag) {
            x *= 0.98f.toDouble()
            y *= 0.99f.toDouble()
            z *= 0.99f.toDouble()
        }
        val finalSpeed = hypot(x, z)
        if (speedLimit && !bypass && finalSpeed > maxSpeed) {
            x *= maxSpeed / finalSpeed
            z *= maxSpeed / finalSpeed
        }
        if (bypass && jump) bypassBoost = min(bypassBoost, max(0.0, finalSpeed - baseSpeed))
        lastFlightSpeed = if (wasBypassGliding) hypot(x, z) else 0.0
        player.setDeltaMovement(x, y, z)
        event.cancel()
    }
}
