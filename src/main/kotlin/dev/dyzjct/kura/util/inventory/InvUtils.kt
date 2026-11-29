package dev.dyzjct.kura.util.inventory

import dev.dyzjct.kura.util.world.isOf
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.mixins.IClientPlayerInteractionManager
import dev.dyzjct.kura.util.concurrent.onMainThreadSafe
import dev.dyzjct.kura.util.concurrent.runSafe
import dev.dyzjct.kura.util.inventory.slot.craftingSlots
import dev.dyzjct.kura.util.inventory.slot.firstItem
import dev.dyzjct.kura.util.inventory.slot.getSlots
import dev.dyzjct.kura.util.inventory.slot.hotbarSlots
import dev.dyzjct.kura.util.inventory.slot.swapToSlot
import dev.dyzjct.kura.util.player.updateController
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.item.enchantment.Enchantments
import net.minecraft.world.effect.MobEffect
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.core.component.DataComponents
import net.minecraft.world.item.*
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.Slot
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.core.BlockPos
import java.util.function.Predicate

object InvUtils {
    private val ACTION = Action()
    var previousSlot = -1

    fun SafeClientEvent.removeHoldingItem() {
        if (player.inventory.isEmpty) return

        val slot = player.inventoryMenu.getSlots(9..45).firstItem(Items.AIR)?.index
            ?: player.craftingSlots.firstItem(Items.AIR)?.index
            ?: -999

        clickSlot(0, slot, 0, ContainerInput.PICKUP)
    }

    // Predicates
    fun SafeClientEvent.testInMainHand(predicate: Predicate<ItemStack>): Boolean {
        return predicate.test(player.mainHandItem)
    }

    fun SafeClientEvent.testInMainHand(vararg items: Item?): Boolean {
        return testInMainHand { itemStack: ItemStack ->
            for (item in items) if (item != null && itemStack.`is`(item)) return@testInMainHand true
            false
        }
    }

    fun SafeClientEvent.testInOffHand(predicate: Predicate<ItemStack>): Boolean {
        return predicate.test(player.offhandItem)
    }

    fun SafeClientEvent.testInOffHand(vararg items: Item?): Boolean {
        return testInOffHand { itemStack: ItemStack ->
            for (item in items) if (item != null && itemStack.`is`(item)) return@testInOffHand true
            false
        }
    }

    fun SafeClientEvent.testInHands(predicate: Predicate<ItemStack>): Boolean {
        return testInMainHand(predicate) || testInOffHand(predicate)
    }

    fun SafeClientEvent.testInHands(vararg items: Item?): Boolean {
        return testInMainHand(*items) || testInOffHand(*items)
    }

    fun SafeClientEvent.testInHotbar(predicate: Predicate<ItemStack>): Boolean {
        if (testInHands(predicate)) return true
        for (i in SlotUtils.HOTBAR_START..SlotUtils.HOTBAR_END) {
            val stack: ItemStack = player.inventory.getItem(i)
            if (predicate.test(stack)) return true
        }
        return false
    }

    fun SafeClientEvent.testInHotbar(vararg items: Item?): Boolean {
        return testInHotbar { itemStack: ItemStack ->
            for (item in items) if (item != null && itemStack.`is`(item)) return@testInHotbar true
            false
        }
    }

    // Finding items
    fun SafeClientEvent.findEmpty(): FindItemResult {
        return find { obj: ItemStack -> obj.isEmpty }
    }

    fun SafeClientEvent.findInHotbar(vararg items: Item): FindItemResult {
        return findInHotbar { itemStack: ItemStack ->
            for (item in items) {
                if (itemStack.item === item) return@findInHotbar true
            }
            false
        }
    }

    fun SafeClientEvent.findInHotbar(isGood: Predicate<ItemStack>): FindItemResult {
        if (testInOffHand(isGood)) {
            return FindItemResult(SlotUtils.OFFHAND, player.offhandItem.count)
        }
        return if (testInMainHand(isGood)) {
            FindItemResult(player.inventory.selectedSlot, player.mainHandItem.count)
        } else find(isGood, 0, 8)
    }

