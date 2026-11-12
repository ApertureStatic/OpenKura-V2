package dev.dyzjct.kura.util.inventory

import com.google.common.collect.Lists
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
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap
import net.minecraft.block.Block
import net.minecraft.block.BlockState
import net.minecraft.enchantment.Enchantments
import net.minecraft.entity.effect.StatusEffect
import net.minecraft.entity.effect.StatusEffectInstance
import dev.dyzjct.kura.util.extension.packetClick
import net.minecraft.component.DataComponentTypes
import net.minecraft.item.*
import net.minecraft.network.packet.c2s.play.ClickSlotC2SPacket
import net.minecraft.screen.ScreenHandler
import net.minecraft.screen.slot.Slot
import net.minecraft.screen.slot.SlotActionType
import net.minecraft.util.math.BlockPos
import java.util.function.Predicate

object InvUtils {
    private val ACTION = Action()
    var previousSlot = -1

    fun SafeClientEvent.removeHoldingItem() {
        if (player.inventory.isEmpty) return

        val slot = player.playerScreenHandler.getSlots(9..45).firstItem(Items.AIR)?.id
            ?: player.craftingSlots.firstItem(Items.AIR)?.id
            ?: -999

        clickSlot(0, slot, 0, SlotActionType.PICKUP)
    }

    // Predicates
    fun SafeClientEvent.testInMainHand(predicate: Predicate<ItemStack>): Boolean {
        return predicate.test(player.mainHandStack)
    }

    fun SafeClientEvent.testInMainHand(vararg items: Item?): Boolean {
        return testInMainHand { itemStack: ItemStack ->
            for (item in items) if (itemStack.isOf(item)) return@testInMainHand true
            false
        }
    }

    fun SafeClientEvent.testInOffHand(predicate: Predicate<ItemStack>): Boolean {
        return predicate.test(player.offHandStack)
    }

