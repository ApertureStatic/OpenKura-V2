package dev.dyzjct.kura.module.modules.movement

import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.util.time.TickTimer
import dev.dyzjct.kura.util.time.TimerUtils
import dev.dyzjct.kura.event.events.player.PlayerMoveEvent
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.util.interfaces.DisplayEnum
import dev.dyzjct.kura.util.world.noCollision
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket.PosRot
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket
import net.minecraft.world.phys.AABB
import kotlin.math.cos
import kotlin.math.sin

object Flight : Module(
    name = "Flight",
    description = "",
    category = Category.MOVEMENT
) {

    private val mode = msetting("Mode", Mode.Vanilla)
    private val hSpeed by dsetting("Horizontal", 1.0, 0.0, 10.0).enumIsNot(mode, Mode.MatrixJump)
    private val vSpeed by dsetting("Vertical", 1.0, 0.0, 10.0).enumIsNot(mode, Mode.MatrixJump)
    private var glide = bsetting("Glide", true).enumIsNot(mode, Mode.MatrixJump)
    private var glideSpeed by dsetting("GlideSpeed", 0.0, 0.0, 10.0, 0.01).isTrue(glide)
        .enumIsNot(mode, Mode.MatrixJump)
    private val autoToggle by bsetting("AutoToggle", false).enumIsNot(mode, Mode.MatrixJump)

    private var groundTimer = TimerUtils()
    private var prevX = 0.0
    private var prevY = 0.0
    private var prevZ = 0.0
    private var onPosLook = false
    private var flyTicks = 0


    init {
        safeEventListener<PlayerMoveEvent> {
            when (mode.value) {
                Mode.Vanilla -> {
                    player.abilities.flying = false
                    val dir = forward(hSpeed)
                    player.setDeltaMovement(dir[0], 0.0, dir[1])
                    if (!player.minorHorizontalCollision && glide.value) player.setDeltaMovement(player.deltaMovement.add(0.0, -glideSpeed.toDouble(), 0.0))
                    if (mc.options.keyJump.isDown) player.deltaMovement =
                        player.deltaMovement.add(0.0, vSpeed, 0.0)
                    if (mc.options.keyShift.isDown) player.deltaMovement =
                        player.deltaMovement.add(0.0, -vSpeed, 0.0)
                    handleVanillaKickBypass()
                }

                Mode.AirJump -> {
                    if (world.getBlockCollisions(
                            player,
                            player.boundingBox.inflate(0.5, 0.0, 0.5)
                                .move(0.0, -1.0, 0.0)
                        ).iterator().hasNext()
                    ) {
                        player.setOnGround(true)
                        player.jumpFromGround()
                    }
                }

                Mode.MatrixGlide -> {
                    if (player.onGround()) {
                        player.jumpFromGround()
                        flyTicks = 5
                    } else if (flyTicks > 0) {
                        val dir: DoubleArray = forward(hSpeed.toDouble())
                        player.setDeltaMovement(dir[0], -0.04, dir[1])
                        flyTicks--
                    }
                }
            }
        }

        onLoop {
            if (mode.value != Mode.MatrixJump) return@onLoop
            player.abilities.flying = false
            player.setDeltaMovement(0.0, 0.0, 0.0)

            if (mc.options.keyJump.isDown) player.deltaMovement = player.deltaMovement.add(0.0, vSpeed.toDouble(), 0.0)
            if (mc.options.keyShift.isDown) player.deltaMovement = player.deltaMovement.add(0.0, -vSpeed.toDouble(), 0.0)

            val dir: DoubleArray = forward(hSpeed.toDouble())
            player.setDeltaMovement(dir[0], player.deltaMovement.y, dir[1])
        }

        onPacketReceive {
            if (mode.value == Mode.MatrixJump) {
                if (it.packet is ClientboundPlayerPositionPacket) {
                    onPosLook = true
                    prevX = player.deltaMovement.x
                    prevY = player.deltaMovement.y
                    prevZ = player.deltaMovement.z
                }
            }
        }

        onPacketSend {
            if (mode.value == Mode.MatrixJump) {
                if (it.packet is PosRot) {
                    if (onPosLook) {
                        player.setDeltaMovement(prevX, prevY, prevZ)
                        onPosLook = false
                        if (autoToggle) disable()
                    }
                }
            }

        }
    }

    private fun SafeClientEvent.handleVanillaKickBypass() {
        if (groundTimer.tickAndReset(1000)) {
            val ground = calculateGround()
            connection.send(PosRot(player.x, ground, player.z, player.yRot, player.xRot, true, player.horizontalCollision))
            connection.send(PosRot(player.x, player.y, player.z, player.yRot, player.xRot, true, player.horizontalCollision))
        }
    }

    private fun SafeClientEvent.calculateGround(): Double {
        val playerBoundingBox = player.boundingBox
        var blockHeight = 1.0

        var ground = player.y
        while (ground > 0.0) {
            val customBox = AABB(
                playerBoundingBox.maxX,
                ground + blockHeight,
                playerBoundingBox.maxZ,
                playerBoundingBox.minX,
                ground,
                playerBoundingBox.minZ
            )
            if (world.noCollision(customBox)) {
                if (blockHeight <= 0.05) return ground + blockHeight
                ground += blockHeight
                blockHeight = 0.05
            }
            ground -= blockHeight
        }

        return 0.0
    }

    private fun SafeClientEvent.forward(d: Double): DoubleArray {
        var f = player.input.moveVector.y
        var f2 = player.input.moveVector.x
        var f3 = player.yRot
        if (f != 0.0f) {
            if (f2 > 0.0f) {
                f3 += (if (f > 0.0f) -45 else 45).toFloat()
            } else if (f2 < 0.0f) {
                f3 += (if (f > 0.0f) 45 else -45).toFloat()
            }
            f2 = 0.0f
            if (f > 0.0f) {
                f = 1.0f
            } else if (f < 0.0f) {
                f = -1.0f
            }
        }
        val d2 = sin(Math.toRadians((f3 + 90.0f).toDouble()))
        val d3 = cos(Math.toRadians((f3 + 90.0f).toDouble()))
        val d4 = f * d * d3 + f2 * d * d2
        val d5 = f * d * d2 - f2 * d * d3
        return doubleArrayOf(d4, d5)
    }

    private enum class Mode(override val displayName: CharSequence) : DisplayEnum {
        Vanilla("Vanilla"),
        MatrixJump("MatrixJump"),
        AirJump("AirJump"),
        MatrixGlide("MatrixGlide")
    }

}
