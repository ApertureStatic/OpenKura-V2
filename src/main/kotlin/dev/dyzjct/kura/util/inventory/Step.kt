package dev.dyzjct.kura.util.inventory

import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.util.inventory.InvUtils.clickSlot
import net.minecraft.world.inventory.Slot
import net.minecraft.world.inventory.ContainerInput

object InstantFuture : StepFuture {
    override fun timeout(timeout: Long): Boolean {
        return true
    }

    override fun confirm() {
    }
}

class Click(
    private val windowID: Int,
    private val slot: Slot,
    private val mouseButton: Int,
    private val type: ContainerInput
) : Step {
    override fun run(event: SafeClientEvent): ClickFuture {
        val id = event.clickSlot(windowID, slot, mouseButton, type)
        return ClickFuture(id)
    }
}

class ClickFuture(
    val id: Int,
) : StepFuture {
    private val time = System.currentTimeMillis()
    private var confirmed = false

    override fun timeout(timeout: Long): Boolean {
        return confirmed || System.currentTimeMillis() - time > timeout
    }

    override fun confirm() {
        confirmed = true
    }
}

interface Step {
    fun run(event: SafeClientEvent): StepFuture
}

interface StepFuture {
    fun timeout(timeout: Long): Boolean
    fun confirm()
}
