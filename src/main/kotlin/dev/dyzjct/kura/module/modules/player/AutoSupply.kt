package dev.dyzjct.kura.module.modules.player

import dev.dyzjct.kura.util.inventory.armorSlot
import dev.dyzjct.kura.util.inventory.armorProtection
import dev.dyzjct.kura.util.inventory.armorToughness
import dev.dyzjct.kura.util.math.toVec3dCenter
import dev.dyzjct.kura.util.world.isOf
import dev.dyzjct.kura.util.world.placeBlock
import dev.dyzjct.kura.event.events.ConnectionEvent
import dev.dyzjct.kura.event.events.TickEvent
import dev.dyzjct.kura.event.events.PacketEvents
import dev.dyzjct.kura.event.events.input.BindEvent
import dev.dyzjct.kura.event.events.input.MouseClickEvent
import dev.dyzjct.kura.event.events.render.Render2DEvent
import dev.dyzjct.kura.manager.FriendManager
import dev.dyzjct.kura.manager.CombatManager
import dev.dyzjct.kura.manager.RotationManager
import dev.dyzjct.kura.manager.HotbarManager.withSlot
import dev.dyzjct.kura.module.modules.combat.AntiRegear
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.module.modules.client.CombatSystem
import dev.dyzjct.kura.module.modules.crystal.CrystalDamageCalculator.calcDamage
import dev.dyzjct.kura.module.modules.movement.ElytraFly
import dev.dyzjct.kura.util.chat.ChatUtil
import dev.dyzjct.kura.util.concurrent.runSafe
import dev.dyzjct.kura.util.inventory.InvUtils
import dev.dyzjct.kura.util.inventory.getEnchantmentLevel
import dev.dyzjct.kura.util.screen.ScreenUtils.safeReturn
import dev.dyzjct.kura.util.world.PlaceInfo
import dev.dyzjct.kura.util.math.vector.Vec3f
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.event.eventbus.listener
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.module.modules.player.AutoSupply.SupplyInventory.indexToId
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.item.enchantment.ItemEnchantments
import net.minecraft.world.item.alchemy.PotionContents
import net.minecraft.core.RegistryAccess
import net.minecraft.nbt.TagParser
import net.minecraft.nbt.NbtOps
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.Optional
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.BarrelBlock
import net.minecraft.world.level.block.ChestBlock
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.ShulkerBoxBlock
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.ContainerScreen
import net.minecraft.client.gui.screens.inventory.ShulkerBoxScreen
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.core.component.DataComponents
import net.minecraft.world.item.enchantment.Enchantments
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.boss.enderdragon.EndCrystal
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.entity.projectile.FireworkRocketEntity
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket
import net.minecraft.world.inventory.ShulkerBoxMenu
import net.minecraft.world.inventory.ChestMenu
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.Slot
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.network.chat.contents.TranslatableContents
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3
import net.minecraft.world.level.ClipContext
import com.mojang.blaze3d.platform.InputConstants