    fun SafeClientEvent.find(vararg items: Item): FindItemResult {
        return find { itemStack: ItemStack ->
            for (item in items) {
                if (itemStack.item === item) return@find true
            }
            false
        }
    }

    fun SafeClientEvent.find(isGood: Predicate<ItemStack>): FindItemResult {
        return find(isGood, 0, player.inventory.nonEquipmentItems.lastIndex)
    }

    fun SafeClientEvent.find(isGood: Predicate<ItemStack>, start: Int, end: Int): FindItemResult {
        if (player == null) return FindItemResult(0, 0)
        var slot = -1
        var count = 0
        for (i in start..end) {
            val stack: ItemStack = player.inventory.getItem(i)
            if (isGood.test(stack)) {
                if (slot == -1) slot = i
                count += stack.count
            }
        }
        return FindItemResult(slot, count)
    }

    fun SafeClientEvent.findFastestTool(state: BlockState?): FindItemResult {
        if (state == null) return FindItemResult(-1, 0)
        var bestScore = 1f
        var slot = -1
        for (i in 0..8) {
            val stack: ItemStack = player.inventory.getItem(i)
            if (!stack.isCorrectToolForDrops(state)) continue
            val score = stack.getDestroySpeed(state)
            if (score > bestScore) {
                bestScore = score
                slot = i
            }
        }
        return FindItemResult(slot, 1)
    }

    // Swapping
    fun SafeClientEvent.swap(slot: Int, swapBack: Boolean): Boolean {
        if (slot == SlotUtils.OFFHAND) return true
        if (slot < 0 || slot > 8) return false
        if (swapBack && previousSlot == -1) previousSlot =
            player.inventory.selectedSlot else if (!swapBack) previousSlot = -1
        dev.dyzjct.kura.manager.HotbarManager.run { doSwap(slot) }
        return true
    }

    fun SafeClientEvent.swapBack(): Boolean {
        if (previousSlot == -1) return false
        val return_ = swap(previousSlot, false)
        previousSlot = -1
        return return_
    }

    fun move(): Action {
        ACTION.type = ContainerInput.PICKUP
        ACTION.two = true
        return ACTION
    }

    fun click(): Action {
        ACTION.type = ContainerInput.PICKUP
        return ACTION
    }

    fun quickMove(): Action {
        ACTION.type = ContainerInput.QUICK_MOVE
        return ACTION
    }

    fun drop(): Action {
        ACTION.type = ContainerInput.THROW
        ACTION.data = 1
        return ACTION
    }

    fun dropHand() {
        runSafe {
            if (!player.containerMenu.carried.isEmpty) playerController.handleContainerInput(
                player.containerMenu.containerId,
                AbstractContainerMenu.SLOT_CLICKED_OUTSIDE,
                0,
                ContainerInput.PICKUP,
                player
            )
        }
    }

    // Best tool & click helpers (from Utils.kt)
    fun SafeClientEvent.equipBestTool(blockState: BlockState) {
        findBestTool(blockState)?.let {
            swapToSlot(it)
        }
    }

    fun SafeClientEvent.findBestTool(blockState: BlockState): HotbarSlot? {
        var maxSpeed = 1.0f
        var bestSlot: HotbarSlot? = null

        for (slot in player.hotbarSlots) {
            val stack = slot.item

            if (stack.isEmpty || !stack.item.isTool) {
                continue
            } else {
                var speed = stack.getDestroySpeed(blockState)

                if (speed <= 1.0f) {
                    continue
                } else {
                    val efficiency = stack.getEnchantmentLevel(Enchantments.EFFICIENCY)
                    if (efficiency > 0) {
                        speed += efficiency * efficiency + 1.0f
                    }
                }

                if (speed > maxSpeed) {
                    maxSpeed = speed
                    bestSlot = slot
                }
            }
        }

        return bestSlot
    }

