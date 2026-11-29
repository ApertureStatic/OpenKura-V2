package dev.dyzjct.kura.manager

import dev.dyzjct.kura.event.eventbus.AlwaysListening
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.event.eventbus.listener
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.event.events.ConnectionEvent
import dev.dyzjct.kura.event.events.PacketEvents
import dev.dyzjct.kura.event.events.WorldEvent
import dev.dyzjct.kura.event.events.player.PlayerMotionEvent
import dev.dyzjct.kura.module.modules.client.CombatSystem
import dev.dyzjct.kura.module.modules.client.CombatSystem.SwitchMode
import dev.dyzjct.kura.module.modules.player.PacketMine
import dev.dyzjct.kura.util.interfaces.MinecraftWrapper
import dev.dyzjct.kura.util.inventory.*
import dev.dyzjct.kura.util.inventory.slot.allSlots
import dev.dyzjct.kura.util.inventory.slot.offhandSlot
import dev.dyzjct.kura.util.time.TickTimer
import dev.dyzjct.kura.util.world.isOf
import net.minecraft.client.player.LocalPlayer
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack

@Suppress("NOTHING_TO_INLINE")
object HotbarManager : AlwaysListening, MinecraftWrapper {
    @Volatile
    var serverSideHotbar: Int = 0
        private set

    @Volatile
    var serverSynced: Boolean = false
        private set

    @Volatile
    var swapTime: Long = 0L
        private set

    @Volatile
    var onlyItem: Item? = null

    private var switchDepth: Int = 0
    private var savedClientSlot: Int = -1

    private val syncTick = TickTimer()
    private val cursorTick = TickTimer()

    val isSwitching: Boolean
        get() = synchronized(HotbarManager) { switchDepth > 0 }

    val LocalPlayer.serverSideItem: ItemStack
        get() {
            val slot = if (serverSynced && serverSideHotbar in 0..8) {
                serverSideHotbar
            } else {
                inventory.selectedSlot.coerceIn(0, 8)
            }
            return inventory.getItem(slot)
        }

    val LocalPlayer.logicalSelectedSlot: Int
        get() = synchronized(HotbarManager) {
            if (switchDepth > 0 && savedClientSlot in 0..8) savedClientSlot else inventory.selectedSlot
        }

    fun onInit() {
        listener<PacketEvents.Send>(Int.MIN_VALUE) { event ->
            if (event.cancelled) return@listener
            val packet = event.packet as? ServerboundSetCarriedItemPacket ?: return@listener
            val slot = packet.slot
            if (slot in 0..8) {
                synchronized(HotbarManager) {
                    serverSideHotbar = slot
                    serverSynced = true
                    swapTime = System.currentTimeMillis()
                }
            }
        }

        listener<PacketEvents.Receive>(Int.MIN_VALUE) { event ->
            if (event.cancelled) return@listener
            val packet = event.packet as? ClientboundSetHeldSlotPacket ?: return@listener
            val slot = packet.slot()
            if (slot in 0..8) {
                synchronized(HotbarManager) {
                    serverSideHotbar = slot
                    serverSynced = true
                    swapTime = System.currentTimeMillis()
                }
            }
        }

        listener<WorldEvent.Unload>(Int.MIN_VALUE) {
            resetState()
        }

        listener<ConnectionEvent.Disconnect>(Int.MIN_VALUE) {
            resetState()
        }

        safeEventListener<PlayerMotionEvent> {
            if (!isSwitching && syncTick.tickAndReset(5000)) {
                syncSelected()
            }
            if (!isSwitching &&
                mc.gui.screen() == null &&
                player.containerMenu === player.inventoryMenu &&
                !player.containerMenu.carried.isEmpty &&
                cursorTick.tickAndReset(100)
            ) {
                clearCursorStack()
            }
        }
    }

    private fun resetState() = synchronized(HotbarManager) {
        serverSideHotbar = 0
        serverSynced = false
        swapTime = 0L
        switchDepth = 0
        savedClientSlot = -1
        onlyItem = null
    }

    inline fun <T> withOnlyItem(item: Item, block: () -> T): T = synchronized(HotbarManager) {
        val previous = onlyItem
        onlyItem = item
        try {
            block()
        } finally {
            onlyItem = previous
        }
    }

    fun SafeClientEvent.syncSelected(force: Boolean = false) = synchronized(HotbarManager) {
        if (mc.player !== player) return@synchronized
        val selected = player.inventory.selectedSlot
        if (selected !in 0..8) return@synchronized
        if (force || !serverSynced || serverSideHotbar != selected || playerController.carriedIndex != selected) {
            playerController.carriedIndex = selected
            connection.send(ServerboundSetCarriedItemPacket(selected))
        }
    }

    fun SafeClientEvent.sendSlotPacket(slot: Int) = synchronized(HotbarManager) {
        if (mc.player !== player || slot !in 0..8) return@synchronized
        connection.send(ServerboundSetCarriedItemPacket(slot))
    }