/** Anarchy layout management plus supply shulker fetching, opening and regear. */
object AutoSupply : Module("AutoSupply", category = Category.PLAYER,
    description = "Manage the saved Anarchy layout, and fetch or empty a supply shulker when supplies are missing.") {
    private fun fullNullCheck() = mc.player == null || mc.level == null || mc.gameMode == null
    private val handBusy get() = PacketMine.isEnabled && PacketMine.doubleBreak && PacketMine.onDoubleBreak
    /** Supply below this percentage of the saved template (0 = only when fully missing). */
    private val threshold by isetting("Threshold", 30, 0, 100)
    private val range by dsetting("Range", 4.0, 0.0, 6.0)
    private val rotate by bsetting("Rotate", true)
    private val swap by msetting("Swap", Swap.Silent)
    private val fallbackPlace by bsetting("FallbackPlace", true)
    private val forceUnsneak by bsetting("ForceUnsneak", false)
    private val maxCrystalDamage by dsetting("MaxCrystalDamage", 8.0, 0.0, 20.0)
    private val tickDelay by isetting("TickDelay", 3, 1, 20)
    private val regearDelay by isetting("RegearDelay", 0, 0, 1000)
    private val templateChoice = ssetting("Template", "default")
    var templateName: String
        get() = templateChoice.value
        set(value) { templateChoice.value = value }
    private val takeArmor by bsetting("TakeArmor", true)
    private val takeFromEnderChest by bsetting("TakeFromEnderChest", true)
    private val dropJunk by bsetting("DropJunk", true)
    private val stackItems by bsetting("Stack", true)
    private val hideContainer by bsetting("HideContainer", false)
    private val templateOnly by bsetting("TemplateOnly", false)
    private var runTicks = 0
    private var activeContainer: AbstractContainerMenu? = null
    private var idleTicks = 0
    private var syncedContainer: AbstractContainerMenu? = null
    private var syncWaitStarted = 0L
    private var lastTake = 0L
    private var lastContainerMove = 0L
    private var ticks = 0
    /** Run the first supply step immediately after enabling. */
    private var skipDelayTicks = 0
    private var pendingPos: BlockPos? = null
    private var placedPos: BlockPos? = null
    private var placementStarted = 0L
    private var lastPlacement = 0L
    private var placementAttempts = 0
    private var placementStack = ItemStack.EMPTY
    private var cooldown = 0
    private var lastReason: String? = null
    private var observedWorld: ClientLevel? = null
    private var openAttempts = 0
    private var serverSneaking = false
    private var arrangeTicks = 0
    private var arrangedContainer: AbstractContainerMenu? = null
    private var containerTicks = 0
    private var quietTicks = 0
    private var interactedContainer: BlockPos? = null
    private var interactionTick = 0
    private var enderChestMenu: ChestMenu? = null
    private var supplyShulkerTaken = false
    private var pendingShulker: ShulkerTransfer? = null
    private var hiddenHandler: AbstractContainerMenu? = null
    private var hiddenTitle = ""
    private var supplyRunning = false
    private var preciseSourceOnly = false
    private var regearTargets: Iterable<Int>? = null
    private var passiveDropTicks = 0
    private val passiveDropGuard = PassiveDropGuard<Item>()
    private enum class Swap { Normal, Silent, SilentBypass }
    private data class ShulkerTransfer(
        val handler: AbstractContainerMenu, val target: Int, val stack: ItemStack,
        val settleAt: Long
    )
    private val supplyItems = AutoSupplyItems<ItemStack>(
        { it.count }, { it.maxStackSize }, InventoryTemplate::same, ItemStack::isSameItemSameComponents,
        { (it.item as? BlockItem)?.block is ShulkerBoxBlock },
        { it.get(DataComponents.CONTAINER)?.nonEmptyItems()?.asSequence()?.map { template -> template.create() }?.asIterable() }
    )

    // Keep the V3 supply placement interaction list.
    private val sneakBlocks = setOf(
        Blocks.CHEST, Blocks.ENDER_CHEST, Blocks.TRAPPED_CHEST, Blocks.CRAFTING_TABLE,
        Blocks.FURNACE, Blocks.BLAST_FURNACE, Blocks.FLETCHING_TABLE, Blocks.CARTOGRAPHY_TABLE,
        Blocks.ENCHANTING_TABLE, Blocks.SMITHING_TABLE, Blocks.STONECUTTER, Blocks.ANVIL,
        Blocks.CHIPPED_ANVIL, Blocks.DAMAGED_ANVIL, Blocks.JUKEBOX, Blocks.NOTE_BLOCK,
        Blocks.DISPENSER, Blocks.HOPPER
    )

    fun isSupplying(): Boolean = isEnabled

    override fun onEnable() {
        observedWorld = mc.level
        serverSneaking = mc.player?.isShiftKeyDown == true
        lastReason = null
        supplyRunning = false
        passiveDropTicks = 0
        passiveDropGuard.clear()
        resetSessionState(clearSynced = false)
        startSupplySession()
    }

    override fun onDisable() {
        stopSupplySession()
        passiveDropTicks = 0
        passiveDropGuard.clear()
    }

    private fun resetSessionState(clearSynced: Boolean) {
        ticks = 0
        preciseSourceOnly = false
        regearTargets = null
        skipDelayTicks = 0
        runTicks = 0
        activeContainer = null
        idleTicks = 0
        syncedContainer = if (clearSynced) null else syncedContainer?.takeIf { it === mc.player?.containerMenu }
        lastTake = 0L
        lastContainerMove = 0L
        pendingPos = null
        placedPos = null
        placementStarted = 0L
        lastPlacement = 0L
        placementAttempts = 0
        placementStack = ItemStack.EMPTY
        cooldown = 0
        openAttempts = 0
        arrangeTicks = 0
        arrangedContainer = null
        containerTicks = 0
        quietTicks = 0
        if (clearSynced) interactedContainer = null
        supplyShulkerTaken = false
        pendingShulker = null
        hiddenHandler = null
        hiddenTitle = ""
    }

    private fun startSupplySession() {
        if (!isEnabled || supplyRunning) return
        AntiRegear.pauseForSupply()
        supplyRunning = true
        resetSessionState(clearSynced = false)
        preciseSourceOnly = false
        skipDelayTicks = 1
        runSafe { observeContainer(mc.gui.screen()) }
    }

    private fun stopSupplySession() {
        closeSupplyContainer()
        supplyRunning = false
        resetSessionState(clearSynced = true)
    }

    private fun finishSupply() {
        disable()
    }

    init {
        listener<ConnectionEvent.Disconnect>(alwaysListening = true) {
            mc.execute {
                syncedContainer = null
                enderChestMenu = null
                interactedContainer = null
                observedWorld = null
                passiveDropTicks = 0
                passiveDropGuard.clear()
                if (isEnabled) disable()
            }
        }
        safeEventListener<PacketEvents.PostSend>(alwaysListening = true) { event ->
            if (fullNullCheck()) return@safeEventListener
            if (event.packet is ServerboundUseItemOnPacket) {
                interactedContainer = event.packet.hitResult().blockPos.immutable()
                interactionTick = player.tickCount
                return@safeEventListener
            }
            val packet = event.packet as? ServerboundPlayerInputPacket ?: return@safeEventListener
            serverSneaking = packet.input().shift()
        }
        safeEventListener<BindEvent> { event ->
            if (hideContainer && event.pressed && event.key == InputConstants.KEY_ESCAPE &&
                hiddenHandler != null && mc.player?.containerMenu === hiddenHandler
            ) {
                closeHiddenContainer()
                return@safeEventListener
            }
        }
        safeEventListener<Render2DEvent> { event ->
            val handler = hiddenHandler ?: return@safeEventListener
            if (!hideContainer || player.containerMenu !== handler || mc.gui.screen() != null) return@safeEventListener
            val x = event.screenWidth / 2 - 90
            val y = event.screenHeight / 2 + 24
            event.drawContext.text(mc.font, hiddenTitle, x, y - 12, -1, true)
            for (index in 0 until (handler.slots.size - 36).coerceIn(0, 54)) {
                val stack = handler.getSlot(index).item
                val sx = x + index % 9 * 20
                val sy = y + index / 9 * 20
                event.drawContext.item(stack, sx, sy)
                event.drawContext.itemDecorations(mc.font, stack, sx, sy)
            }
        }
        safeEventListener<TickEvent.Pre> {
            if (fullNullCheck() || !player.isAlive || player.isSpectator) {
                disable()
                return@safeEventListener
            }
            if (observedWorld !== world) {
                observedWorld = world
                serverSneaking = player.isShiftKeyDown
                passiveDropTicks = 0
                passiveDropGuard.clear()
                resetSessionState(clearSynced = true)
            }
            closeHiddenContainerWithInventoryKey()
            if (!isEnabled) return@safeEventListener

            if (takeArmor && !supplySessionActive() && pendingShulker == null &&
                mc.gui.screen() == null && player.containerMenu === player.inventoryMenu &&
                equipBetterArmorFromInventory()
            ) {
                return@safeEventListener
            }

            if (!supplyRunning) {
                startSupplySession()
            }

            val manualScreen = mc.gui.screen() != null || player.containerMenu !== player.inventoryMenu
            if (manualScreen && activeContainer == null && pendingPos == null && placedPos == null) {
                runTicks = 0
                idleTicks = 0
            }
            if (++runTicks > 1200) {
                fail("Supply exceeded its time limit; closing the container.")
                return@safeEventListener
            }
            if (++idleTicks > 600) {
                fail("Supply timed out without progress; check access, inventory space and server response.")
                return@safeEventListener
            }
            val handler = player.containerMenu
            if (preciseSourceOnly && handler !== player.inventoryMenu && !isExpectedAutoMenu(handler)) {
                note("Another container opened; leaving it to the player.")
                finishSupply()
                return@safeEventListener
            }
            if (arrangedContainer !== handler) observeContainer(mc.gui.screen())
            pendingShulker?.let { transfer ->
                if (handler !== transfer.handler) {
                    fail("The ender chest closed during the shulker transfer.")
                } else if (System.currentTimeMillis() >= transfer.settleAt) {
                    if (handler.carried.isEmpty && ItemStack.matches(transfer.stack, player.inventory.getItem(transfer.target))) {
                        pendingShulker = null
                        supplyShulkerTaken = true
                        idleTicks = 0
                        quietTicks = 0
                    } else {
                        fail("The supply shulker transfer did not complete.")
                    }
                }
                return@safeEventListener
            }
            if (activeContainer != null && handler !== activeContainer) {
                note("The supply container was closed; supply stopped.")
                finishSupply()
                return@safeEventListener
            }
            if (handler is ShulkerBoxMenu || isEnderChest(handler) && (takeFromEnderChest || placedPos != null)) {
                activeContainer = handler
            }
            if (cooldown > 0) cooldown--
            val ready = activeContainer != null || pendingPos != null || skipDelayTicks > 0
            if (!ready && ++ticks < tickDelay) return@safeEventListener
            ticks = 0
            if (skipDelayTicks > 0) skipDelayTicks--
            val template = supplyTemplate()
            if (template == null && templateRequired()) {
                fail("Select a readable inventory template or run .save inv <name>.")
                return@safeEventListener
            }
            val pending = pendingPos
            if (pending != null) {
                val expected = (placementStack.item as? BlockItem)?.block
                val actual = world.getBlockState(pending).block
                if ((actual is ShulkerBoxBlock || actual === Blocks.ENDER_CHEST) && actual !== expected) {
                    fail("A different container appeared at the placement position.")
                    return@safeEventListener
                }
                if (actual === expected) {
                    idleTicks = 0
                    // Opening and its inventory packet may arrive before this placement tick.
                    syncedContainer = syncedContainer?.takeIf { it === handler }
                    placedPos = pending
                    pendingPos = null
                    placementStack = ItemStack.EMPTY
                    placementAttempts = 0
                    openAttempts = 0
                } else {
                    val now = System.currentTimeMillis()
                    val latency = connection.getPlayerInfo(player.uuid)?.latency?.coerceAtLeast(0) ?: 0
                    val retryDelay = (latency * 2L + 100L).coerceIn(150L, 1000L)
                    val timeout = (latency * 4L + 2000L).coerceAtMost(5000L)
                    if (now - placementStarted >= timeout) {
                        fail("The server did not confirm supply container placement.")
                    } else if (placementAttempts < 8 && now - lastPlacement >= retryDelay &&
                        handler === player.inventoryMenu && mc.gui.screen() == null &&
                        safeAtPlayer() <= maxCrystalDamage
                    ) {
                        val slot = (0..35).firstOrNull {
                            !player.inventory.getItem(it).isEmpty &&
                                ItemStack.isSameItemSameComponents(placementStack, player.inventory.getItem(it))
                        }
                        val info = validPlacement(pending, expected === Blocks.ENDER_CHEST)
                        lastPlacement = now
                        if (slot != null && info != null) {
                            cooldown = 0
                            place(info, slot)
                        }
                    }
                    return@safeEventListener
                }
            }

            if (handler is ShulkerBoxMenu) {
                if (!containerSynced(handler) || !handler.carried.isEmpty || handBusy) return@safeEventListener
                val now = System.currentTimeMillis()
                if (now - lastTake < regearDelay) return@safeEventListener
                val targets = regearTargets ?: (if (preciseSourceOnly) neededSupplySlots(template) else 0..35)
                    .also { regearTargets = it }
                val slots = handler.slots.subList(0, 27)
                var progressed = false
                var tookSupply = false
                for (i in 0 until if (regearDelay == 0) 8 else 1) {
                    if (player.containerMenu !== handler || !handler.carried.isEmpty) break
                    if (template != null && dropJunkStep(template, shulkerDropPriority(template, targets, slots))) {
                        progressed = true
                        continue
                    }
                    if (!supplyRegearStep(template, targets, slots)) break
                    progressed = true
                    tookSupply = true
                }
                if (progressed) {
                    idleTicks = 0
                    lastTake = now
                    lastContainerMove = now
                    lastReason = null
                } else if (now - lastContainerMove >= 150) {
                    val stillNeeds = needsSupply(template)
                    note(if (!stillNeeds) "Supplies collected; closing the shulker."
                        else "No more matching supplies in the shulker; closing it.")
                    finishSupply()
                }
                return@safeEventListener
            }
            if (isEnderChest(handler) && handler === activeContainer) {
                openAttempts = 0
                if (!containerSynced(handler) || !handler.carried.isEmpty || handBusy) return@safeEventListener
                val now = System.currentTimeMillis()
                if (!takeFromEnderChest || !needsSupply(template)) {
                    note(if (takeFromEnderChest) "The saved supplies are already available."
                        else "Taking supplies from ender chests is disabled.")
                    finishSupply()
                } else if (findInventorySupplyShulker(template) != null) {
                    activeContainer = null
                    syncedContainer = null
                    player.closeContainer()
                    placedPos = null
                    idleTicks = 0
                    cooldown = 0
                    lastReason = null
                    skipDelayTicks = 1
                } else if (now - lastTake < regearDelay) {
                    return@safeEventListener
                } else if (template != null && dropJunkStep(template)) {
                    lastTake = now
                    lastContainerMove = now
                    idleTicks = 0
                } else if (takeSupplyShulker(template)) {
                    lastTake = now
                    lastContainerMove = now
                    idleTicks = 0
                } else if (now - lastContainerMove >= 3000L) {
                    fail("No useful supply shulker could be taken from the ender chest; check its contents and inventory space.")
                }
                return@safeEventListener
            }
            if (mc.gui.screen() != null || player.containerMenu !== player.inventoryMenu) return@safeEventListener
            if (cooldown > 0) return@safeEventListener

            if (placedPos == null && template != null && dropJunk) {
                var dropped = false
                for (i in 0 until if (regearDelay == 0) 4 else 1) {
                    if (player.containerMenu !== player.inventoryMenu || !dropJunkStep(template)) break
                    dropped = true
                }
                if (dropped) {
                    idleTicks = 0
                    lastTake = System.currentTimeMillis()
                    if (regearDelay == 0) skipDelayTicks = 1
                    return@safeEventListener
                }
            }

            placedPos?.let { pos ->
                if (isSupplyContainer(pos)) {
                    if (safeAtPlayer() <= maxCrystalDamage) open(pos)
                    return@safeEventListener
                }
                placedPos = null
            }

            if (!needsSupply(template)) {
                note("The saved supplies are already available.")
                finishSupply()
                return@safeEventListener
            }

            if (safeAtPlayer() > maxCrystalDamage) {
                note("A nearby crystal makes opening a box unsafe.")
                return@safeEventListener
            }
            // Use an owned shulker first, then an existing chest before placing another.
            // Prefer the shulker that actually contains a currently missing item.
            val inventoryShulker = findInventorySupplyShulker(template)
            if (inventoryShulker != null) {
                val target = findSafePlace(false) ?: run {
                    fail("No reachable place for a supply container nearby.")
                    return@safeEventListener
                }
                place(target, inventoryShulker)
                return@safeEventListener
            }

            if (!takeFromEnderChest) {
                fail("No useful supply shulker in inventory; taking from ender chests is disabled.")
                return@safeEventListener
            }

            val nearby = if (hasFreeOrDroppableSlot(template)) findNearbyEnderChest() else null
            if (nearby != null) {
                placedPos = nearby
                openAttempts = 0
                open(nearby)
                return@safeEventListener
            }

            val inventoryEnderChest = findInventoryEnderChestSlot(template)
            if (inventoryEnderChest != null) {
                val target = findSafePlace(true) ?: run {
                    fail("No reachable place for a supply container nearby.")
                    return@safeEventListener
                }
                place(target, inventoryEnderChest)
            } else {
                fail("No supply shulker or reachable ender chest was found, and no ender chest is in inventory.")
            }
        }
        safeEventListener<TickEvent.Pre> { anarchyInventoryTick() }
    }

    private fun SafeClientEvent.isSupplyContainer(pos: BlockPos): Boolean {
        val block = world.getBlockState(pos).block
        return block is ShulkerBoxBlock || block == Blocks.ENDER_CHEST
    }

    private fun SafeClientEvent.canOpenEnderChest(pos: BlockPos): Boolean =
        !world.getBlockState(pos.above()).isRedstoneConductor(world, pos.above())

    /** The handler is ready only once vanilla has applied the server's contents. */
    fun onContainerSync(packet: ClientboundContainerSetContentPacket) {
        if (fullNullCheck()) return
        runSafe {
            val handler = player.containerMenu
            if (packet.containerId != handler.containerId ||
                handler !is ShulkerBoxMenu && handler !is ChestMenu) return@runSafe
            if (syncedContainer !== handler) {
                lastTake = 0L
                lastContainerMove = System.currentTimeMillis()
            }
            syncedContainer = handler
        }
    }

    private fun SafeClientEvent.containerSynced(handler: AbstractContainerMenu): Boolean {
        if (syncedContainer === handler) return true
        if (player.containerMenu !== handler) return false
        val now = System.currentTimeMillis()
        val latency = connection.getPlayerInfo(player.uuid)?.latency?.coerceAtLeast(0) ?: 0
        if (syncWaitStarted == 0L) syncWaitStarted = now
        if (now - syncWaitStarted >= (latency * 4L + 3000L).coerceAtMost(5000L)) {
            fail("The server did not send the container contents.")
        }
        return false
    }

    private fun supplySessionActive(): Boolean =
        activeContainer != null || pendingPos != null || placedPos != null

    /** Chest-only Anarchy maintenance while Auto Supply is not running a supply session. */
    private fun SafeClientEvent.anarchyInventoryTick() {
        if (!isSupplying() || preciseSourceOnly || fullNullCheck() || AntiRegear.ownsContainer() || supplySessionActive() || pendingShulker != null) return
        val handler = player.containerMenu
        if (handler !is ChestMenu && handler !is ShulkerBoxMenu) {
            arrangedContainer = null
            containerTicks = 0
            quietTicks = 0
            supplyShulkerTaken = false
            return
        }
        if (handler !== arrangedContainer) {
            observeContainer(mc.gui.screen())
            if (handler !== arrangedContainer) return
        }
        if (isEnderChest(handler)) return // Never run ordinary chest maintenance on an ender chest.
        containerTicks++
        if (!containerSynced(handler)) return
        if (!handler.carried.isEmpty || handBusy) return
        if (containerTicks < 10) return
        if (++arrangeTicks < tickDelay) return
        arrangeTicks = 0
        val template = supplyTemplate()
        if (template == null && templateRequired()) {
            fail("Run .save inv <name> and select a valid template in Auto Supply before using Template Only.")
            return
        }
        val moved = template != null && dropUnwanted(template) || takeNeeded(template)
        if (moved) {
            quietTicks = 0
            lastTake = System.currentTimeMillis()
            return
        }
        if (++quietTicks >= 20) {
            player.closeContainer()
            arrangedContainer = null
            containerTicks = 0
            quietTicks = 0
        }
    }

    private fun SafeClientEvent.inventorySnapshot(): List<ItemStack> = (0..35).map { player.inventory.getItem(it) }

    private fun SafeClientEvent.dropUnwanted(template: List<ItemStack>): Boolean {
        if (!dropJunk) return false
        val handler = player.containerMenu
        if (handler !is ChestMenu && handler !is ShulkerBoxMenu) return false
        val snapshot = inventorySnapshot()
        val blockers = InventoryLayoutPlanner.blockedSupplySlots(snapshot, template, { it.count }, ::sameStack) { index ->
            handler.slots.any { slot ->
                slot.container !== player.inventory && slot.mayPickup(player) && sameStack(slot.item, template[index])
            }
        }
        return dropJunkStep(template, prioritySlots = blockers)
    }

    private fun SafeClientEvent.shulkerDropPriority(
        template: List<ItemStack>,
        targets: Iterable<Int>,
        slots: List<Slot>
    ): Set<Int> {
        val snapshot = inventorySnapshot()
        return InventoryLayoutPlanner.shulkerBlockedSlots(
            snapshot,
            template,
            targets,
            { it.count },
            ::sameStack
        ) { index ->
            slots.any { slot ->
                slot.mayPickup(player) && supplyItems.canFill(snapshot[index], template[index], slot.item)
            }
        }
    }

    private fun SafeClientEvent.protectedDropIndexes(snapshot: List<ItemStack>): Set<Int> {
        val protected = linkedSetOf<Int>()
        protected.addAll(armorProtectedIndexes())
        // Protect the best chestplate when wearing an elytra (e.g. ElytraFly swap), and vice versa.
        if (player.getItemBySlot(EquipmentSlot.CHEST).item == Items.ELYTRA) {
            bestInventoryArmorSlot(EquipmentSlot.CHEST)?.let { protected.add(it) }
        } else {
            (0..35).filter { snapshot[it].item == Items.ELYTRA }
                .maxByOrNull { remainingDurability(snapshot[it]) }
                ?.let { protected.add(it) }
        }
        for (index in snapshot.indices) {
            val stack = snapshot[index]
            if (stack.isEmpty) continue
            if ((stack.item as? BlockItem)?.block is ShulkerBoxBlock) {
                protected.add(index)
            } else if (takeFromEnderChest && stack.item == Items.ENDER_CHEST) {
                protected.add(index)
            }
        }
        return protected
    }

    private fun SafeClientEvent.passiveBlockedIndexes(snapshot: List<ItemStack>): Set<Int> {
        val now = System.currentTimeMillis()
        val x = player.x
        val y = player.y
        val z = player.z
        return snapshot.indices.filterTo(linkedSetOf()) { index ->
            val stack = snapshot[index]
            !stack.isEmpty && passiveDropGuard.isBlocked(stack.item, x, y, z, now)
        }
    }

    private fun SafeClientEvent.dropJunkStep(
        template: List<ItemStack>,
        prioritySlots: Set<Int> = emptySet(),
        extraProtected: Set<Int> = emptySet(),
        passive: Boolean = false
    ): Boolean {
        if (!dropJunk || handBusy) return false
        val handler = player.containerMenu
        if (!handler.carried.isEmpty) return false
        val snapshot = inventorySnapshot()
        val protected = protectedDropIndexes(snapshot) + extraProtected +
            if (passive) passiveBlockedIndexes(snapshot) else emptySet()
        val index = InventoryLayoutPlanner.nextDropSlot(
            snapshot,
            template,
            { it.count },
            // A mismatched potion or enchantment is not disposable junk.
            { a, b -> !a.isEmpty && !b.isEmpty && a.item == b.item },
            protected,
            prioritySlots
        ) ?: return false
        val id = indexToId(index)
        val slot = handler.slots.getOrNull(id) ?: return false
        val stack = snapshot[index]
        if (stack.isEmpty || !slot.mayPickup(player) || !ItemStack.matches(stack, slot.item)) return false
        val beforeCount = slot.item.count
        if (!SupplyInventory.clickSlot(handler.containerId, id, 1, ContainerInput.THROW, player)) return false
        val after = slot.item
        val changed = after.isEmpty || after.count < beforeCount || after.item != stack.item
        if (changed && passive) {
            val remaining = (0..35).sumOf { i ->
                val s = player.inventory.getItem(i)
                if (!s.isEmpty && s.item == stack.item) s.count else 0
            }
            passiveDropGuard.onDropped(stack.item, remaining, player.x, player.y, player.z, System.currentTimeMillis())
        }
        return changed
    }

    private fun SafeClientEvent.hasFreeOrDroppableSlot(template: List<ItemStack>?): Boolean {
        if (hasEmptyInventorySlot()) return true
        if (!dropJunk || template == null) return false
        val snapshot = inventorySnapshot()
        return InventoryLayoutPlanner.nextDropSlot(
            snapshot,
            template,
            { it.count },
            { a, b -> !a.isEmpty && !b.isEmpty && a.item == b.item },
            protectedDropIndexes(snapshot)
        ) != null
    }

    private fun SafeClientEvent.restoreLayout(
        template: List<ItemStack>, containerSlots: List<Slot> = emptyList(),
        targets: IntRange = 0..35
    ): Boolean {
        val operation = InventoryLayoutPlanner.next(
            inventorySnapshot(), template,
            { it.count }, { a, b -> sameStack(a, b) }, { a, b -> ItemStack.isSameItemSameComponents(a, b) },
            { target -> containerSlots.any { it.mayPickup(player) && sameStack(it.item, template[target]) } }, targets
        ) ?: return false
        return operation.amount?.let { transfer(operation.source, operation.target, it) }
            ?: move(operation.source, operation.target)
    }

    private fun SafeClientEvent.restoreHotbar(): Boolean {
        for (target in 0..8) {
            val current = player.inventory.getItem(target)
            if (current.isEmpty || !current.isStackable || current.count >= current.maxStackSize) continue
            val source = (35 downTo 9).firstOrNull {
                ItemStack.isSameItemSameComponents(player.inventory.getItem(it), current)
            } ?: continue
            if (transfer(source, target, minOf(current.maxStackSize - current.count,
                    player.inventory.getItem(source).count))) return true
        }
        return false
    }

    private fun SafeClientEvent.stackExtras(template: List<ItemStack>?): Boolean {
        for (target in 9..34) {
            val current = player.inventory.getItem(target)
            if (current.isEmpty || !current.isStackable) continue
            val limit = if (template != null && !template[target].isEmpty) continue else current.maxStackSize
            if (current.count >= limit) continue
            for (source in 35 downTo target + 1) {
                val candidate = player.inventory.getItem(source)
                if (!ItemStack.isSameItemSameComponents(candidate, current)) continue
                val available = if (template == null) candidate.count else availableFrom(source, template)
                val amount = minOf(limit - current.count, available)
                if (amount > 0) return transfer(source, target, amount)
            }
        }
        return false
    }

    private fun SafeClientEvent.availableFrom(source: Int, template: List<ItemStack>): Int {
        val stack = player.inventory.getItem(source)
        val reserve = if (sameStack(stack, template[source])) template[source].count else 0
        return (stack.count - reserve).coerceAtLeast(0)
    }

    private fun SafeClientEvent.move(source: Int, target: Int): Boolean {
        if (source !in 0..35 || target !in 0..35) return false
        val handler = player.containerMenu
        val sourceSlot = indexToId(source)
        val targetSlot = indexToId(target)
        if (sourceSlot < 0 || targetSlot < 0) return false
        fun click(slot: Int) = SupplyInventory.clickSlot(handler.containerId, slot, 0, ContainerInput.PICKUP, player)
        if (!handler.carried.isEmpty || !click(sourceSlot)) return false
        if (!click(targetSlot)) {
            click(sourceSlot)
            return false
        }
        return handler.carried.isEmpty || click(sourceSlot)
    }

    private fun SafeClientEvent.transfer(source: Int, target: Int, amount: Int): Boolean =
        SupplyInventory.takeBetweenSlots(indexToId(source), indexToId(target), amount, player)

    private fun SafeClientEvent.takeNeeded(template: List<ItemStack>?): Boolean {
        val handler = player.containerMenu
        val containerSlots = handler.slots.filter { it.container !== player.inventory }
        if (containerSlots.size !in 1..54) return false
        if (takeArmor && takeMissingArmor(containerSlots)) return true
        if (template != null) {
            val snapshot = inventorySnapshot()
            for (targets in listOf(0..8, 9..35)) {
                for (target in targets) {
                    val wanted = template[target]
                    if (wanted.isEmpty) continue
                    val targetStack = player.inventory.getItem(target)
                    if (!targetStack.isEmpty && !sameStack(targetStack, wanted)) continue
                    val amount = InventoryLayoutPlanner.supplyAmount(
                        snapshot, template, target, { it.count }, ::sameStack
                    )
                    if (amount <= 0) continue
                    val source = containerSlots.firstOrNull { sourceSlot ->
                        val stack = sourceSlot.item
                        sourceSlot.mayPickup(player) && !stack.isEmpty && sameStack(stack, wanted) &&
                                (targetStack.isEmpty || ItemStack.isSameItemSameComponents(stack, targetStack))
                    } ?: continue
                    if (takeIntoSlot(source.index, target, minOf(amount, source.item.count))) return true
                }
                if (restoreLayout(template, containerSlots, targets)) return true
            }
            return stackItems && stackExtras(template)
        }
        if (restoreHotbar()) return true
        for (target in 0..35) {
            val owned = player.inventory.getItem(target)
            if (owned.isEmpty || owned.count >= owned.maxStackSize) continue
            val source = containerSlots.firstOrNull {
                it.mayPickup(player) && ItemStack.isSameItemSameComponents(it.item, owned)
            } ?: continue
            val amount = minOf(owned.maxStackSize - owned.count, source.item.count)
            if (amount > 0 && takeIntoSlot(source.index, target, amount)) return true
        }
        return stackItems && stackExtras(null)
    }

    private fun SafeClientEvent.takeIntoSlot(source: Int, target: Int, amount: Int): Boolean =
        SupplyInventory.takeBetweenSlots(source, indexToId(target), amount, player)

    private fun SafeClientEvent.armorProtectedIndexes(): Set<Int> = armorSlots.keys.asSequence()
        .filter { needsArmor(it) }
        .mapNotNull { slot -> findBestInventoryArmorSlot(slot, player.getItemBySlot(slot)) }
        .toSet()

    /** Saved Anarchy template selected on this module. */
    internal fun supplyTemplate(): List<ItemStack>? = runSafe {
        InventoryTemplate.get(player.registryAccess(), templateName)
    }

    internal fun templateRequired() = templateOnly || !InventoryTemplate.isMissing(templateName)

    internal fun sameStack(a: ItemStack, b: ItemStack): Boolean = InventoryTemplate.same(a, b)

    /** Move one useful supply shulker from an ender chest into the player inventory. */
    private fun SafeClientEvent.takeSupplyShulker(template: List<ItemStack>?): Boolean {
        if (fullNullCheck() || handBusy || !takeFromEnderChest || supplyShulkerTaken || pendingShulker != null) return false
        val handler = player.containerMenu as? ChestMenu ?: return false
        if (!isEnderChest(handler) || syncedContainer !== handler || !handler.carried.isEmpty) return false
        val neededSlots = neededSupplySlots(template)
        val candidates = handler.slots.filter { slot ->
            slot.container !== player.inventory && slot.mayPickup(player)
        }
        val neededSource = candidates.firstOrNull { slot ->
            shulkerContainsSupply(slot.item, template, neededSlots)
        }
        val source = if (neededSource != null) neededSource
            // Auto only uses shulkers containing a missing item; manual top-ups may use any useful one.
            else if (preciseSourceOnly) return false
            else candidates.firstOrNull { slot -> shulkerContainsSupply(slot.item, template) } ?: return false
        val target = (9..35).firstOrNull { player.inventory.getItem(it).isEmpty }
            ?: (0..8).firstOrNull { player.inventory.getItem(it).isEmpty }
            ?: return false
        val expected = source.item.copyWithCount(1)
        if (!takeIntoSlot(source.index, target, 1) || player.containerMenu !== handler || !handler.carried.isEmpty ||
            !ItemStack.matches(expected, player.inventory.getItem(target))) return false
        val latency = connection.getPlayerInfo(player.uuid)?.latency?.coerceAtLeast(0) ?: 0
        pendingShulker = ShulkerTransfer(handler, target, expected,
            System.currentTimeMillis() + (latency * 2L + 150L).coerceIn(250L, 5000L))
        return true
    }

    /** Fill each saved Anarchy slot directly from the open shulker, one stack at a time. */
    private fun SafeClientEvent.supplyRegearStep(template: List<ItemStack>?, targets: Iterable<Int>, slots: List<Slot>): Boolean {
        if (fullNullCheck() || handBusy) return false
        val handler = player.containerMenu
        if (!handler.carried.isEmpty) return false
        if (takeArmor && takeMissingArmor(slots, wholeStacks = true)) return true
        for (target in targets) {
            val current = player.inventory.getItem(target)
            val wanted = template?.getOrNull(target) ?: current
            val source = slots.firstOrNull {
                it.mayPickup(player) && supplyItems.canFill(current, wanted, it.item)
            } ?: continue
            if (takeSupplyStack(source.index, target)) return true
        }
        return false
    }

    /** Supply a missing or higher-durability armor piece into a player slot. */
    private fun SafeClientEvent.takeMissingArmor(
        containerSlots: List<Slot>, wholeStacks: Boolean = false, enabled: Boolean = takeArmor
    ): Boolean {
        if (fullNullCheck() || !enabled) return false
        for (equipment in armorSlots.keys) {
            if (!needsSupplyArmor(equipment)) continue
            val source = containerSlots.filter {
                it.mayPickup(player) && canSupplyArmor(it.item, equipment)
            }.maxWithOrNull(compareBy(armorCandidateComparator) { it.item }) ?: continue
            val target = armorSupplyTarget(source.item, equipment, wholeStacks) ?: continue
            if (if (wholeStacks) takeSupplyStack(source.index, target)
                else SupplyInventory.takeBetweenSlots(source.index, indexToId(target), 1, player)
            ) return true
        }
        return false
    }

    private fun SafeClientEvent.armorSupplyTarget(candidate: ItemStack, equipment: EquipmentSlot, swap: Boolean): Int? =
        (9..35).firstOrNull { player.inventory.getItem(it).isEmpty } ?: (0..8).firstOrNull { player.inventory.getItem(it).isEmpty }
            ?: if (swap) (9..35).firstOrNull {
                val stack = player.inventory.getItem(it)
                stack.armorSlot == equipment && hasHigherArmorDurability(candidate, stack)
            } else null

    /** Merge if possible, otherwise exchange only these two slots and return the displaced stack. */
    private fun SafeClientEvent.takeSupplyStack(source: Int, target: Int): Boolean {
        val handler = player.containerMenu
        val from = handler.slots.getOrNull(source) ?: return false
        val targetId = indexToId(target)
        val to = handler.slots.getOrNull(targetId) ?: return false
        if (target !in 0..35 || from.container === player.inventory || !from.mayPickup(player) ||
            from.item.isEmpty || !handler.carried.isEmpty || !to.mayPlace(from.item)) return false
        val stack = from.item
        if (to.item.isEmpty || ItemStack.isSameItemSameComponents(stack, to.item)) {
            val amount = minOf(stack.count, to.getMaxStackSize(stack) - to.item.count)
            return SupplyInventory.takeBetweenSlots(source, targetId, amount, player)
        }
        if (!to.mayPickup(player) || stack.count > to.getMaxStackSize(stack) ||
            !from.mayPlace(to.item) || to.item.count > from.getMaxStackSize(to.item)) return false
        val wanted = stack.copy()
        val displaced = to.item.copy()
        fun click(id: Int) = SupplyInventory.clickSlot(handler.containerId, id, 0, ContainerInput.PICKUP, player)
        if (!click(source)) return false
        click(targetId)
        if (!handler.carried.isEmpty) click(source)
        return player.containerMenu === handler && handler.carried.isEmpty &&
            ItemStack.matches(to.item, wanted) && ItemStack.matches(from.item, displaced)
    }

    private val armorSlots = linkedMapOf(
        EquipmentSlot.HEAD to 39,
        EquipmentSlot.CHEST to 38,
        EquipmentSlot.LEGS to 37,
        EquipmentSlot.FEET to 36
    )

    private fun armorScore(stack: ItemStack): Double {
        if (stack.armorSlot == null) return -1.0
        return stack.armorProtection + stack.armorToughness * 0.1 +
                stack.getEnchantmentLevel(Enchantments.PROTECTION) * 0.25
    }

    private val armorCandidateComparator = compareBy<ItemStack>(
        { !isLowArmorDurability(it) },
        { if (!isLowArmorDurability(it)) armorScore(it) else armorDurabilityRatio(it) },
        { armorDurabilityRatio(it) },
        { remainingDurability(it) },
        { armorScore(it) }
    )

    private fun isValidArmorCandidate(stack: ItemStack, equipment: EquipmentSlot): Boolean =
        stack.armorSlot == equipment &&
            stack.getEnchantmentLevel(Enchantments.BINDING_CURSE) == 0 &&
            stack.getEnchantmentLevel(Enchantments.FROST_WALKER) == 0

    private fun SafeClientEvent.bestInventoryArmor(equipment: EquipmentSlot): ItemStack? =
        (0..35).map { player.inventory.getItem(it) }
            .filter { isValidArmorCandidate(it, equipment) }
            .maxWithOrNull(armorCandidateComparator)

    private fun SafeClientEvent.bestInventoryArmorSlot(equipment: EquipmentSlot): Int? =
        (0..35).filter { isValidArmorCandidate(player.inventory.getItem(it), equipment) }
            .maxWithOrNull(compareBy(armorCandidateComparator) { player.inventory.getItem(it) })

    private fun SafeClientEvent.findBestInventoryArmorSlot(equipment: EquipmentSlot, equipped: ItemStack): Int? =
        (0..35).filter { slot ->
            val stack = player.inventory.getItem(slot)
            isValidArmorCandidate(stack, equipment) && hasHigherArmorDurability(stack, equipped)
        }.maxWithOrNull(compareBy(armorCandidateComparator) { player.inventory.getItem(it) })

    private fun SafeClientEvent.hasSufficientInventoryArmor(equipment: EquipmentSlot): Boolean {
        val equipped = player.getItemBySlot(equipment)
        val best = bestInventoryArmor(equipment) ?: return false
        return !isLowArmorDurability(best) && hasHigherArmorDurability(best, equipped)
    }

    private fun SafeClientEvent.equipBetterArmorFromInventory(): Boolean {
        if (handBusy || mc.gui.screen() != null || player.containerMenu !== player.inventoryMenu) return false
        for (equipment in armorSlots.keys) {
            val equipped = player.getItemBySlot(equipment)
            if (equipment == EquipmentSlot.CHEST && equipped.item == Items.ELYTRA && ElytraFly.isEnabled) continue
            if (!equipped.isEmpty && !isLowArmorDurability(equipped)) continue
            if (!equipped.isEmpty && equipped.getEnchantmentLevel(Enchantments.BINDING_CURSE) > 0) continue
            val bestSlot = findBestInventoryArmorSlot(equipment, equipped) ?: continue
            InvUtils.move().from(bestSlot).toArmor(equipment.index)
            return true
        }
        return false
    }

    private fun SafeClientEvent.neededSupplySlots(template: List<ItemStack>?): Set<Int> {
        val inventory = inventorySnapshot()
        // Equipped gear and offhand items are owned but are never destinations for container clicks.
        val owned = inventory + armorSlots.keys.map { player.getItemBySlot(it) } + player.offhandItem
        return lowSupplySlots(template ?: inventory, owned, template == null, { it.count }, { it.maxStackSize },
            if (template == null) ItemStack::isSameItemSameComponents else ::sameStack,
            { (it.item as? BlockItem)?.block is ShulkerBoxBlock }, threshold)
    }

    /** A supply run must happen while the player can actually stand still and use containers. */
    private fun SafeClientEvent.hasEmptyInventorySlot(): Boolean = player.inventory.freeSlot >= 0

    private fun SafeClientEvent.armorNeedsAutoSupply(): Boolean =
        armorSlots.keys.any { needsSupplyArmor(it) }

    private fun SafeClientEvent.needsSupply(template: List<ItemStack>?): Boolean {
        if (armorNeedsAutoSupply()) return true
        if (preciseSourceOnly) return neededSupplySlots(template).isNotEmpty()
        return findInventorySupplyShulker(template) != null || (0..35).any { index ->
            val current = player.inventory.getItem(index)
            supplyItems.needsSlot(current, template?.get(index) ?: current)
        }
    }

    private fun SafeClientEvent.needsSupplyArmor(equipment: EquipmentSlot): Boolean =
        takeArmor && needsArmor(equipment) && player.getItemBySlot(equipment).getEnchantmentLevel(Enchantments.BINDING_CURSE) == 0 &&
            !hasSufficientInventoryArmor(equipment)

    private fun SafeClientEvent.canSupplyArmor(candidate: ItemStack, equipment: EquipmentSlot): Boolean {
        if (!isValidArmorCandidate(candidate, equipment) || !needsSupplyArmor(equipment)) return false
        val equipped = player.getItemBySlot(equipment)
        if (!hasHigherArmorDurability(candidate, equipped)) return false
        val bestBackup = bestInventoryArmor(equipment)
        return bestBackup == null || hasHigherArmorDurability(candidate, bestBackup)
    }

    private fun SafeClientEvent.findInventorySupplyShulker(
        template: List<ItemStack>?, neededSlots: Set<Int> = neededSupplySlots(template),
        onlyNeeded: Boolean = preciseSourceOnly
    ): Int? {
        fun find(targets: Iterable<Int>) = (0..35).firstOrNull { index ->
            shulkerContainsSupply(player.inventory.getItem(index), template, targets, index)
        }
        return find(neededSlots) ?: if (onlyNeeded) null else find(0..35)
    }

    private fun SafeClientEvent.shulkerContainsSupply(
        stack: ItemStack, template: List<ItemStack>?, targets: Iterable<Int> = 0..35, inventorySlot: Int? = null
    ): Boolean = supplyItems.shulkerContains(stack) { contained ->
        val equipment = contained.armorSlot
        val freesSlot = inventorySlot != null && stack.count == 1
        if (equipment != null && canSupplyArmor(contained, equipment) &&
            (freesSlot || hasFreeOrDroppableSlot(template) || armorSupplyTarget(contained, equipment, true) != null)) return@shulkerContains true
        targets.any { index ->
            val current = player.inventory.getItem(index)
            supplyItems.canFill(current, template?.get(index) ?: current, contained,
                willEmptySlot = freesSlot && inventorySlot == index)
        }
    }

    private fun SafeClientEvent.findInventoryEnderChestSlot(template: List<ItemStack>? = null): Int? = (0..35).firstOrNull {
        val stack = player.inventory.getItem(it)
        stack.item == Items.ENDER_CHEST && (stack.count == 1 || hasFreeOrDroppableSlot(template))
    }

    private fun SafeClientEvent.findNearbyEnderChest(): BlockPos? {
        val radius = kotlin.math.ceil(range).toInt()
        return BlockPos.withinBoxByManhattanDistance(player.blockPosition(), radius, radius, radius).asSequence()
            .filter {
                world.getBlockState(it).isOf(Blocks.ENDER_CHEST) &&
                    player.distanceToSqr(it.toVec3dCenter()) <= range * range &&
                    canOpenEnderChest(it) && openHit(it) != null
            }
            .map { it.immutable() }
            .minByOrNull { player.distanceToSqr(it.toVec3dCenter()) }
    }

    private fun isEnderChest(handler: AbstractContainerMenu) = handler === enderChestMenu

    private fun SafeClientEvent.isExpectedAutoMenu(handler: AbstractContainerMenu): Boolean {
        if (activeContainer != null) return handler === activeContainer
        val pos = placedPos ?: return false
        if (openAttempts == 0) return false
        return when (world.getBlockState(pos).block) {
            is ShulkerBoxBlock -> handler is ShulkerBoxMenu
            Blocks.ENDER_CHEST -> takeFromEnderChest && isEnderChest(handler)
            else -> false
        }
    }

    private fun SafeClientEvent.observeContainer(screen: Screen?) {
        if (fullNullCheck()) return
        val handler = when (screen) {
            is ContainerScreen -> screen.menu
            is ShulkerBoxScreen -> screen.menu
            else -> return
        }
        if (handler === arrangedContainer) return
        arrangedContainer = handler
        regearTargets = null
        syncWaitStarted = System.currentTimeMillis()
        interactedContainer = null
        supplyShulkerTaken = false
        arrangeTicks = 0
        containerTicks = 0
        quietTicks = 0
    }

    private fun SafeClientEvent.identifyEnderChest(screen: ContainerScreen): Boolean {
        val interacted = interactedContainer?.takeIf { player.tickCount - interactionTick in 0..40 }
        val physicalChest = when (interacted?.let { world.getBlockState(it).block }) {
            Blocks.ENDER_CHEST -> true
            is ChestBlock, is BarrelBlock, is ShulkerBoxBlock -> false
            else -> null // A placement/support click says nothing about the opened menu.
        }
        val titleKey = (screen.title.contents as? TranslatableContents)?.key
        // In an autonomous open race, a recent click must not override a vanilla storage title.
        if (preciseSourceOnly && (titleKey == "container.chest" || titleKey == "container.barrel")) return false
        return autoSupplyIsEnderChest(
            screen.menu.rowCount, physicalChest, titleKey == "container.enderchest"
        )
    }

    /** Called before setScreen so Auto Supply can hide its own container screen. */
    fun onContainerScreen(screen: Screen?): Boolean = runSafe {
        if (screen is ContainerScreen) {
            if (screen.menu !== enderChestMenu) enderChestMenu = screen.menu.takeIf { identifyEnderChest(screen) }
            interactedContainer = null
        } else if (player.containerMenu !== enderChestMenu) {
            enderChestMenu = null
        }
        if (!isSupplying() || AntiRegear.ownsContainer()) return@runSafe false
        if (screen !is ContainerScreen && screen !is ShulkerBoxScreen) return@runSafe false
        val handled = screen
        if (preciseSourceOnly && !isExpectedAutoMenu(handled.menu)) return@runSafe false
        observeContainer(screen)
        if (!hideContainer) return@runSafe false
        if (isEnderChest(handled.menu) && !takeFromEnderChest) return@runSafe false
        if (hiddenHandler !== handled.menu) {
            hiddenHandler = handled.menu
            hiddenTitle = handled.title.string
        }
        true
    } ?: false

    fun SafeClientEvent.closeHiddenContainerWithInventoryKey() {
        if (!isEnabled || !hideContainer || mc.gui.screen() != null || hiddenHandler == null ||
            mc.player?.containerMenu !== hiddenHandler || !mc.options.keyInventory.consumeClick()) return
        while (mc.options.keyInventory.consumeClick()) {}
        closeHiddenContainer()
    }

    private fun SafeClientEvent.closeHiddenContainer() {
        val handler = hiddenHandler
        hiddenHandler = null

        if (handler != null && mc.player?.containerMenu === handler) player.closeContainer()
        finishSupply()
    }

    private fun closeSupplyContainer() {
        val owner = mc.player ?: return
        if (owner.containerMenu === hiddenHandler) hiddenHandler = null
        if (owner.containerMenu === activeContainer || owner.containerMenu === arrangedContainer && !isEnderChest(owner.containerMenu))
            owner.closeContainer()
        activeContainer = null
        syncedContainer = null
    }

    private fun SafeClientEvent.findSafePlace(enderChest: Boolean): PlaceInfo? {
        fun teammate(entity: Entity) = FriendManager.isTeammate(entity)
        val others = world.players().filter { it !== player && it.isAlive && !it.isSpectator }
        val enemyRange = 8.0
        val target = CombatManager.target?.takeIf {
            it !== player && it.isAlive && !it.isSpectator && world.getEntity(it.id) === it && !teammate(it)
        } ?: others.filter {
            !teammate(it) && player.distanceToSqr(it) <= enemyRange * enemyRange
        }.minByOrNull { player.distanceToSqr(it) }
        val targetPos = target?.position()
        val teammateRange = range + enemyRange
        val teammates = others.filter {
            teammate(it) && player.distanceToSqr(it) <= teammateRange * teammateRange
        }.map { it.position() }
        fun targetDistance(pos: Vec3) = targetPos?.distanceTo(pos) ?: Double.POSITIVE_INFINITY
        fun teammateDistance(pos: Vec3) = teammates.minOfOrNull { it.distanceTo(pos) } ?: Double.POSITIVE_INFINITY
        // Maximize the weakest clearance; the target needs 1.5x the space of a teammate.
        val comparator = compareByDescending<PlaceInfo> { info ->
            val pos = info.placedPos.toVec3dCenter()
            minOf(targetDistance(pos) / 1.5, teammateDistance(pos))
        }.thenByDescending { targetPos?.distanceToSqr(it.placedPos.toVec3dCenter()) ?: 0.0 }
            .thenByDescending { teammateDistance(it.placedPos.toVec3dCenter()) }
            .thenBy { player.distanceToSqr(it.placedPos.toVec3dCenter()) }
        fun best(candidates: Sequence<BlockPos>) = candidates.mapNotNull { validPlacement(it, enderChest) }
            .minWithOrNull(comparator)
        // Compare the full range whenever a target or nearby teammate needs clearance.
        if (targetPos == null && teammates.isEmpty()) {
            val hit = mc.hitResult as? BlockHitResult
            if (hit?.type == HitResult.Type.BLOCK) {
                val primary = hit.blockPos.relative(hit.direction)
                val candidates = mutableListOf(primary)
                for (side in Direction.Plane.HORIZONTAL) candidates.add(primary.relative(side))
                if (hit.direction.axis.isHorizontal) {
                    candidates.add(primary.above())
                    candidates.add(hit.blockPos.above().relative(hit.direction))
                    for (side in Direction.Plane.HORIZONTAL) {
                        if (side != hit.direction && side != hit.direction.opposite)
                            candidates.add(hit.blockPos.relative(side).relative(hit.direction))
                    }
                }
                best(candidates.asSequence())?.let { return it }
            }
            if (!fallbackPlace) return null
        }
        val origin = player.blockPosition()
        val extent = kotlin.math.ceil(range).toInt()
        return best(BlockPos.betweenClosed(origin.offset(-extent, -extent, -extent), origin.offset(extent, extent, extent))
            .asSequence().map { it.immutable() })
    }

    private fun SafeClientEvent.validPlacement(pos: BlockPos, enderChest: Boolean): PlaceInfo? {
        if (player.distanceToSqr(pos.toVec3dCenter()) > range * range ||
            !world.getBlockState(pos).canBeReplaced() ||
            world.getEntitiesOfClass(Entity::class.java, AABB(pos)) {
                !it.isSpectator && it !is ItemEntity && it !is FireworkRocketEntity
            }.isNotEmpty()) return null
        val container = if (enderChest) Blocks.ENDER_CHEST.defaultBlockState() else Blocks.SHULKER_BOX.defaultBlockState()
        // Check opening reach before placing, while the container is still only a candidate.
        if (openHit(pos, container, virtual = true) == null) return null
        for (support in Direction.entries) {
            if (support == Direction.UP) continue
            val neighbor = pos.relative(support)
            val side = support.opposite
            val state = world.getBlockState(neighbor)
            if (state.canBeReplaced() ||
                forceUnsneak && isSneaking() && (state.block in sneakBlocks || state.block is ShulkerBoxBlock) ||
                !(if (enderChest) canOpenEnderChest(pos) else canOpen(pos, side))) continue
            val hit = interactionHit(neighbor, side, state) ?: continue
            val offset = hit.location.subtract(Vec3.atLowerCornerOf(neighbor))
            return PlaceInfo(neighbor, side, player.eyePosition.distanceTo(hit.location),
                Vec3f(offset.x.toFloat(), offset.y.toFloat(), offset.z.toFloat()), hit.location, pos)
        }
        return null
    }

    private fun SafeClientEvent.place(info: PlaceInfo, slot: Int): Boolean {
        if (slot !in 0..35 || handBusy || mc.gui.screen() != null ||
            player.containerMenu !== player.inventoryMenu) return false
        val material = player.inventory.getItem(slot).copy()
        val block = (material.item as? BlockItem)?.block ?: return false
        if (block == Blocks.ENDER_CHEST && !takeFromEnderChest) return false
        val current = validPlacement(info.placedPos, block == Blocks.ENDER_CHEST) ?: return false
        releaseSneakForRegear()
        if (forceUnsneak && isSneaking()) return false
        val mode = when {
            slot > 8 || swap == Swap.SilentBypass -> CombatSystem.SwitchMode.Bypass
            swap == Swap.Normal -> CombatSystem.SwitchMode.Switch
            else -> CombatSystem.SwitchMode.Silent
        }
        var placed = false
        val sent = runSafe {
            withSlot(slot, mode) {
                placed = placeBlock(current.hitResult, rotate = rotate, renderPos = current.placedPos)
            }
        } == true && placed
        if (sent) {
            if (block is ShulkerBoxBlock) AntiRegear.addSafe(info.placedPos)
            idleTicks = 0
            lastReason = null
            val now = System.currentTimeMillis()
            if (pendingPos == null) {
                placementStarted = now
                placementAttempts = 0
                placementStack = material
            }
            pendingPos = info.placedPos
            lastPlacement = now
            placementAttempts++
            openAttempts = 0
        }
        return sent
    }

    private fun SafeClientEvent.isSneaking(): Boolean = serverSneaking || player.isShiftKeyDown ||
        player.input.keyPresses.shift() || mc.options.keyShift.isDown

    private fun SafeClientEvent.releaseSneakForRegear() {
        if (!forceUnsneak || !isSneaking()) return
        mc.options.keyShift.isDown = false
    }

    private fun SafeClientEvent.safeAtPlayer(): Double = nearbyCrystals().maxOfOrNull {
        runSafe { calcDamage(player, player.position(), player.boundingBox, it.x, it.y, it.z, BlockPos.MutableBlockPos(), true).toDouble() } ?: Double.POSITIVE_INFINITY
    } ?: 0.0

    private fun SafeClientEvent.nearbyCrystals(): List<EndCrystal> = world.entitiesForRendering()
        .filterIsInstance<EndCrystal>().filter { it.isAlive && it.distanceToSqr(player) < 144.0 }

    private fun SafeClientEvent.open(pos: BlockPos) {
        if (player.distanceToSqr(pos.toVec3dCenter()) > range * range) {
            fail("The supply container is out of reach.")
            return
        }
        if (openAttempts >= 10) {
            fail("Could not open the supply container at ${pos.x}, ${pos.y}, ${pos.z}; clear access and open it manually.")
            return
        }
        val state = world.getBlockState(pos)
        if (state.isOf(Blocks.ENDER_CHEST) && !takeFromEnderChest) {
            fail("Taking supplies from ender chests is disabled.")
            return
        }
        if (state.isOf(Blocks.ENDER_CHEST) && !canOpenEnderChest(pos)) {
            fail("The ender chest is blocked from above; clear its lid.")
            return
        }
        if (state.block is ShulkerBoxBlock && !canOpen(pos, state.getValue(ShulkerBoxBlock.FACING))) {
            fail("The shulker lid is blocked; clear its opening side.")
            return
        }
        releaseSneakForRegear()
        if (isSneaking()) return
        val hit = openHit(pos) ?: run {
            note("No reachable, unobstructed face on the supply container; move closer or clear access.")
            return
        }
        if (handBusy) return
        val manager = mc.gameMode ?: return
        if (rotate) RotationManager.rotateImmediately(hit.location)
        val animation = player.mainHandItem.interactAnimation
        val result = manager.useItemOn(player, InteractionHand.MAIN_HAND, hit)
        openAttempts++
        cooldown = 10
        if (result is InteractionResult.Success && result.swingSource() == InteractionResult.SwingSource.PREDICTED) {
            player.swing(InteractionHand.MAIN_HAND, animation, false)
        }
    }

    private fun SafeClientEvent.canOpen(pos: BlockPos, facing: Direction): Boolean {
        val lid = pos.relative(facing)
        return world.getBlockState(lid).getCollisionShape(world, lid).isEmpty
    }

    private fun SafeClientEvent.openHit(
        pos: BlockPos, state: BlockState = world.getBlockState(pos), virtual: Boolean = false
    ): BlockHitResult? = Direction.entries.mapNotNull { interactionHit(pos, it, state, virtual) }
        .minByOrNull { player.eyePosition.distanceToSqr(it.location) }

    private fun SafeClientEvent.interactionHit(
        pos: BlockPos, side: Direction, state: BlockState, virtual: Boolean = false
    ): BlockHitResult? {
        val eye = player.eyePosition
        // Leave room for small player movements and server/client position differences.
        val reach = (minOf(range, player.blockInteractionRange()) - 0.15).coerceAtLeast(0.0)
        val shape = state.getShape(world, pos)
        var best: BlockHitResult? = null
        var bestDistance = Double.POSITIVE_INFINITY
        for (local in shape.toAabbs()) {
            val box = local.move(pos)
            fun inside(value: Double, min: Double, max: Double): Double {
                val inset = minOf(0.05, (max - min) / 4.0)
                return value.coerceIn(min + inset, max - inset)
            }
            val nearest = Vec3(inside(eye.x, box.minX, box.maxX),
                inside(eye.y, box.minY, box.maxY), inside(eye.z, box.minZ, box.maxZ))
            for (sample in listOf(nearest, box.center)) {
                val point = when (side) {
                    Direction.WEST -> Vec3(box.minX, sample.y, sample.z)
                    Direction.EAST -> Vec3(box.maxX, sample.y, sample.z)
                    Direction.DOWN -> Vec3(sample.x, box.minY, sample.z)
                    Direction.UP -> Vec3(sample.x, box.maxY, sample.z)
                    Direction.NORTH -> Vec3(sample.x, sample.y, box.minZ)
                    Direction.SOUTH -> Vec3(sample.x, sample.y, box.maxZ)
                }
                val end = point.subtract(Vec3.atLowerCornerOf(side.step).scale(0.001))
                val hit = shape.clip(eye, end, pos) ?: continue
                val distance = eye.distanceToSqr(hit.location)
                if (hit.direction != side || hit.isInside || distance > reach * reach || distance >= bestDistance) continue
                val trace = world.clip(ClipContext(eye, end, ClipContext.Block.OUTLINE,
                    ClipContext.Fluid.NONE, player))
                val clear = if (virtual) trace.type == HitResult.Type.MISS || trace.blockPos == pos
                    else trace.type == HitResult.Type.BLOCK && trace.blockPos == pos && trace.direction == side
                if (!clear) continue
                best = hit
                bestDistance = distance
            }
        }
        return best
    }

    internal fun needsArmor(equipment: EquipmentSlot): Boolean = runSafe {
        val stack = player.getItemBySlot(equipment)
        if (equipment == EquipmentSlot.CHEST && stack.item == Items.ELYTRA && ElytraFly.isEnabled) {
            return@runSafe false
        }
        stack.isEmpty || isLowArmorDurability(stack)
    } ?: false

    fun saveTemplate(name: String) {
        val currentPlayer = mc.player
        check(currentPlayer != null && mc.level != null && mc.gameMode != null) {
            "Join a world before saving an inventory template."
        }
        InventoryTemplate.save(currentPlayer.registryAccess(), currentPlayer.inventory.nonEquipmentItems, name)
        templateName = name
        note("Saved inventory template: $name")
    }

    internal object SupplyInventory {
        fun indexToId(index: Int): Int = runSafe {
            player.containerMenu.findSlot(player.inventory, index).orElse(-1)
        } ?: -1

        fun clickSlot(syncId: Int, slot: Int, button: Int, action: ContainerInput,
                      owner: LocalPlayer): Boolean {
            val manager = mc.gameMode ?: return false
            if (mc.player !== owner || owner.containerMenu.containerId != syncId ||
                slot !in owner.containerMenu.slots.indices || handBusy) return false
            manager.handleContainerInput(syncId, slot, button, action, owner)
            return true
        }

        fun takeBetweenSlots(source: Int, target: Int, amount: Int, owner: LocalPlayer): Boolean {
            val handler = owner.containerMenu
            if (source == target || amount <= 0 || !handler.carried.isEmpty) return false
            val from = handler.slots.getOrNull(source) ?: return false
            val to = handler.slots.getOrNull(target) ?: return false
            if (to.container !== owner.inventory || to.containerSlot !in 0..35 ||
                from.container === owner.inventory && from.containerSlot !in 0..35 ||
                from.item.isEmpty || !from.mayPickup(owner) || !to.mayPlace(from.item) ||
                !to.item.isEmpty && !ItemStack.isSameItemSameComponents(from.item, to.item)) return false
            val capacity = minOf(from.item.maxStackSize, to.getMaxStackSize(from.item)) - to.item.count
            val expected = to.item.count + amount
            val plan = InventoryTransferPlan.create(from.item.count, capacity, amount) ?: return false
            fun click(id: Int, button: Int = 0) = clickSlot(handler.containerId, id, button, ContainerInput.PICKUP, owner)
            if (!click(source, plan.pickupButton)) return false
            repeat(plan.singleClicks) {
                if (!click(if (plan.returnSingles) source else target, 1)) {
                    if (!handler.carried.isEmpty) click(source)
                    return false
                }
            }
            if (plan.bulkDeposit && !click(target)) {
                if (!handler.carried.isEmpty) click(source)
                return false
            }
            if (!handler.carried.isEmpty && !click(source)) return false
            return owner.containerMenu === handler && handler.carried.isEmpty && to.item.count == expected
        }
    }

    private fun fail(reason: String) {
        note(reason)
        disable()
    }

    private fun note(reason: String) {
        if (lastReason == reason) return
        lastReason = reason
        ChatUtil.sendMessage("AutoSupply: $reason")
    }
}

