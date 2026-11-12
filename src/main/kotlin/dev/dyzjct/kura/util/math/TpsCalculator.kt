package dev.dyzjct.kura.util.math

import dev.dyzjct.kura.event.events.ConnectionEvent
import dev.dyzjct.kura.event.events.PacketEvents
import dev.dyzjct.kura.event.eventbus.AlwaysListening
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.event.eventbus.listener
import dev.dyzjct.kura.util.system.CircularArray
import net.minecraft.network.packet.s2c.play.WorldTimeUpdateS2CPacket

object TpsCalculator : AlwaysListening {
    private val tickRates = CircularArray(120, 20.0f)
    private var timeLastTimeUpdate = -1L

    val tickRate: Float
        get() = tickRates.average().toFloat()

    val adjustTicks: Float
        get() = tickRates.average().toFloat() - 20.0f

    val multiplier: Float
        get() = 20.0f / tickRate.coerceAtLeast(0.1f)

    init {
        listener<PacketEvents.Receive> {
            if (it.packet !is WorldTimeUpdateS2CPacket) return@listener

            if (timeLastTimeUpdate != -1L) {
                val timeElapsed = (System.nanoTime() - timeLastTimeUpdate) / 1E9
                tickRates.add((20.0 / timeElapsed).coerceIn(0.0, 20.0).toFloat())
            }

            timeLastTimeUpdate = System.nanoTime()
        }

        listener<ConnectionEvent.Join> {
            reset()
        }
    }

    fun call() {
        // Compatibility method with legacy LagCompensator
    }

    fun SafeClientEvent.globalInfoPingValue(): Int {
        connection.playerList?.let { playerList ->
            for (players in playerList) {
                players?.let { entry ->
                    entry.profile?.let { profile ->
                        if (profile.id == player.uuid) {
                            return entry.latency
                        }
                    }
                }
            }
        }
        return -1
    }

    private fun reset() {
        tickRates.clear()
        timeLastTimeUpdate = -1L
    }
}

typealias LagCompensator = TpsCalculator