    fun SafeClientEvent.doSwap(slot: Int, forcePacket: Boolean = false) = synchronized(HotbarManager) {
        if (mc.player !== player || slot !in 0..8) return@synchronized
        player.inventory.selectedSlot = slot
        if (forcePacket || !serverSynced || serverSideHotbar != slot || playerController.carriedIndex != slot) {
            playerController.carriedIndex = slot
            connection.send(ServerboundSetCarriedItemPacket(slot))
        }
    }

    fun SafeClientEvent.resetHotbar() = syncSelected(force = true)

    fun SafeClientEvent.spoofHotbar(slot: HotbarSlot) = doSwap(slot.hotbarSlot)

    fun SafeClientEvent.spoofHotbar(slot: Int) = doSwap(slot)

    fun SafeClientEvent.spoofHotbar(slot: HotbarSlot, block: () -> Unit): Boolean =
        withSlot(slot.hotbarSlot, SwitchMode.Silent, block = block)

    fun SafeClientEvent.spoofHotbar(slot: Int, block: () -> Unit): Boolean =
        withSlot(slot, SwitchMode.Silent, block = block)

    fun SafeClientEvent.swapSpoof(slot: HotbarSlot, block: () -> Unit): Boolean =
        withSlot(slot.hotbarSlot, SwitchMode.Bypass, block = block)

    fun SafeClientEvent.bypassTo(slot: HotbarSlot): Boolean =
        inventorySwap(slot.hotbarSlot)

    inline fun SafeClientEvent.pickUpSpoof(slot: HotbarSlot, crossinline block: () -> Unit) {
        synchronized(HotbarManager) {
            inventoryTaskNow {
                pickUp(slot)
                action { block.invoke() }
                pickUp(slot)
            }
        }
    }

    inline fun SafeClientEvent.spoofOffhand(slot: Slot, crossinline block: () -> Unit) {
        synchronized(HotbarManager) {
            inventoryTaskNow {
                val offhand = player.offhandSlot
                pickUp(slot)
                pickUp(offhand)
                action { block.invoke() }
                pickUp(slot)
                pickUp(offhand)
            }
        }
    }

    inline fun SafeClientEvent.moveInv(slot: Int, crossinline block: () -> Unit) {
        synchronized(HotbarManager) {
            inventoryTaskNow {
                quickMove(player.allSlots[slot])
                block.invoke()
            }
        }
    }

    fun SafeClientEvent.clearCursorStack(allowWhenScreenOpen: Boolean = false): Boolean = synchronized(HotbarManager) {
        if (!mc.isSameThread || mc.player !== player) return@synchronized false
        val handler = player.containerMenu
        if (handler !== player.inventoryMenu) return@synchronized false
        if (handler.carried.isEmpty) return@synchronized true
        if (!allowWhenScreenOpen && mc.gui.screen() != null) return@synchronized false

        val playerSlots = handler.slots
            .filter { it.container === player.inventory && it.containerSlot in 0..35 }
            .sortedBy { if (it.containerSlot >= 9) 0 else 1 }

        for (slot in playerSlots) {
            val cursor = handler.carried
            if (cursor.isEmpty) return@synchronized true
            val existing = slot.item
            if (!existing.isEmpty && existing.isStackable && existing.count < existing.maxStackSize
                && ItemStack.isSameItemSameComponents(existing, cursor) && slot.mayPlace(cursor)
            ) {
                playerController.handleContainerInput(handler.containerId, slot.index, 0, ContainerInput.PICKUP, player)
            }
        }

        if (!handler.carried.isEmpty) {
            val cursor = handler.carried
            val emptySlot = playerSlots.firstOrNull { it.item.isEmpty && it.mayPlace(cursor) }
            if (emptySlot != null) {
                playerController.handleContainerInput(handler.containerId, emptySlot.index, 0, ContainerInput.PICKUP, player)
            }
        }

        handler.carried.isEmpty
    }

    fun SafeClientEvent.canInventorySwap(): Boolean =
        mc.player === player && player.containerMenu === player.inventoryMenu

    fun SafeClientEvent.prepareInventorySwap(): Boolean {
        if (!canInventorySwap()) return false
        if (mc.isSameThread && mc.gui.screen() == null && !player.containerMenu.carried.isEmpty) {
            clearCursorStack(allowWhenScreenOpen = false)
        }
        return true
    }

    fun SafeClientEvent.findItemSlot(item: Item): Int? = synchronized(HotbarManager) {
        if (mc.player !== player) return@synchronized null
        if (onlyItem != null && onlyItem != item) return@synchronized null
        val selected = player.inventory.selectedSlot
        if (selected !in 0..8) return@synchronized null
        if (mc.isSameThread && mc.gui.screen() == null &&
            player.containerMenu === player.inventoryMenu &&
            !player.containerMenu.carried.isEmpty
        ) {
            clearCursorStack(allowWhenScreenOpen = false)
        }
        val heldStack = player.inventory.getItem(selected)
        if (!heldStack.isEmpty && heldStack.isOf(item)) return@synchronized selected
        val mode = CombatSystem.switchMode.value as SwitchMode
        if (mode == SwitchMode.None) return@synchronized null
        val canInv = mode == SwitchMode.Bypass && canInventorySwap()
        (0 until if (canInv) 36 else 9).firstOrNull {
            val stack = player.inventory.getItem(it)
            !stack.isEmpty && stack.isOf(item)
        }
    }