/** Thresholds are per item across slots. Without a template, only fillable inventory stacks are targets. */
internal fun <T> lowSupplySlots(
    targets: List<T>, owned: List<T>, useMaxCount: Boolean,
    count: (T) -> Int, maxCount: (T) -> Int, same: (T, T) -> Boolean,
    isShulker: (T) -> Boolean, threshold: Int
): Set<Int> {
    val groups = mutableListOf<MutableList<Int>>()
    for ((index, wanted) in targets.withIndex()) {
        if (count(wanted) <= 0 || isShulker(wanted) || useMaxCount && maxCount(wanted) <= 1) continue
        val group = groups.firstOrNull { same(targets[it.first()], wanted) && same(wanted, targets[it.first()]) }
        if (group == null) groups.add(mutableListOf(index)) else group.add(index)
    }
    val remaining = IntArray(owned.size) { count(owned[it]) }
    val low = mutableSetOf<Int>()
    // Reserve exact variants before legacy type-only slots, so one item cannot satisfy both.
    val ordered = if (useMaxCount) groups else groups.sortedBy { g -> groups.count { same(targets[it.first()], targets[g.first()]) } }
    for (group in ordered) {
        val wanted = targets[group.first()]
        val desired = group.sumOf { if (useMaxCount) maxCount(targets[it]) else count(targets[it]) }
        var total = 0
        for (i in owned.indices) {
            if (remaining[i] == 0 || !same(owned[i], wanted)) continue
            val used = minOf(remaining[i], desired - total)
            total += used
            remaining[i] -= used
            if (total == desired) break
        }
        if (total == 0 || total * 100 < desired * threshold) low.addAll(group)
    }
    return low
}