    fun SafeClientEvent.clickSlot(windowID: Int, slot: Slot, mouseButton: Int, type: ContainerInput): Int {
        return clickSlot(windowID, slot.index, mouseButton, type)
    }

    fun SafeClientEvent.clickSlot(windowID: Int, slot: Int, mouseButton: Int, type: ContainerInput): Int {
        val menu = player.containerMenu
        if (menu.containerId != windowID) return -1
        val stateId = menu.stateId
        playerController.handleContainerInput(windowID, slot, mouseButton, type, player)
        return stateId
    }

    fun SafeClientEvent.getContainerForID(windowID: Int): AbstractContainerMenu? =
        if (windowID == 0) player.inventoryMenu
        else player.containerMenu

    // ItemUtil helpers
    fun areSame(block1: Block, block2: Block): Boolean {
        return block1 === block2
    }

    fun areSame(item1: Item?, item2: Item?): Boolean {
        return item1 === item2
    }

    fun areSame(block: Block, item: Item?): Boolean {
        return item is BlockItem && areSame(block, item.block)
    }

    fun areSame(stack: ItemStack?, block: Block): Boolean {
        return stack != null && areSame(block, stack.item)
    }

    fun areSame(stack: ItemStack?, item: Item?): Boolean {
        return stack != null && areSame(stack.item, item)
    }

    // Additional search helpers (from InventoryUtil.kt)
    fun SafeClientEvent.findPotInventorySlot(potion: MobEffect): Int? {
        for (i in 0..44) {
            val stack: ItemStack = player.inventory.getItem(i)
            if (stack == ItemStack.EMPTY || stack.item !is SplashPotionItem) {
                continue
            }
            val contents = stack.get(DataComponents.POTION_CONTENTS) ?: continue
            for (potionEffect in contents.allEffects) {
                if (potionEffect.effect.value() === potion) {
                    return i
                }
            }
        }
        return null
    }

    fun SafeClientEvent.findEmptySlots(): List<Int> {
        val outPut = ArrayList<Int>()
        for ((key, value) in inventoryAndHotbarSlots) {
            if (!value.isEmpty && value.item !== Items.AIR) continue
            outPut.add(key)
        }
        return outPut
    }

    fun SafeClientEvent.findItemInInventory(item: Item): Int? {
        for (i in 0..44) {
            val stack = player.inventory.getItem(i)
            if (item == stack.item) {
                return i
            }
        }
        return null
    }

    fun SafeClientEvent.getWeaponSlot(): ItemStack? {
        var bestItem: ItemStack? = null
        for (i in 0..44) {
            if (player.inventory.getItem(i).item.isTool) {
                bestItem?.let {
                    if (player.inventory.getItem(i).attackDamage > it.damageValue) bestItem = player.inventory.getItem(i)
                } ?: run {
                    bestItem = player.inventory.getItem(i)
                }
            }
        }
        return bestItem
    }

    fun SafeClientEvent.findItemInventorySlot(item: Item): Int {
        for (i in 0..44) {
            val stack = player.inventory.getItem(i)
            if (stack.item === item) return if (i < 9) i + 36 else i
        }
        return -1
    }

    val SafeClientEvent.inventoryAndHotbarSlots: Map<Int, ItemStack>
        get() = getInventorySlots(9)

    fun SafeClientEvent.getInventorySlots(current: Int): Map<Int, ItemStack> {
        var currentSlot = current
        val fullInventorySlots: MutableMap<Int, ItemStack> = HashMap()
        while (currentSlot <= 44) {
            fullInventorySlots[currentSlot] = player.inventory.getItem(currentSlot)
            currentSlot++
        }
        return fullInventorySlots
    }

    fun SafeClientEvent.findBestSlot(pos: BlockPos): Int {
        var slot = -1
        for (i in 0 until 9) {
            if (slot == -1 || player.inventory.getItem(i)
                    .getDestroySpeed(world.getBlockState(pos)) > player.inventory.getItem(slot)
                    .getDestroySpeed(world.getBlockState(pos))
            ) {
                slot = i
            }
        }
        return slot
    }

