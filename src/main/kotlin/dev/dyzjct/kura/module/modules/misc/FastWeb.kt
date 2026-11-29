package dev.dyzjct.kura.module.modules.misc

import dev.dyzjct.kura.Kura
import dev.dyzjct.kura.event.eventbus.StageType
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.setting.ModeSetting
import dev.dyzjct.kura.util.entity.EntityUtils.isInWeb
import net.minecraft.world.level.block.WebBlock
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3

object FastWeb : Module(name = "FastWeb", category = Category.MISC) {
    val mode = msetting("Mode", Mode.Vanilla)
    val onlySneak by bsetting("OnlySneak", true)
    private val grim = bsetting("Grim", false)
    private val abortPacket by bsetting("AbortPacket", true).isTrue(grim)
    val xZSlow by dsetting("XZSpeed", 25.0, 0.0, 100.0, 0.1).enumIs(mode, Mode.Custom)
    val ySlow by dsetting("YSpeed", 100.0, 0.0, 100.0, 0.1).enumIs(mode, Mode.Custom)
    private val speed by fsetting("Speed", 3f, 0f, 8f).isTrue {
        mode.value == Mode.Vanilla || mode.value == Mode.Strict
    }
    private var timerSpeed: Float? = null

    init {
        mode.onChange<ModeSetting<*>> { _ -> resetTimer() }
        onMotion { event ->
            if (event.stageType != StageType.START) return@onMotion

            val active = mc.options.keyShift.isDown || !onlySneak
            val work = !player.onGround() && active && isInWeb(player)
            if (work && mode.value == Mode.Vanilla) {
                player.setDeltaMovement(player.deltaMovement.x, -speed.toDouble(), player.deltaMovement.z)
            }
            if (work && mode.value == Mode.Strict) {
                Kura.TICK_TIMER = speed
                timerSpeed = speed
            } else {
                resetTimer()
            }

            if (grim.value && active) {
                for (x in 2 downTo -1) for (y in 2 downTo -1) for (z in 2 downTo -1) {
                    val pos = BlockPos.containing(player.x + x, player.y + y, player.z + z)
                    val center = Vec3.atCenterOf(pos)
                    if (player.position().distanceToSqr(center) > 1.0
                        && player.eyePosition.distanceToSqr(center) > 1.0
                    ) continue
                    if (world.getBlockState(pos).block !is WebBlock) continue

                    if (abortPacket) {
                        connection.send(ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK, pos, Direction.DOWN))
                    }
                    connection.send(ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, pos, Direction.DOWN))
                }
            }
        }
    }

    override fun onDisable() = resetTimer()

    override fun onLogout() = resetTimer()

    override fun getHudInfo(): String = mode.value.name

    private fun resetTimer() {
        if (timerSpeed != null && Kura.TICK_TIMER == timerSpeed) Kura.TICK_TIMER = 1f
        timerSpeed = null
    }

    enum class Mode {
        Vanilla, Strict, Custom, Ignore
    }
}