internal class AutoSupplyItems<T>(
    private val count: (T) -> Int, private val maxCount: (T) -> Int,
    private val same: (T, T) -> Boolean, private val canMerge: (T, T) -> Boolean,
    private val isShulker: (T) -> Boolean, private val contents: (T) -> Iterable<T>?
) {
    // Regear fills whole stacks; saved counts only apply to ordinary inventory maintenance.
    fun needsSlot(current: T, wanted: T, willEmptySlot: Boolean = false): Boolean =
        count(wanted) > 0 && !isShulker(wanted) &&
            (willEmptySlot || !isShulker(current) && (!same(current, wanted) || count(current) < maxCount(current)))

    fun canFill(current: T, wanted: T, stack: T, willEmptySlot: Boolean = false): Boolean =
        count(stack) > 0 && needsSlot(current, wanted, willEmptySlot) && same(stack, wanted) &&
            (willEmptySlot || !same(current, wanted) || canMerge(stack, current))

    fun shulkerContains(stack: T, needed: (T) -> Boolean): Boolean =
        count(stack) > 0 && isShulker(stack) && contents(stack)?.any { count(it) > 0 && needed(it) } == true
}

internal fun autoSupplyIsEnderChest(rows: Int, interactedEnderChest: Boolean?, titleMatches: Boolean): Boolean =
    rows == 3 && (interactedEnderChest ?: titleMatches)

