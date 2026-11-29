package dev.dyzjct.kura.module.modules.player

import dev.dyzjct.kura.util.inventory.armorItems
import dev.dyzjct.kura.util.world.isOf
import dev.dyzjct.kura.Kura
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.event.eventbus.StageType
import dev.dyzjct.kura.event.eventbus.listener
import dev.dyzjct.kura.event.events.ConnectionEvent
import dev.dyzjct.kura.event.events.PacketEvents
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.manager.CombatManager
import dev.dyzjct.kura.manager.FriendManager
import dev.dyzjct.kura.manager.HotbarManager.serverSideItem
import dev.dyzjct.kura.module.modules.combat.AutoEXP
import dev.dyzjct.kura.module.modules.movement.HoleSnap
import dev.dyzjct.kura.util.concurrent.runSafe
import dev.dyzjct.kura.util.entity.EntityUtils
import dev.dyzjct.kura.util.inventory.getEnchantmentLevel
import dev.dyzjct.kura.util.math.RandomUtil
import dev.dyzjct.kura.util.time.TickTimer
import net.minecraft.world.item.enchantment.Enchantments
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Items
import net.minecraft.network.protocol.game.ServerboundUseItemPacket
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket
import net.minecraft.ChatFormatting
import net.minecraft.world.InteractionHand
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object Timer : Module(
    name = "Timer", description = "Changes your client tick speed", category = Category.PLAYER
) {
    private val speed = fsetting("Speed", 1.2f, 1f, 10f)
    private val xp = fsetting("WhileXP", 1.7f, 1f, 2f)
    private val packetControl = bsetting("PacketControl", true)
    private val controlMode = msetting("ControlMode", ControlMode.NCP).isTrue(packetControl)
    private val smart = bsetting("Smart", true).isTrue(packetControl).enumIs(controlMode, ControlMode.NCP)
    private val enemyRange = fsetting("EnemyRange", 8f, 2f, 16f).isTrue(smart).isTrue(packetControl).enumIs(controlMode, ControlMode.NCP)
    private val lowHealth = fsetting("LowHealth", 12f, 1f, 20f).isTrue(smart).isTrue(packetControl).enumIs(controlMode, ControlMode.NCP)
    private val repairBelow = fsetting("RepairBelow%", 40f, 10f, 90f).isTrue(smart).isTrue(packetControl).enumIs(controlMode, ControlMode.NCP)
    private val resend = bsetting("ResendMixed", true).isTrue(packetControl).enumIs(controlMode, ControlMode.Legacy)
    private val csgo = bsetting("CSGO", false).isTrue(packetControl).enumIs(controlMode, ControlMode.Legacy)
    // Local boost budget; normal movement keeps running even when credit is exhausted.
    private const val NCP_PACKET_RATE = 21.0
    private const val NCP_BURST_PACKETS = 4.0
    private const val NCP_RECOVERY_NS = 6_500_000_000L
    private var ncpRate = NCP_PACKET_RATE
    private var ncpCredits = NCP_BURST_PACKETS
    private var ncpUpdatedAt = 0L
    private var ncpReservedPackets = 0
    private var ncpPauseUntil = 0L
    private var ncpAccelerated = false
    private var ncpCharging = false
    private var ncpCanBoost = false
    private var ncpMultiplier = 1f
    private var boostReason = ""
    @Volatile private var lastXpUse = 0L
    private val packetListReset = TickTimer()
    private var normalPos = 0
    private var normalLookPos = 0
    private var rotationMode = 1
    private var lastYaw = 0f
    private var lastPitch = 0f

    init {
        // Observe all uncancelled movement sends, including those from other modules.
        listener<PacketEvents.Send>(Int.MIN_VALUE, true) { event ->
            if (event.packet is ServerboundMovePlayerPacket && !event.cancelled) recordMovementPacket()
            val packet = event.packet
            if (isEnabled && AutoEXP.isEnabled && packet is ServerboundUseItemPacket && !event.cancelled) {
                runSafe {
                    val stack = if (packet.hand == InteractionHand.MAIN_HAND) player.serverSideItem else player.offhandItem
                    if (stack.isOf(Items.EXPERIENCE_BOTTLE)) lastXpUse = System.nanoTime()
                }
            }
        }
        listener<ConnectionEvent.Disconnect>(true) { resetPacketBudget() }

        onPacketReceive { event ->
            if (packetControl.value && controlMode.value == ControlMode.NCP
                && event.packet is ClientboundPlayerPositionPacket
            ) {
                onPositionCorrection()
            }
        }

        onPacketSend { event ->
            if (!packetControl.value || controlMode.value != ControlMode.Legacy
                || AutoEXP.isEnabled || event.cancelled
            ) return@onPacketSend

            if (event.packet is ServerboundMovePlayerPacket.Pos && rotationMode == 1) {
                normalPos++
                if (normalPos > 1) {
                    rotationMode = if (normalLookPos > 1 && resend.value) 3 else 2
                }
            } else if (event.packet is ServerboundMovePlayerPacket.PosRot && rotationMode == 2) {
                normalLookPos++
                if (normalLookPos > 1) {
                    rotationMode = if (normalPos > 1 && resend.value) 3 else 1
                }
            }
        }

        onMotion { event ->
            if (event.stageType != StageType.START) return@onMotion

            val smartCycling = packetControl.value && controlMode.value == ControlMode.NCP && smart.value
            boostReason = if (smartCycling) timerDemand() else ""
            ncpCanBoost = if (smartCycling) boostReason.isNotEmpty()
            else AutoEXP.isEnabled || EntityUtils.isMoving() || !player.onGround()
            Kura.TICK_TIMER = when {
                smartCycling && !ncpCanBoost -> 1f
                smartCycling -> if (boostReason == "Mend") xp.value else speed.value
                AutoEXP.isEnabled -> xp.value
                else -> speed.value
            }
            if (!packetControl.value || controlMode.value != ControlMode.Legacy || AutoEXP.isEnabled) return@onMotion

            if (packetListReset.tickAndReset(50)) {
                normalPos = 0
                normalLookPos = 0
                rotationMode = 1
                lastYaw = player.yRot
                lastPitch = player.xRot
            }

            when (rotationMode) {
                1 -> {
                    if (EntityUtils.isMoving()) event.setRotation(lastYaw, lastPitch)
                }

                2, 3 -> {
                    if (csgo.value) {
                        event.setRotation(
                            RandomUtil.nextFloat(0f, if (rotationMode == 2) 180f else 360f),
                            RandomUtil.nextFloat(if (rotationMode == 2) 1f else 0f, 90f)
                        )
                    } else {
                        event.setRotation(
                            lastYaw + RandomUtil.nextFloat(1f, 3f),
                            lastPitch + RandomUtil.nextFloat(1f, 3f)
                        )
                    }
                }
            }
        }
    }

    private fun SafeClientEvent.timerDemand(): String {
        if (mc.gui.screen() != null || !player.isAlive || player.isSpectator || player.isPassenger()
            || player.isFallFlying || player.abilities.flying || player.isInWater || player.isInLava
            || player.isUsingItem
        ) return ""

        val forward = player.input.moveVector.y.toDouble()
        val sideways = player.input.moveVector.x.toDouble()
        val moving = (forward != 0.0 || sideways != 0.0) && !player.isShiftKeyDown && !player.horizontalCollision
        val rangeSq = enemyRange.value.toDouble() * enemyRange.value
        fun validEnemy(entity: Player) = entity !== player && entity.isAlive && !entity.isSpectator
            && entity.level() === world && !FriendManager.isTeammate(entity) && player.distanceToSqr(entity) <= rangeSq
        val target = (CombatManager.target as? Player)?.takeIf { validEnemy(it) }
        val enemy = target ?: world.players().asSequence().filter { validEnemy(it) }.minByOrNull { player.distanceToSqr(it) }
        val offset = enemy?.position()?.subtract(player.position())
        val yaw = Math.toRadians(player.yRot.toDouble())
        val dx = sideways * cos(yaw) - forward * sin(yaw)
        val dz = forward * cos(yaw) + sideways * sin(yaw)
        val distanceSq = offset?.horizontalDistanceSqr() ?: 0.0
        val direction = if (moving && offset != null && distanceSq > 0.01) {
            (dx * offset.x + dz * offset.z) / sqrt((dx * dx + dz * dz) * distanceSq)
        } else 0.0

        if (moving && (player.hurtTime > 0 || enemy != null && player.health + player.absorptionAmount <= lowHealth.value)
            && (enemy == null || direction < 0.25)
        ) return "Escape"
        if (HoleSnap.isSnapping && !player.horizontalCollision && !player.isShiftKeyDown
            && player.deltaMovement.horizontalDistanceSqr() > 0.0001
        ) return "Hole"
        if (AutoEXP.isEnabled && lastXpUse != 0L && System.nanoTime() - lastXpUse in 0L..250_000_000L
            && player.armorItems.any {
                it.isDamageableItem && it.damageValue > 0 && (it.maxDamage - it.damageValue) * 100f / it.maxDamage <= repairBelow.value
                    && it.getEnchantmentLevel(Enchantments.MENDING) > 0
            }
        ) return "Mend"
        if (moving && enemy != null && (target != null || mc.options.keyAttack.isDown)
            && distanceSq > 6.25 && direction > 0.5 && abs(enemy.y - player.y) < 2.0 && player.hasLineOfSight(enemy)
        ) return "Chase"
        return ""
    }

    override fun onEnable() {
        reset()
        runSafe {
            lastYaw = player.yRot
            lastPitch = player.xRot
        }
    }

    override fun onDisable() {
        reset()
    }

    override fun onLogout() {
        reset()
        resetPacketBudget()
    }

    @Synchronized
    override fun getHudInfo(): String =
        if (packetControl.value && controlMode.value == ControlMode.NCP) {
            val state = getTimerHudState()
            "NCP ${String.format(Locale.ROOT, "%.2f", state.multiplier)}x ${state.status}"
        } else if (!packetControl.value || controlMode.value == ControlMode.Continuous) {
            "Continuous ${String.format(Locale.ROOT, "%.2f", ncpMultiplier)}x"
        } else {
            "${ChatFormatting.RED}$rotationMode"
        }

    data class HudState(val progress: Float, val status: String, val multiplier: Float, val cycling: Boolean)

    @Synchronized
    fun getTimerHudState(): HudState {
        val cycling = packetControl.value && controlMode.value == ControlMode.NCP
        val remaining = ncpPauseUntil - System.nanoTime()
        val status = when {
            !isEnabled -> "Disabled"
            !cycling -> if (packetControl.value && controlMode.value == ControlMode.Legacy) "Legacy" else "Continuous"
            remaining > 0 -> "Recovery ${(remaining + 999_999_999L) / 1_000_000_000L}s"
            ncpRate <= 20.0 -> "Normal"
            ncpCharging -> if (boostReason.isEmpty()) "Charging" else "Charging: $boostReason"
            smart.value && !ncpCanBoost -> "Standby"
            !ncpCanBoost || ncpMultiplier <= 1f -> "Ready"
            else -> if (boostReason.isEmpty()) "Boost" else "Boost: $boostReason"
        }
        return HudState(
            if (isEnabled && cycling) (ncpCredits / NCP_BURST_PACKETS).toFloat().coerceIn(0f, 1f) else 0f,
            status, if (isEnabled) ncpMultiplier else 1f, cycling
        )
    }

    @Synchronized
    fun limitTickMultiplier(multiplier: Float, frameTicks: Float, tickDelta: Float): Float {
        val now = System.nanoTime()
        refillPacketBudget(now)
        ncpReservedPackets = 0
        var result = if (isEnabled && packetControl.value && controlMode.value == ControlMode.Continuous) {
            // Apply the requested speed every frame, even if another module writes TICK_TIMER.
            if (AutoEXP.isEnabled) xp.value else speed.value
        } else {
            multiplier
        }
        if (isEnabled && packetControl.value && controlMode.value == ControlMode.NCP) {
            if (smart.value && (mc.gui.screen() != null || mc.player?.isAlive != true)) {
                ncpCanBoost = false
                boostReason = ""
            }
            if (now < ncpPauseUntil || ncpCredits < 1.0) ncpCharging = true
            if (ncpCharging && now >= ncpPauseUntil && ncpCredits >= NCP_BURST_PACKETS) {
                ncpCharging = false
            }
            if (ncpCharging || !ncpCanBoost || now < ncpPauseUntil || ncpRate <= 20.0) {
                result = result.coerceAtMost(1f)
            }
            if (frameTicks > 0f) {
                val available = ncpCredits.toInt().coerceAtLeast(0)
                // Budget only acceleration. Normal movement must never wait for packet credit.
                val maxFrameTicks = (available + 1f - tickDelta - 0.0001f).coerceAtLeast(0f)
                val maxMultiplier = if (available > 0) maxFrameTicks / frameTicks else 1f
                result = result.coerceAtMost(maxMultiplier).coerceAtLeast(multiplier.coerceAtMost(1f))
                ncpReservedPackets = (tickDelta + frameTicks * result).toInt().coerceIn(0, available)
                ncpCredits -= ncpReservedPackets
                if (ncpCredits < 1.0) ncpCharging = true
            }
            if (result > 1f) ncpAccelerated = true
        }
        ncpMultiplier = result
        return result
    }

    @Synchronized
    private fun recordMovementPacket() {
        refillPacketBudget(System.nanoTime())
        if (ncpReservedPackets > 0) ncpReservedPackets--
        else ncpCredits -= 1.0
        if (ncpCredits < 1.0) ncpCharging = true
    }

    private fun refillPacketBudget(now: Long) {
        if (ncpUpdatedAt != 0L) {
            ncpCredits = (ncpCredits + (now - ncpUpdatedAt).coerceAtLeast(0L) / 1_000_000_000.0 * ncpRate)
                .coerceAtMost(NCP_BURST_PACKETS)
        }
        ncpUpdatedAt = now
    }

    @Synchronized
    private fun onPositionCorrection() {
        if (!ncpAccelerated) return
        val now = System.nanoTime()
        refillPacketBudget(now)
        if (now >= ncpPauseUntil) ncpRate = (ncpRate - 0.5).coerceAtLeast(20.0)
        ncpPauseUntil = now + NCP_RECOVERY_NS
        ncpCredits = ncpCredits.coerceAtMost(0.0)
        ncpReservedPackets = 0
        ncpCharging = true
    }

    @Synchronized
    private fun resetPacketBudget() {
        ncpRate = NCP_PACKET_RATE
        ncpCredits = NCP_BURST_PACKETS
        ncpUpdatedAt = 0L
        ncpReservedPackets = 0
        ncpPauseUntil = 0L
        ncpAccelerated = false
        ncpCharging = false
    }

    @Synchronized
    private fun reset() {
        Kura.TICK_TIMER = 1f
        // Module toggles must not replenish credit or forget recent corrections.
        ncpReservedPackets = 0
        ncpCanBoost = false
        ncpMultiplier = 1f
        boostReason = ""
        lastXpUse = 0L
        packetListReset.reset()
        normalPos = 0
        normalLookPos = 0
        rotationMode = 1
    }

    private enum class ControlMode {
        Continuous, NCP, Legacy
    }
}