    fun SafeClientEvent.spoofHotbarWithSetting(item: Item, isCheck: Boolean = false, block: () -> Unit): Boolean {
        if (CombatSystem.eating && player.isUsingItem) return false
        if (PacketMine.isEnabled && PacketMine.doubleBreak && PacketMine.onDoubleBreak) return false
        return spoofHotbarNoCheck(item, isCheck, block)
    }

    fun SafeClientEvent.spoofHotbarNoCheck(item: Item, isCheck: Boolean = false, block: () -> Unit): Boolean {
        val slot = findItemSlot(item) ?: return false
        return isCheck || withSlot(slot, block = block)
    }

    /**
     * Executes [block] while holding inventory slot [slot] (0..35, never screen slot index).
     * Re-entrant safe: tracks active switch depth and restores the exact pre-call slot.
     */
    fun SafeClientEvent.withSlot(
        slot: Int,
        mode: SwitchMode = CombatSystem.switchMode.value as SwitchMode,
        forceInventorySwap: Boolean = false,
        closeContainerAfterSwap: Boolean = CombatSystem.inventorySync,
        block: () -> Unit
    ): Boolean = synchronized(HotbarManager) {
        val owner = player
        val selected = owner.inventory.selectedSlot
        if (mc.player !== owner || slot !in 0..35 || selected !in 0..8) return@synchronized false
        val stack = owner.inventory.getItem(slot)
        if (stack.isEmpty || (onlyItem != null && stack.item != onlyItem)) return@synchronized false

        val isOuter = switchDepth == 0
        if (isOuter) savedClientSlot = selected
        switchDepth++
        try {
            if (slot == selected) {
                doSwap(selected)
                block()
                return@synchronized true
            }

            if (mode == SwitchMode.None || (mode != SwitchMode.Bypass && slot !in 0..8)) {
                return@synchronized false
            }

            if (mode == SwitchMode.Bypass) {
                val canInv = prepareInventorySwap()
                if (!canInv) {
                    if (slot !in 0..8) return@synchronized false
                } else if (forceInventorySwap || slot >= 9 || (!CombatSystem.pickSwap && owner.containerMenu.carried.isEmpty)) {
                    val handler = owner.containerMenu
                    val screenSlot = handler.slots.firstOrNull {
                        it.container === owner.inventory && it.containerSlot == slot
                    } ?: return@synchronized false

                    doSwap(selected)
                    playerController.handleContainerInput(
                        handler.containerId,
                        screenSlot.index,
                        selected,
                        ContainerInput.SWAP,
                        owner
                    )
                    try {
                        block()
                    } finally {
                        if (mc.player === owner && inventorySwap(slot, selected, restore = true)) {
                            if (closeContainerAfterSwap &&
                                mc.gui.screen() == null &&
                                owner.containerMenu === handler &&
                                handler.carried.isEmpty
                            ) {
                                connection.send(ServerboundContainerClosePacket(handler.containerId))
                            }
                        }
                    }
                    return@synchronized true
                }
            }

            // Hotbar switch (Silent / Switch / Bypass with pickSwap on 0..8).
            // Keeping selectedSlot, carriedIndex, and serverSideHotbar aligned prevents vanilla from undoing the switch.
            doSwap(slot)
            if (mode == SwitchMode.Switch && isOuter) {
                savedClientSlot = slot
            }
            try {
                block()
            } finally {
                if (mode != SwitchMode.Switch && mc.player === owner) {
                    doSwap(selected)
                }
            }
            true
        } finally {
            switchDepth = (switchDepth - 1).coerceAtLeast(0)
            if (switchDepth == 0) savedClientSlot = -1
        }
    }

    fun SafeClientEvent.inventorySwap(
        slot: Int,
        selected: Int = player.inventory.selectedSlot,
        restore: Boolean = false
    ): Boolean = synchronized(HotbarManager) {
        if (mc.player !== player || slot !in 0..35 || selected !in 0..8) return@synchronized false
        if (!restore && !prepareInventorySwap()) return@synchronized false
        if (restore && !canInventorySwap()) return@synchronized false
        if (slot == selected) return@synchronized true

        val handler = player.containerMenu
        val screenSlot = handler.slots.firstOrNull {
            it.container === player.inventory && it.containerSlot == slot
        } ?: return@synchronized false

        if (!restore) doSwap(selected)
        playerController.handleContainerInput(
            handler.containerId,
            screenSlot.index,
            selected,
            ContainerInput.SWAP,
            player
        )
        true
    }
}