/** Saved slots retain supply identity and shulker names, without durability or other cosmetics. */
private object InventoryTemplate {
    private val file = Path.of("Kura", "InventoryTemplate.json")
    private fun readTemplates(): JsonObject {
        if (Files.notExists(file)) return JsonObject()
        val json = JsonParser.parseString(Files.readString(file))
        return if (json.isJsonArray) JsonObject().apply { add("default", json) } else json.asJsonObject
    }
    private var templates = runCatching { readTemplates() }
    private val slots = mutableMapOf<String, List<ItemStack>?>()
    private var registry: RegistryAccess? = null

    // Only an absent template may fall back to a template-less run; corrupt data must not.
    fun isMissing(name: String) = templates.getOrNull()?.has(name) == false

    fun get(access: RegistryAccess, name: String): List<ItemStack>? {
        if (registry !== access) {
            slots.clear() // Potion and enchantment holders belong to the current world's registries.
            registry = access
        }
        if (name in slots) return slots[name]
        val entries = templates.getOrNull()?.get(name) ?: return null
        val saved = runCatching {
            val array = entries.asJsonArray
            require(array.size() == 36)
            val ops = access.createSerializationContext(NbtOps.INSTANCE)
            array.map { if (it.isJsonNull) ItemStack.EMPTY else
                normalize(ItemStack.CODEC.parse(ops, TagParser.parseCompoundFully(it.asString)).getOrThrow()) }
        }.getOrNull()
        slots[name] = saved
        return saved
    }