    fun SafeClientEvent.findBestItem(pos: BlockPos, inventory: Boolean): Item? {
        var slot = -1
        var item: Item? = null
        for (i in 0 until if (inventory) 36 else 9) {
            if (slot == -1 || player.inventory.getItem(i)
                    .getDestroySpeed(world.getBlockState(pos)) > player.inventory.getItem(slot)
                    .getDestroySpeed(world.getBlockState(pos))
            ) {
                slot = i
                item = player.inventory.getItem(i).item
            }
        }
        return item
    }

    class Action {
        var type: ContainerInput? = null
        var two = false
        var from = -1
        var to = -1
        var data = 0
        var isRecursive = false

        fun fromId(id: Int): Action {
            from = id
            return this
        }

        fun from(index: Int): Action = fromId(SlotUtils.indexToId(index))
        fun fromHotbar(i: Int): Action = from(SlotUtils.HOTBAR_START + i)
        fun fromOffhand(): Action = from(SlotUtils.OFFHAND)
        fun fromMain(i: Int): Action = from(SlotUtils.MAIN_START + i)
        fun fromArmor(i: Int): Action = from(SlotUtils.ARMOR_START + (3 - i))

        fun toId(id: Int) {
            to = id
            run()
        }

        fun to(index: Int) = toId(SlotUtils.indexToId(index))
        fun toHotbar(i: Int) = to(SlotUtils.HOTBAR_START + i)
        fun toOffhand() = to(SlotUtils.OFFHAND)
        fun toMain(i: Int) = to(SlotUtils.MAIN_START + i)
        fun toArmor(i: Int) = to(SlotUtils.ARMOR_START + (3 - i))

        fun slotId(id: Int) {
            runSafe {
                to = id
                from = to
                run()
            }
        }

        fun slot(index: Int) = slotId(SlotUtils.indexToId(index))
        fun slotHotbar(i: Int) = slot(SlotUtils.HOTBAR_START + i)
        fun slotOffhand() = slot(SlotUtils.OFFHAND)
        fun slotMain(i: Int) = slot(SlotUtils.MAIN_START + i)
        fun slotArmor(i: Int) = slot(SlotUtils.ARMOR_START + (3 - i))

        private fun run() {
            runSafe {
                val hadEmptyCursor: Boolean = player.containerMenu.carried.isEmpty
                if (type != null && from != -1 && to != -1) {
                    click(from)
                    if (two) click(to)
                }
                val preType = type
                val preTwo = two
                val preFrom = from
                val preTo = to
                type = null
                two = false
                from = -1
                to = -1
                data = 0
                if (!isRecursive && hadEmptyCursor && preType == ContainerInput.PICKUP && preTwo && preFrom != -1 && preTo != -1 && !player.containerMenu.carried.isEmpty) {
                    isRecursive = true
                    click().slotId(preFrom)
                    isRecursive = false
                }
            }
        }

        private fun click(id: Int) {
            val input = type ?: return
            runSafe {
                playerController.handleContainerInput(player.containerMenu.containerId, id, data, input, player)
            }
        }
    }

    class Task(private val slot: Int = -1, private val quickClick: Boolean = false) {
        fun runTask() {
            runSafe {
                if (slot == -1) {
                    playerController.updateController()
                } else if (player.containerMenu === player.inventoryMenu) {
                    clickSlot(player.inventoryMenu.containerId, slot, 0,
                        if (quickClick) ContainerInput.QUICK_MOVE else ContainerInput.PICKUP)
                }
            }
        }
    }
}

fun SafeClientEvent.findEmptySlots(): List<Int> = InvUtils.run { this@findEmptySlots.findEmptySlots() }
fun SafeClientEvent.findItemInInventory(item: Item): Int? = InvUtils.run { this@findItemInInventory.findItemInInventory(item) }
typealias Task = InvUtils.Task
typealias InventoryUtil = InvUtils
typealias ItemUtil = InvUtils
