package dev.dyzjct.kura.module.modules.combat

import dev.dyzjct.kura.util.inventory.armorSlot
import dev.dyzjct.kura.util.math.toVec3dCenter
import dev.dyzjct.kura.event.eventbus.listener
import dev.dyzjct.kura.event.events.ConnectionEvent
import dev.dyzjct.kura.event.events.PacketEvents
import dev.dyzjct.kura.event.events.TickEvent
import dev.dyzjct.kura.event.events.input.BindEvent
import dev.dyzjct.kura.event.events.render.Render2DEvent
import dev.dyzjct.kura.manager.RotationManager
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.module.modules.player.AutoSupply
import dev.dyzjct.kura.module.modules.player.AutoSupply.SupplyInventory
import dev.dyzjct.kura.module.modules.player.PacketMine
import dev.dyzjct.kura.module.modules.player.hasHigherArmorDurability
import dev.dyzjct.kura.module.modules.player.isLowArmorDurability
import dev.dyzjct.kura.util.concurrent.runSafe
import dev.dyzjct.kura.util.extension.sendSequencedPacket
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.ShulkerBoxBlock
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.ShulkerBoxScreen
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.ShulkerBoxMenu
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.world.InteractionHand
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.core.BlockPos
import net.minecraft.world.level.ChunkPos
import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil

/**
 * Amai AntiRegear core: cache nearby shulkers from block/chunk updates, open the
 * nearest one, and empty its slots into the saved kit or onto the ground.
 * The container preview and hidden-screen presentation stay in Kura's renderer.
 */