    fun save(access: RegistryAccess, inventory: List<ItemStack>, name: String) {
        require(name.isNotBlank() && inventory.size == 36) { "Expected a name and 36 inventory slots." }
        val updated = readTemplates()
        val ops = access.createSerializationContext(NbtOps.INSTANCE)
        val entries = JsonArray(36)
        for (stack in inventory) {
            entries.add(if (stack.isEmpty) null else
                ItemStack.CODEC.encodeStart(ops, normalize(stack)).getOrThrow().toString())
        }
        updated.add(name, entries)
        Files.createDirectories(file.parent)
        val tmp = Files.createTempFile(file.parent, "InventoryTemplate-", ".tmp")
        try {
            Files.writeString(tmp, updated.toString())
            Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(tmp)
        }
        templates = Result.success(updated)
        slots.clear()
    }

    internal fun normalize(stack: ItemStack): ItemStack {
        if (stack.isEmpty) return ItemStack.EMPTY
        return ItemStack(stack.item, stack.count).apply {
            if ((stack.item as? BlockItem)?.block is ShulkerBoxBlock) {
                stack.get(DataComponents.CUSTOM_NAME)?.let { set(DataComponents.CUSTOM_NAME, it.copy()) }
                stack.get(DataComponents.ITEM_NAME)?.let { set(DataComponents.ITEM_NAME, it.copy()) }
            }
            stack.get(DataComponents.POTION_CONTENTS)?.let {
                set(DataComponents.POTION_CONTENTS, PotionContents(it.potion(), Optional.empty(), it.customEffects(), it.customName()))
            }
            stack.get(DataComponents.ENCHANTMENTS)?.let { set(DataComponents.ENCHANTMENTS, it) }
            stack.get(DataComponents.STORED_ENCHANTMENTS)?.let { set(DataComponents.STORED_ENCHANTMENTS, it) }
        }
    }