    fun SafeClientEvent.testInOffHand(vararg items: Item?): Boolean {
        return testInOffHand { itemStack: ItemStack ->
            for (item in items) if (itemStack.isOf(item)) return@testInOffHand true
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
        for (i in SlotUtils.HOTBAR_START until SlotUtils.HOTBAR_END) {
            val stack: ItemStack = player.inventory.getStack(i)
            if (predicate.test(stack)) return true
        }
        return false
    }

    fun SafeClientEvent.testInHotbar(vararg items: Item?): Boolean {
        return testInHotbar { itemStack: ItemStack ->
            for (item in items) if (itemStack.isOf(item)) return@testInHotbar true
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
            return FindItemResult(SlotUtils.OFFHAND, player.offHandStack.count)
        }
        return if (testInMainHand(isGood)) {
            FindItemResult(player.inventory.selectedSlot, player.mainHandStack.count)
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
        return if (player == null) FindItemResult(0, 0) else find(isGood, 0, player.inventory.size())
    }

    fun SafeClientEvent.find(isGood: Predicate<ItemStack>, start: Int, end: Int): FindItemResult {
        if (player == null) return FindItemResult(0, 0)
        var slot = -1
        var count = 0
        for (i in start..end) {
            val stack: ItemStack = player.inventory.getStack(i)
            if (isGood.test(stack)) {
                if (slot == -1) slot = i
                count += stack.count
            }
        }
        return FindItemResult(slot, count)
    }

    fun SafeClientEvent.findFastestTool(state: BlockState?): FindItemResult {
        var bestScore = 1f
        var slot = -1
        for (i in 0..8) {
            val stack: ItemStack = player.inventory.getStack(i)
            if (!stack.isSuitableFor(state)) continue
            val score = stack.getMiningSpeedMultiplier(state)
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
        player.inventory.selectedSlot = slot
        (playerController as IClientPlayerInteractionManager).syncSelected()
        return true
    }

    fun SafeClientEvent.swapBack(): Boolean {
        if (previousSlot == -1) return false
        val return_ = swap(previousSlot, false)
        previousSlot = -1
        return return_
    }

    fun move(): Action {
        ACTION.type = SlotActionType.PICKUP
        ACTION.two = true
        return ACTION
    }

    fun click(): Action {
        ACTION.type = SlotActionType.PICKUP
        return ACTION
    }

    fun quickMove(): Action {
        ACTION.type = SlotActionType.QUICK_MOVE
        return ACTION
    }

    fun drop(): Action {
        ACTION.type = SlotActionType.THROW
        ACTION.data = 1
        return ACTION
    }

    fun dropHand() {
        runSafe {
            if (!player.currentScreenHandler.cursorStack.isEmpty) playerController.clickSlot(
                player.currentScreenHandler.syncId,
                ScreenHandler.EMPTY_SPACE_SLOT_INDEX,
                0,
                SlotActionType.PICKUP,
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
            val stack = slot.stack

            if (stack.isEmpty || !stack.item.isTool) {
                continue
            } else {
                var speed = stack.getMiningSpeedMultiplier(blockState)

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

    fun SafeClientEvent.clickSlot(windowID: Int, slot: Slot, mouseButton: Int, type: SlotActionType): Int {
        return clickSlot(windowID, slot.id, mouseButton, type)
    }

    fun SafeClientEvent.clickSlot(windowID: Int, slot: Int, mouseButton: Int, type: SlotActionType): Int {
        val container = player.currentScreenHandler
        val transactionID = container.nextRevision()

        val defaultedList = container.slots
        val i = defaultedList.size
        val list = Lists.newArrayListWithCapacity<ItemStack>(i)
        for (slot0 in defaultedList) {
            list.add(slot0.stack.copy())
        }
        val int2ObjectMap = Int2ObjectOpenHashMap<ItemStack>()
        for (j in 0 until i) {
            var itemStack2: ItemStack
            val itemStack0 = list[j] as ItemStack
            if (ItemStack.areEqual(itemStack0, defaultedList[j].stack.also { itemStack2 = it })) continue
            int2ObjectMap.put(j, itemStack2.copy())
        }
        connection.sendPacket(
            ClickSlotC2SPacket(
                windowID,
                transactionID,
                slot,
                mouseButton,
                type,
                container.cursorStack.copy(),
                int2ObjectMap
            )
        )
        onMainThreadSafe { playerController.updateController() }

        return transactionID
    }

    fun SafeClientEvent.getContainerForID(windowID: Int): ScreenHandler? =
        if (windowID == 0) player.playerScreenHandler
        else player.currentScreenHandler

    // ItemUtil helpers
    fun areSame(block1: Block, block2: Block): Boolean {
        return Block.getRawIdFromState(block1.defaultState) == Block.getRawIdFromState(block2.defaultState)
    }

    fun areSame(item1: Item?, item2: Item?): Boolean {
        return Item.getRawId(item1) == Item.getRawId(item2)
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
    fun SafeClientEvent.findPotInventorySlot(potion: StatusEffect): Int? {
        for (i in 0..44) {
            val stack: ItemStack = player.inventory.getStack(i)
            if (stack == ItemStack.EMPTY || stack.item !is SplashPotionItem) {
                continue
            }
            val contents = stack.get(DataComponentTypes.POTION_CONTENTS) ?: continue
            for (potionEffect in contents.effects) {
                if (potionEffect.effectType.value() === potion) {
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
            val stack = player.inventory.getStack(i)
            if (item == stack.item) {
                return i
            }
        }
        return null
    }

    fun SafeClientEvent.getWeaponSlot(): ItemStack? {
        var bestItem: ItemStack? = null
        for (i in 0..44) {
            if (player.inventory.getStack(i).item is SwordItem || player.inventory.getStack(i).item is ToolItem) {
                bestItem?.let {
                    if (player.inventory.getStack(i).attackDamage > it.damage) bestItem = player.inventory.getStack(i)
                } ?: run {
                    bestItem = player.inventory.getStack(i)
                }
            }
        }
        return bestItem
    }

    fun SafeClientEvent.findItemInventorySlot(item: Item): Int {
        for (i in 0..44) {
            val stack = player.inventory.getStack(i)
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
            fullInventorySlots[currentSlot] = player.inventory.getStack(currentSlot)
            currentSlot++
        }
        return fullInventorySlots
    }

    fun SafeClientEvent.findBestSlot(pos: BlockPos): Int {
        var slot = -1
        for (i in 0 until 9) {
            if (slot == -1 || player.inventory.getStack(i)
                    .getMiningSpeedMultiplier(world.getBlockState(pos)) > player.inventory.getStack(slot)
                    .getMiningSpeedMultiplier(world.getBlockState(pos))
            ) {
                slot = i
            }
        }
        return slot
    }

    fun SafeClientEvent.findBestItem(pos: BlockPos, inventory: Boolean): Item? {
        var slot = -1
        var item: Item? = null
        for (i in 0 until if (inventory) 46 else 9) {
            if (slot == -1 || player.inventory.getStack(i)
                    .getMiningSpeedMultiplier(world.getBlockState(pos)) > player.inventory.getStack(slot)
                    .getMiningSpeedMultiplier(world.getBlockState(pos))
            ) {
                slot = i
                item = player.inventory.getStack(i).item
            }
        }
        return item
    }

    class Action {
        var type: SlotActionType? = null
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
                val hadEmptyCursor: Boolean = player.currentScreenHandler.cursorStack.isEmpty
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
                if (!isRecursive && hadEmptyCursor && preType == SlotActionType.PICKUP && preTwo && preFrom != -1 && preTo != -1 && !player.currentScreenHandler.cursorStack.isEmpty) {
                    isRecursive = true
                    click().slotId(preFrom)
                    isRecursive = false
                }
            }
        }

        private fun click(id: Int) {
            runSafe {
                playerController.clickSlot(player.currentScreenHandler.syncId, id, data, type, player)
            }
        }
    }

    class Task {
        private val slot: Int
        private val quickClick: Boolean
        private val packetClick: Boolean

        constructor() {
            slot = -1
            quickClick = false
            packetClick = false
        }

        constructor(slot: Int, packetClick: Boolean = false) {
            this.slot = slot
            quickClick = false
            this.packetClick = packetClick
        }

        constructor(slot: Int, quickClick: Boolean, packetClick: Boolean = false) {
            this.slot = slot
            this.quickClick = quickClick
            this.packetClick = packetClick
        }

        fun runTask() {
            runSafe {
                if (slot != -1) {
                    if (packetClick) {
                        connection.sendPacket(
                            packetClick(
                                slot, if (quickClick) SlotActionType.QUICK_MOVE else SlotActionType.PICKUP
                            )
                        )
                    } else {
                        playerController.clickSlot(
                            player.currentScreenHandler.syncId,
                            slot,
                            0,
                            if (quickClick) SlotActionType.QUICK_MOVE else SlotActionType.PICKUP,
                            player
                        )
                        playerController.clickSlot(
                            player.currentScreenHandler.syncId,
                            slot,
                            0,
                            if (quickClick) SlotActionType.QUICK_MOVE else SlotActionType.PICKUP,
                            player
                        )
                    }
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