object AntiRegear : Module("AntiRegear", category = Category.COMBAT,
    description = "Empty nearby enemy shulkers and take supplies using the saved kit.") {
    private const val MAIN_INVENTORY_SIZE = 36
    private const val CONTAINER_WIDTH = 9
    private const val SAFE_GRACE_PERIOD_MS = 2000L
    private const val OPEN_RESPONSE_TIMEOUT_MS = 250L
    private const val FAILED_OPEN_RETRY_DELAY_MS = 700L
    private const val MAX_ACTIONS_PER_PASS = 8
    private const val CACHE_RESCAN_MS = 1000L

    private val player get() = mc.player!!
    private val world get() = mc.level!!
    private fun fullNullCheck() = mc.player == null || mc.level == null || mc.gameMode == null
    private val handBusy get() = PacketMine.isEnabled && PacketMine.doubleBreak && PacketMine.onDoubleBreak
    private val range by dsetting("Range", 4.0, 1.0, 8.0)
    private val rotate by bsetting("Rotate", true)
    private val drop by bsetting("Drop", true)
    private val takeKit by bsetting("TakeKit", true).isTrue { drop }
    private val dropFeet by bsetting("DropFeet", false).isTrue { drop }
    private val noUi by bsetting("NoUI", false).isTrue { drop }
    private val ui by bsetting("UI", true)
    private val uiDelay by isetting("UIDelay", 700, 0, 2000).isTrue { ui }

    private val safe = ConcurrentHashMap<BlockPos, Long>()
    private val openedBoxes = ConcurrentHashMap.newKeySet<BlockPos>()
    private val failedOpens = HashMap<BlockPos, FailedOpen>()
    private val nearbyBoxes = HashSet<BlockPos>()
    private var cacheCenter: BlockPos? = null
    private var cacheRadius = 0.0
    private var cacheTime = 0L
    private var sessionWorld: ClientLevel? = null
    private var safeWorld = WeakReference<ClientLevel?>(null)
    private var targetBox: BlockPos? = null
    private var targetHandler: ShulkerBoxMenu? = null
    private var contentsReady = false
    private var processing = false
    private var sendingOpen = false
    private var closingScreen = false
    private var openTime = 0L
    private var hideShulkerUI = false

    // Rendering state owned by Kura; the core above only supplies the contents.
    private var preview = emptyList<ItemStack>()
    private var previewTitle = ""
    private var previewUntil = 0L

    private data class FailedOpen(val attempts: Int, val retryAt: Long)
    private enum class Pass { DONE, MORE, BLOCKED }

    override fun onEnable() {
        resetState(safeWorld.get() !== mc.level)
        sessionWorld = mc.level
    }

    override fun onDisable() {
        if (mc.player != null && targetHandler != null && mc.player!!.containerMenu === targetHandler) {
            if (targetHandler!!.carried.isEmpty) closeOwnedScreen() else revealOwnedScreen()
        }
        resetState(false)
    }

    init {
        listener<ConnectionEvent.Disconnect>(alwaysListening = true) {
            if (mc.isSameThread) resetState(true) else mc.execute { resetState(true) }
        }
        listener<PacketEvents.Send> { event ->
            if (!isEnabled || fullNullCheck() || sendingOpen || closingScreen) return@listener
            when (val packet = event.packet) {
                is ServerboundUseItemOnPacket -> {
                    val held = player.getItemInHand(packet.hand)
                    if (isShulker(held)) {
                        protectPlacement(BlockPlaceContext(player, packet.hand, held, packet.hitResult()))
                    }
                    // A manual interaction or another module owns the next open response.
                    if (targetHandler == null) clearTarget()
                }
                is ServerboundContainerClosePacket -> {
                    if (targetHandler != null && packet.containerId == targetHandler!!.containerId) clearTarget()
                }
            }
        }
        listener<Render2DEvent> { event ->
            val visible = ui && noUi && drop && mc.gui.screen() == null &&
                (ownsContainer() || System.currentTimeMillis() < previewUntil)
            if (visible) {
                val x = event.screenWidth / 2 - 90
                val y = event.screenHeight / 2 + 24
                event.drawContext.text(mc.font, previewTitle, x, y - 12, -1, true)
                preview.forEachIndexed { index, stack ->
                    val sx = x + index % 9 * 20
                    val sy = y + index / 9 * 20
                    event.drawContext.item(stack, sx, sy)
                    event.drawContext.itemDecorations(mc.font, stack, sx, sy)
                }
            }
        }
        listener<BindEvent> { event ->
            if (event.pressed && event.key == InputConstants.KEY_ESCAPE && ownsContainer() && mc.gui.screen() == null) disable()
        }
        listener<TickEvent.Pre> { update() }
    }

    /** Also called before local placement consumes the final shulker in a stack. */
    fun protectPlacement(hand: InteractionHand, hit: BlockHitResult) {
        if (!isEnabled || fullNullCheck()) return
        val stack = player.getItemInHand(hand)
        if (isShulker(stack)) protectPlacement(BlockPlaceContext(player, hand, stack, hit))
    }

    private fun protectPlacement(context: BlockPlaceContext) {
        if (isEnabled && isShulker(context.itemInHand) && context.canPlace()) addSafe(context.clickedPos)
    }

    internal fun addSafe(pos: BlockPos) {
        if (safeWorld.get() !== mc.level) {
            safe.clear()
            safeWorld = WeakReference(mc.level)
        }
        safe[pos.immutable()] = System.currentTimeMillis()
    }

    internal fun pauseForSupply() {
        if (fullNullCheck() || targetBox == null) return
        abandonTarget()
    }

    fun ownsContainer(): Boolean = targetBox != null && targetHandler != null &&
        mc.player?.containerMenu === targetHandler

    /** Called after vanilla applies a screen-handler packet on the client thread. */
    fun onContainerSync(packet: Packet<*>) {
        if (!isEnabled || fullNullCheck()) return
        ensureWorld()
        if (packet is ClientboundOpenScreenPacket) {
            if (targetBox == null) return
            val handler = player.containerMenu
            if (openTime == 0L || targetHandler != null || handler !is ShulkerBoxMenu || handler.containerId != packet.containerId) {
                clearTarget()
                return
            }
            targetHandler = handler
            contentsReady = false
            openTime = System.currentTimeMillis() // Content gets its own response window.
            return
        }
        val handler = targetHandler ?: return
        if (!ownsCurrentHandler()) return
        if (packet is ClientboundContainerSetContentPacket && packet.containerId == handler.containerId) {
            contentsReady = true // Process once on the next tick, after all slot updates.
        }
    }

    /** Called from ClientPacketListener after a block update is applied. */
    fun onBlockUpdate(packet: ClientboundBlockUpdatePacket) {
        if (!isEnabled || fullNullCheck()) return
        ensureWorld()
        updateCachedPosition(packet.pos, packet.blockState)
    }

    /** Called from ClientPacketListener after a section/bundle delta is applied. */
    fun onChunkDeltaUpdate(packet: ClientboundSectionBlocksUpdatePacket) {
        if (!isEnabled || fullNullCheck()) return
        ensureWorld()
        packet.runUpdates(::updateCachedPosition)
    }

    /** Called from ClientPacketListener after a chunk is unloaded. */
    fun onUnloadChunk(packet: ClientboundForgetLevelChunkPacket) {
        if (!isEnabled || fullNullCheck()) return
        ensureWorld()
        val chunk = packet.pos
        nearbyBoxes.removeIf { isInChunk(it, chunk) }
        openedBoxes.removeIf { isInChunk(it, chunk) }
        failedOpens.keys.removeIf { isInChunk(it, chunk) }
        val box = targetBox
        if (box != null && isInChunk(box, chunk)) {
            abandonTarget()
        }
    }

    /** Called from ClientPacketListener after chunk data is applied. */
    fun onChunkData(packet: ClientboundLevelChunkWithLightPacket) {
        if (!isEnabled || fullNullCheck()) return
        val chunk = ChunkPos(packet.x(), packet.z())
        if (!isRelevantChunk(chunk)) return
        ensureWorld()
        cacheCenter = null // Multiple chunk packets need only one rebuild on the next tick.
    }

    private fun update() {
        if (fullNullCheck()) {
            if (sessionWorld != null) resetState(true)
            return
        }
        ensureWorld()
        if (AutoSupply.isSupplying()) {
            pauseForSupply()
            return
        }
        if (!player.isAlive || player.isSpectator || handBusy) return
        val box = targetBox
        if (box != null) {
            if (safe.containsKey(box)) {
                abandonTarget()
            } else if (ownsCurrentHandler()) {
                if (!drop) {
                    revealOwnedScreen()
                    return
                }
                val timeout = responseTimeout()
                if (!contentsReady && System.currentTimeMillis() - openTime >= timeout) {
                    closeOwnedScreen()
                    failCurrentOpen()
                    scanAndOpenShulker()
                    return
                }
                if (contentsReady) handleShulkerScreen()
                return
            } else if (targetHandler != null) {
                clearTarget()
            } else if (openTime == 0L) {
                if (world.getBlockState(box).block !is ShulkerBoxBlock ||
                    player.distanceToSqr(box.toVec3dCenter()) > range * range) clearTarget()
                else openShulker(box)
                return
            } else if (System.currentTimeMillis() - openTime < responseTimeout()) {
                return
            } else {
                failCurrentOpen()
            }
        }
        if (mc.gui.screen() != null || player.containerMenu !== player.inventoryMenu) return
        scanNearbyShulkers()
        scanAndOpenShulker()
    }

    private fun ensureWorld() {
        if (sessionWorld === mc.level) return
        // onEnable may run in a menu; retaining safe positions is only valid within one world.
        val protectedWorld = safeWorld.get()
        if (sessionWorld != null || (protectedWorld != null && protectedWorld !== mc.level)) resetState(true)
        sessionWorld = mc.level
    }

    private fun resetState(clearSafe: Boolean) {
        clearTarget()
        sessionWorld = null
        openedBoxes.clear()
        failedOpens.clear()
        nearbyBoxes.clear()
        cacheCenter = null
        cacheRadius = 0.0
        cacheTime = 0L
        preview = emptyList()
        previewTitle = ""
        previewUntil = 0L
        if (clearSafe) {
            safe.clear()
            safeWorld.clear()
        }
    }

    private fun clearTarget() {
        targetBox = null
        targetHandler = null
        openTime = 0L
        contentsReady = false
        hideShulkerUI = false
    }

    private fun responseTimeout(): Long {
        val latency = player.connection.getPlayerInfo(player.uuid)?.latency ?: 0
        return (latency * 2L + 150L).coerceIn(OPEN_RESPONSE_TIMEOUT_MS, 5000L)
    }

    private fun ownsCurrentHandler(): Boolean =
        targetBox != null && targetHandler != null && player.containerMenu === targetHandler

    private fun cleanupPositions() {
        val now = System.currentTimeMillis()
        safe.entries.removeIf { (pos, added) ->
            now - added >= SAFE_GRACE_PERIOD_MS && world.hasChunkAt(pos) && world.getBlockState(pos).block !is ShulkerBoxBlock
        }
        openedBoxes.removeIf { world.getBlockState(it).block !is ShulkerBoxBlock }
        failedOpens.keys.removeIf { world.getBlockState(it).block !is ShulkerBoxBlock }
    }

    private fun scanNearbyShulkers() {
        // One-block halo covers every player position within this block, including range boundaries.
        val radius = range + 1.0
        val radiusSquared = radius * radius
        val center = player.blockPosition()
        val now = System.currentTimeMillis()
        val fullScan = cacheCenter == null || radius != cacheRadius || now - cacheTime >= CACHE_RESCAN_MS
        if (!fullScan && center == cacheCenter) return
        if (now - cacheTime >= CACHE_RESCAN_MS) cleanupPositions()
        val previousCenter = cacheCenter
        val previousRadiusSquared = cacheRadius * cacheRadius
        if (fullScan) nearbyBoxes.clear()
        else nearbyBoxes.removeIf { center.distSqr(it) > radiusSquared }
        val extent = ceil(radius).toInt()
        for (pos in BlockPos.betweenClosed(center.offset(-extent, -extent, -extent), center.offset(extent, extent, extent))) {
            if (center.distSqr(pos) > radiusSquared) continue
            if (!fullScan && previousCenter != null && previousCenter.distSqr(pos) <= previousRadiusSquared) continue
            if (world.getBlockState(pos).block is ShulkerBoxBlock) nearbyBoxes.add(pos.immutable())
        }
        cacheCenter = center.immutable()
        cacheRadius = radius
        if (now - cacheTime >= CACHE_RESCAN_MS) cacheTime = now
    }

    private fun scanAndOpenShulker() {
        if (AutoSupply.isSupplying() || !player.isAlive || player.isSpectator || handBusy || targetBox != null || mc.gui.screen() != null ||
            player.containerMenu !== player.inventoryMenu) return
        val now = System.currentTimeMillis()
        val radius = range
        var best: BlockPos? = null
        var bestDistance = Double.MAX_VALUE
        for (pos in nearbyBoxes) {
            if (safe.containsKey(pos) || openedBoxes.contains(pos)) continue
            val failure = failedOpens[pos]
            if (failure != null && now < failure.retryAt) continue
            val distance = player.distanceToSqr(pos.toVec3dCenter())
            if (distance > radius * radius || distance >= bestDistance) continue
            val state = world.getBlockState(pos)
            if (state.block !is ShulkerBoxBlock || !canOpenShulker(pos, state)) continue
            best = pos
            bestDistance = distance
        }
        val box = best ?: return
        targetBox = box
        openShulker(box)
    }

    private fun canOpenShulker(pos: BlockPos, state: BlockState): Boolean {
        val openPos = pos.relative(state.getValue(ShulkerBoxBlock.FACING))
        return world.getBlockState(openPos).getCollisionShape(world, openPos).isEmpty
    }

    private fun failCurrentOpen() {
        val box = targetBox ?: return
        val previous = failedOpens[box]
        val attempts = if (previous == null) 1 else previous.attempts + 1
        val cooldown = if (attempts >= 3) 5000L else FAILED_OPEN_RETRY_DELAY_MS
        failedOpens[box] = FailedOpen(if (attempts >= 3) 0 else attempts, System.currentTimeMillis() + cooldown)
        clearTarget()
    }

    private fun handleShulkerScreen() {
        val box = targetBox ?: return
        val handler = targetHandler ?: return
        if (processing || !drop || !contentsReady || !ownsCurrentHandler() || AutoSupply.isSupplying() || handBusy) return
        if (safe.containsKey(box)) {
            abandonTarget()
            return
        }
        processOpenedContainer(handler)
    }

    private fun processOpenedContainer(handler: AbstractContainerMenu) {
        if (handBusy) return
        processing = true
        try {
            if (ui && hideShulkerUI) {
                preview = List(getContainerSlotCount(handler)) { handler.getSlot(it).item.copy() }
                previewUntil = System.currentTimeMillis() + uiDelay
            }
            val kit = if (takeKit) AutoSupply.supplyTemplate() else null
            val result = if (takeKit && kit == null && AutoSupply.templateRequired()) Pass.BLOCKED
                else processShulkerItems(handler, kit)
            if (!ownsCurrentHandler()) return
            when (result) {
                Pass.MORE -> return
                Pass.BLOCKED -> revealOwnedScreen() // Hand control back; never repeat a failed click each tick.
                Pass.DONE -> {
                    openedBoxes.add(targetBox!!)
                    failedOpens.remove(targetBox)
                    closeOwnedScreen()
                }
            }
            clearTarget()
        } finally {
            processing = false
        }
    }

    private fun closeOwnedScreen() {
        closingScreen = true
        try {
            player.closeContainer()
        } finally {
            closingScreen = false
        }
    }

    private fun revealOwnedScreen() {
        val hidden = hideShulkerUI
        hideShulkerUI = false
        val box = targetBox ?: return
        val handler = targetHandler ?: return
        if ((!hidden && !noUi) || mc.gui.screen() != null || !ownsCurrentHandler()) return
        val title = world.getBlockState(box).block.name
        mc.gui.setScreen(ShulkerBoxScreen(handler, player.inventory, title))
    }

    private fun processShulkerItems(handler: AbstractContainerMenu, kit: List<ItemStack>?): Pass {
        if (!handler.carried.isEmpty) return Pass.BLOCKED
        var actions = 0
        var rotated = false
        for (i in 0 until getContainerSlotCount(handler)) {
            val slot = handler.getSlot(i)
            while (slot.hasItem()) {
                if (actions++ >= MAX_ACTIONS_PER_PASS) return Pass.MORE
                if (!ownsCurrentHandler() || !slot.mayPickup(player)) return Pass.BLOCKED
                val source = slot.item
                val target = findTakeTargetSlot(source, kit)
                if (target >= 0) {
                    val current = player.inventory.getItem(target)
                    if (!current.isEmpty && !ItemStack.isSameItemSameComponents(source, current)) {
                        // Never swap a player's obstruction into the box that we are about to empty.
                        val spare = unreservedEmptySlot(kit) ?: return Pass.BLOCKED
                        if (!SupplyInventory.takeBetweenSlots(toContainerWindowSlot(handler, target),
                                toContainerWindowSlot(handler, spare), current.count, player)) return Pass.BLOCKED
                    }
                    val amount = minOf(source.count, source.maxStackSize - player.inventory.getItem(target).count)
                    if (!SupplyInventory.takeBetweenSlots(i, toContainerWindowSlot(handler, target), amount, player)) return Pass.BLOCKED
                } else {
                    if (dropFeet && !rotated) {
                        RotationManager.rotateImmediately(player.yRot, 90f)
                        rotated = true
                    }
                    if (!SupplyInventory.clickSlot(handler.containerId, i, 1, ContainerInput.THROW, player) || slot.hasItem()) return Pass.BLOCKED
                }
            }
        }
        return Pass.DONE
    }

    private fun findTakeTargetSlot(source: ItemStack, kit: List<ItemStack>?): Int {
        var blocked = -1
        if (kit != null) for ((index, wanted) in kit.withIndex()) {
            if (!kitEqual(source, wanted)) continue
            val current = player.inventory.getItem(index)
            if (current.isEmpty || ItemStack.isSameItemSameComponents(current, source) && current.count < current.maxStackSize) return index
            if (blocked == -1 && !kitEqual(current, wanted)) blocked = index
        }
        if (blocked >= 0 || !takeKit) return blocked
        val equipment = source.armorSlot ?: return -1
        val equipped = player.getItemBySlot(equipment)
        if (!AutoSupply.needsArmor(equipment) || !hasHigherArmorDurability(source, equipped)) return -1
        if (player.inventory.nonEquipmentItems.any { it.armorSlot == equipment &&
                !isLowArmorDurability(it) && hasHigherArmorDurability(it, equipped) }) return -1
        return unreservedEmptySlot(kit) ?: -1
    }

    private fun unreservedEmptySlot(kit: List<ItemStack>?): Int? {
        fun free(index: Int) = player.inventory.getItem(index).isEmpty && kit?.get(index)?.isEmpty != false
        return (9 until MAIN_INVENTORY_SIZE).firstOrNull(::free) ?: (0 until CONTAINER_WIDTH).firstOrNull(::free)
    }

    private fun isShulker(stack: ItemStack): Boolean =
        !stack.isEmpty && (stack.item as? BlockItem)?.block is ShulkerBoxBlock

    private fun getContainerSlotCount(handler: AbstractContainerMenu): Int = (handler.slots.size - MAIN_INVENTORY_SIZE).coerceAtLeast(0)

    private fun toContainerWindowSlot(handler: AbstractContainerMenu, inventorySlot: Int): Int =
        getContainerSlotCount(handler) + if (inventorySlot < CONTAINER_WIDTH) 27 + inventorySlot else inventorySlot - CONTAINER_WIDTH

    private fun openShulker(pos: BlockPos) {
        if (AutoSupply.isSupplying() || handBusy || player.isShiftKeyDown || player.input.keyPresses.shift() ||
            mc.options.keyShift.isDown || mc.gui.screen() != null ||
            player.containerMenu !== player.inventoryMenu) return
        val side = getClickSide(pos)
        val hit = pos.toVec3dCenter().add(Vec3.atLowerCornerOf(side.step).scale(0.5))
        val reach = minOf(range, player.blockInteractionRange())
        if (player.eyePosition.distanceToSqr(hit) > reach * reach) {
            failCurrentOpen()
            return
        }
        if (rotate) RotationManager.rotateImmediately(hit)
        sendingOpen = true
        val sent = try {
            runSafe {
                sendSequencedPacket(world) { sequence ->
                    ServerboundUseItemOnPacket(InteractionHand.MAIN_HAND, BlockHitResult(hit, side, pos, false), sequence)
                }
                true
            } == true
        } finally {
            sendingOpen = false
        }
        if (!sent) {
            clearTarget()
            return
        }
        openTime = System.currentTimeMillis()
        hideShulkerUI = drop && noUi
        player.swing(InteractionHand.MAIN_HAND, player.mainHandItem.interactAnimation, false)
    }

    private fun getClickSide(pos: BlockPos): Direction {
        var bestSide: Direction? = null
        var bestDistance = Double.MAX_VALUE
        val center = pos.toVec3dCenter()
        val eyes = player.eyePosition
        for (side in Direction.entries) {
            if (!canSeeFace(pos, side)) continue
            val distance = eyes.distanceToSqr(center.add(Vec3.atLowerCornerOf(side.step).scale(0.5)))
            if (distance < bestDistance) {
                bestSide = side
                bestDistance = distance
            }
        }
        return bestSide ?: world.getBlockState(pos).getValue(ShulkerBoxBlock.FACING).opposite
    }

    private fun canSeeFace(target: BlockPos, face: Direction): Boolean {
        if (shouldIgnoreFaceCheck(target)) return true
        val eyes = player.eyePosition
        val centered = target.toVec3dCenter()
        val offset = Vec3.atLowerCornerOf(face.step).scale(0.5)
        val point = centered.add(offset)
        return when (face) {
            Direction.NORTH -> eyes.z < point.z
            Direction.EAST -> eyes.x > point.x
            Direction.SOUTH -> eyes.z > point.z
            Direction.WEST -> eyes.x < point.x
            Direction.UP -> eyes.y + 0.5 > point.y
            Direction.DOWN -> eyes.y < point.y
        }
    }

    private fun shouldIgnoreFaceCheck(target: BlockPos): Boolean {
        val shape = world.getBlockState(target).getCollisionShape(world, target)
        if (shape.isEmpty) return false
        val box = shape.bounds().move(target)
        return box.contains(player.eyePosition)
    }

    private fun updateCachedPosition(pos: BlockPos, state: BlockState) {
        if (pos == targetBox && state.block !is ShulkerBoxBlock) abandonTarget()
        val center = cacheCenter ?: return
        if (center.distSqr(pos) > cacheRadius * cacheRadius) return
        if (state.block is ShulkerBoxBlock) {
            nearbyBoxes.add(pos.immutable())
        } else {
            nearbyBoxes.remove(pos)
            openedBoxes.remove(pos)
            failedOpens.remove(pos)
        }
    }

    private fun isInChunk(pos: BlockPos, chunk: ChunkPos): Boolean =
        (pos.x shr 4) == chunk.x && (pos.z shr 4) == chunk.z

    private fun abandonTarget() {
        if (ownsCurrentHandler()) {
            if (targetHandler!!.carried.isEmpty) closeOwnedScreen() else revealOwnedScreen()
        }
        clearTarget()
    }

    private fun isRelevantChunk(chunk: ChunkPos): Boolean {
        val radius = range + 1.0
        val center = player.blockPosition()
        val dx = maxOf(chunk.minBlockX - center.x, center.x - chunk.maxBlockX, 0)
        val dz = maxOf(chunk.minBlockZ - center.z, center.z - chunk.maxBlockZ, 0)
        return dx.toDouble() * dx + dz.toDouble() * dz <= radius * radius
    }

    /** Amai kit matching: pistons share a slot and every shulker box is interchangeable. */
    private fun kitEqual(a: ItemStack, b: ItemStack): Boolean {
        if (a.isEmpty && b.isEmpty) return true
        if (a.isEmpty || b.isEmpty) return false
        if (isShulker(a) && isShulker(b)) return true
        if (isPiston(a) && isPiston(b)) return true
        return AutoSupply.sameStack(a, b)
    }

    private fun isPiston(stack: ItemStack): Boolean =
        !stack.isEmpty && (stack.item === Items.PISTON || stack.item === Items.STICKY_PISTON)

    /** Called before setScreen; hides the server-delivered container while the core works. */
    fun onContainerScreen(screen: Screen?): Boolean {
        if (!isEnabled || targetBox == null || fullNullCheck()) return false
        if (openTime == 0L || screen !is ShulkerBoxScreen) return false
        if (targetHandler != null && targetHandler !== screen.menu) return false
        previewTitle = screen.title.string
        return hideShulkerUI && drop && noUi
    }
}