    /** Old templates without saved names or enchantments keep their type-only matching. */
    fun same(actual: ItemStack, wanted: ItemStack): Boolean =
        !actual.isEmpty && !wanted.isEmpty && actual.item == wanted.item &&
            ((wanted.item as? BlockItem)?.block !is ShulkerBoxBlock ||
                (wanted.get(DataComponents.CUSTOM_NAME) == null && wanted.get(DataComponents.ITEM_NAME) == null) ||
                actual.hoverName == wanted.hoverName) &&
            samePotion(actual.get(DataComponents.POTION_CONTENTS), wanted.get(DataComponents.POTION_CONTENTS)) &&
            (enchantments(wanted, false).isEmpty() || enchantments(actual, false) == enchantments(wanted, false)) &&
            (enchantments(wanted, true).isEmpty() || enchantments(actual, true) == enchantments(wanted, true))

    private fun samePotion(a: PotionContents?, b: PotionContents?): Boolean =
        a === b || a != null && b != null && a.potion() == b.potion() && a.customEffects() == b.customEffects()

    private fun enchantments(stack: ItemStack, stored: Boolean) =
        stack.getOrDefault(if (stored) DataComponents.STORED_ENCHANTMENTS else DataComponents.ENCHANTMENTS,
            ItemEnchantments.EMPTY).entrySet()


}

/** One deterministic layout operation; null amount means exchange whole slots. */
internal object InventoryLayoutPlanner {
    /** Keep requested item types and explicitly reserved equipment, regardless of components. */
    fun <T> dropCandidates(
        current: List<T>, desired: List<T>, count: (T) -> Int,
        same: (T, T) -> Boolean, protected: Set<Int> = emptySet()
    ): Set<Int> = current.indices.filterTo(linkedSetOf()) { index ->
        index !in protected && count(current[index]) > 0 && desired.none { same(it, current[index]) }
    }

    /** Clear only occupied destinations for items that are missing and available in the container. */
    fun <T> blockedSupplySlots(
        current: List<T>, desired: List<T>, count: (T) -> Int,
        same: (T, T) -> Boolean, suppliedExternally: (Int) -> Boolean
    ): Set<Int> {
        require(current.size == desired.size && current.size <= 36)
        return current.indices.filterTo(linkedSetOf()) { index ->
            val wanted = desired[index]
            count(wanted) > 0 && count(current[index]) > 0 && !same(current[index], wanted) &&
                desired.filter { same(it, wanted) }.sumOf(count) >
                current.filter { same(it, wanted) }.sumOf(count) && suppliedExternally(index)
        }
    }

    /** Slots in [targets] currently occupied by a non-matching item that the open shulker can fill. */
    fun <T> shulkerBlockedSlots(
        current: List<T>, desired: List<T>, targets: Iterable<Int>,
        count: (T) -> Int, sameStack: (T, T) -> Boolean, suppliedExternally: (Int) -> Boolean
    ): Set<Int> {
        val blocked = linkedSetOf<Int>()
        for (index in targets) {
            if (index !in current.indices || index !in desired.indices) continue
            val wanted = desired[index]
            val stack = current[index]
            if (count(wanted) > 0 && count(stack) > 0 && !sameStack(stack, wanted) && suppliedExternally(index)) {
                blocked.add(index)
            }
        }
        return blocked
    }

    /**
     * Pick the next junk slot to drop:
     * 1. Priority slots (e.g. slots blocking needed supplies) first: hotbar (0..8) ascending, then main (35..9) descending.
     * 2. Remaining droppable junk (unless [onlyPriority]): main inventory (35..9) descending first to free storage slots,
     *    then hotbar (8..0) descending.
     */
    fun <T> nextDropSlot(
        current: List<T>,
        desired: List<T>,
        count: (T) -> Int,
        sameItem: (T, T) -> Boolean,
        protected: Set<Int> = emptySet(),
        prioritySlots: Set<Int> = emptySet(),
        onlyPriority: Boolean = false
    ): Int? {
        val droppable = dropCandidates(current, desired, count, sameItem, protected)
        if (droppable.isEmpty()) return null
        val priority = droppable.filter { it in prioritySlots }
        if (priority.isNotEmpty()) {
            return priority.filter { it < 9 }.minOrNull() ?: priority.maxOrNull()
        }
        if (onlyPriority) return null
        return droppable.filter { it >= 9 }.maxOrNull() ?: droppable.maxOrNull()
    }

    fun <T> supplyAmount(
        current: List<T>, desired: List<T>, target: Int,
        count: (T) -> Int, same: (T, T) -> Boolean
    ): Int {
        val wanted = desired[target]
        val stack = current[target]
        if (count(wanted) <= 0 || count(stack) > 0 && !same(stack, wanted)) return 0
        val missing = desired.filter { same(it, wanted) }.sumOf(count) -
            current.filter { same(it, wanted) }.sumOf(count)
        return minOf(count(wanted) - count(stack), missing).coerceAtLeast(0)
    }

    data class Move(val source: Int, val target: Int, val amount: Int? = null)

    fun <T> next(
        current: List<T>, desired: List<T>, count: (T) -> Int,
        same: (T, T) -> Boolean, canMerge: (T, T) -> Boolean,
        suppliedExternally: (Int) -> Boolean = { false },
        targets: IntRange = desired.indices
    ): Move? {
        require(current.size == desired.size && current.size <= 36)
        require(targets.all { it in desired.indices })
        fun available(source: Int, target: Int): Int = (count(current[source]) -
            if (same(current[source], desired[source]) && !(target < 9 && source >= 9))
                count(desired[source]) else 0).coerceAtLeast(0)
        for (target in targets) {
            val wanted = desired[target]
            if (count(wanted) == 0) continue
            val stack = current[target]
            if (count(stack) > 0 && !same(stack, wanted)) {
                val source = current.indices.firstOrNull {
                    it != target && same(current[it], wanted) && !same(current[it], desired[it])
                }
                if (source != null) return Move(source, target)
                val hasSupply = suppliedExternally(target) || current.indices.any {
                    it != target && same(current[it], wanted) && available(it, target) > 0
                }
                if (!hasSupply) continue
                // Return a wanted obstruction to its own empty slot first. Otherwise use
                // an unused template slot so missing supplies cannot cause a shuffle loop.
                val buffer = current.indices.firstOrNull {
                    it != target && count(current[it]) == 0 && same(stack, desired[it])
                } ?: current.indices.firstOrNull {
                    it != target && (target < 9 || it >= 9) && count(desired[it]) == 0 && count(current[it]) == 0
                } ?: continue
                return Move(target, buffer)
            }
            val missing = count(wanted) - count(stack)
            if (missing <= 0) continue
            val source = current.indices.reversed().firstOrNull {
                it != target && same(current[it], wanted) && available(it, target) > 0 &&
                    (count(stack) == 0 || canMerge(current[it], stack))
            } ?: continue
            return Move(source, target, minOf(missing, available(source, target)))
        }
        return null
    }
}

/** Exact-count PICKUP plan; the caller returns any remaining cursor stack. */
private data class InventoryTransferPlan(
    val pickupButton: Int,
    val singleClicks: Int,
    val returnSingles: Boolean,
    val bulkDeposit: Boolean
) {
    companion object {
        fun create(sourceCount: Int, capacity: Int, amount: Int): InventoryTransferPlan? {
            if (amount <= 0 || amount > sourceCount || amount > capacity) return null
            if (amount == sourceCount) return InventoryTransferPlan(0, 0, false, true)
            if (amount == (sourceCount + 1) / 2) return InventoryTransferPlan(1, 0, false, true)
            val candidates = mutableListOf<Pair<Int, InventoryTransferPlan>>()
            for (button in 0..1) {
                val picked = if (button == 0) sourceCount else (sourceCount + 1) / 2
                if (picked < amount) continue
                if (minOf(picked, capacity) == amount) {
                    candidates += (2 + if (picked > amount) 1 else 0) to
                        InventoryTransferPlan(button, 0, false, true)
                }
                candidates += (1 + amount + if (picked > amount) 1 else 0) to
                    InventoryTransferPlan(button, amount, false, false)
                candidates += (2 + picked - amount) to
                    InventoryTransferPlan(button, picked - amount, true, true)
            }
            return candidates.minBy { it.first }.second
        }
    }
}

/**
 * Prevents infinite drop-pickup loops when passively dropping junk while standing still
 * (e.g. inside a 1x1 hole or against a wall).
 *
 * When the last stack of an item key is dropped at (x, y, z, nowMs), that key is placed
 * in cooldown if the player stays within [moveThresholdSq] until [cooldownMs] elapses.
 * Draining multiple existing stacks of the same item is never blocked because the record
 * is only armed once no stacks of that item remain in inventory.
 */
internal class PassiveDropGuard<K>(
    private val cooldownMs: Long = 10_000L,
    private val moveThresholdSq: Double = 4.0
) {
    private data class DropRecord(val x: Double, val y: Double, val z: Double, val timeMs: Long)
    private val records = mutableMapOf<K, DropRecord>()

    fun isBlocked(key: K, x: Double, y: Double, z: Double, nowMs: Long): Boolean {
        val record = records[key] ?: return false
        if (nowMs - record.timeMs >= cooldownMs) {
            records.remove(key)
            return false
        }
        val dx = x - record.x
        val dy = y - record.y
        val dz = z - record.z
        if (dx * dx + dy * dy + dz * dz >= moveThresholdSq) {
            records.remove(key)
            return false
        }
        return true
    }

    fun onDropped(key: K, remainingCount: Int, x: Double, y: Double, z: Double, nowMs: Long) {
        if (remainingCount <= 0) {
            records[key] = DropRecord(x, y, z, nowMs)
        }
    }

    fun clear() {
        records.clear()
    }
}
