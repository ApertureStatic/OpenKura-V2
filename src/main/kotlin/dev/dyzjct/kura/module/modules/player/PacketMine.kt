package dev.dyzjct.kura.module.modules.player

import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.event.eventbus.listener
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.event.events.ConnectionEvent
import dev.dyzjct.kura.event.events.PacketEvents
import dev.dyzjct.kura.event.events.TickEvent
import dev.dyzjct.kura.event.events.WorldEvent
import dev.dyzjct.kura.event.events.block.BlockEvent
import dev.dyzjct.kura.manager.CombatManager
import dev.dyzjct.kura.manager.HotbarManager.doSwap
import dev.dyzjct.kura.manager.HotbarManager.inventorySwap
import dev.dyzjct.kura.manager.HotbarManager.withSlot
import dev.dyzjct.kura.manager.RotationManager.addRotations
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.module.modules.client.CombatSystem
import dev.dyzjct.kura.module.modules.combat.ManualCev
import dev.dyzjct.kura.module.modules.player.PacketMine.PacketType.Start
import dev.dyzjct.kura.module.modules.player.PacketMine.PacketType.Stop
import dev.dyzjct.kura.util.animation.Easing
import dev.dyzjct.kura.util.color.ColorRGB
import dev.dyzjct.kura.util.color.ColorUtils.toRGB
import dev.dyzjct.kura.util.concurrent.runSafe
import dev.dyzjct.kura.util.extension.minePacket
import dev.dyzjct.kura.util.extension.sendSequencedPacket
import dev.dyzjct.kura.util.graphics.ESPRenderer
import dev.dyzjct.kura.util.inventory.HotbarSlot
import dev.dyzjct.kura.util.inventory.InvUtils.findBestItem
import dev.dyzjct.kura.util.inventory.isSword
import dev.dyzjct.kura.util.inventory.slot.currentHotbarSlot
import dev.dyzjct.kura.util.inventory.slot.firstItem
import dev.dyzjct.kura.util.inventory.slot.hotbarSlots
import dev.dyzjct.kura.util.inventory.slot.playerScreenHandlerSlots
import dev.dyzjct.kura.util.math.distanceSqToCenter
import dev.dyzjct.kura.util.math.scale
import dev.dyzjct.kura.util.time.TimerUtils
import dev.dyzjct.kura.util.world.*
import dev.dyzjct.kura.util.world.BlockUtil.calcBreakTime
import dev.dyzjct.kura.util.world.BlockUtil.canBreak
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket
import net.minecraft.world.InteractionHand
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.level.block.FireBlock
import net.minecraft.world.level.block.RedstoneTorchBlock
import net.minecraft.world.level.block.WebBlock
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

object PacketMine : Module(
    name = "PacketMine", description = "Better Mine.", category = Category.PLAYER
) {
    private var mode = msetting("Mode", PacketMode.Instant)
    private var mode0 = mode.value as PacketMode
    private var safeSpamFactor by isetting("SafeSpamFactor", 350, 1, 1000).enumIs(mode, PacketMode.Spam)
    private var spamDelay by isetting("SpamDelay", 0, 0, 200).enumIs(mode, PacketMode.Spam)
    val range by dsetting("Range", 5.5, 1.0, 8.0, 0.05)
    val wallRange by dsetting("WallRange", 5.5, 1.0, 8.0, 0.05)
    private val strictDirection by bsetting("StrictDirection", false)
    private val rangeMode = msetting("RangeMode", RangeMode.Closest)
    val switchMode = msetting("SwitchMode", CombatSystem.SwitchMode.Silent)
    val inventoryTool: Boolean get() = switchMode.value == CombatSystem.SwitchMode.Bypass
    var doubleBreak by bsetting("DoubleBreak", true)
    private var doubleStart by dsetting("Start", 0.9, 0.0, 2.0, 0.01).isTrue { doubleBreak }
    private var doubleTimeOut by dsetting("TimeOut", 1.2, 0.0, 2.0, 0.01).isTrue { doubleBreak }
    private val firstMainTimeOut by bsetting("FirstMainTimeOut", true).isTrue { doubleBreak && inventoryBypass }
    private var noGhostHand by bsetting("1.21", false)
    private var grimDisabler by bsetting("GrimDisabler", false)
    private var startDelay by isetting("StartDelay", 200, 0, 500)
    private var stopDelay by isetting("StopDelay", 300, 0, 500)
    private var bypassGround by bsetting("BypassGround", true)
    private var bypassTime by isetting("BypassTime", 400, 0, 2000).isTrue { bypassGround }
    private var switchReset by bsetting("SwitchReset", false)
    private var haste by bsetting("Haste", false)
    private val amplifier by isetting("Amplifier", 2, 1, 2).isTrue { haste }
    private var setGround by bsetting("SetGround", true)
    private var cancelAbort by bsetting("CancelAbortPacket", false)
    private var rotate = bsetting("Rotate", true)
    private var swing by bsetting("Swing", false)
    private var mainColor by csetting("MainColor", ColorRGB(255, 32, 32))
    private var doubleColor by csetting("DoubleColor", ColorRGB(200, 32, 32)).isTrue { doubleBreak }
    private val renderer = ESPRenderer().apply { aFilled = 35; aOutline = 233 }

    private var packetTimer = TimerUtils()
    private var spamTimer = TimerUtils()
    private var retryTimer = TimerUtils()
    private var startDelayTimer = TimerUtils()
    private var stopDelayTimer = TimerUtils()
    private val failedPositions = HashMap<BlockPos, Long>()
    private val inventoryBypass: Boolean get() = inventoryTool
    val noSwitch: Boolean get() = switchMode.value == CombatSystem.SwitchMode.None

    private var doubleIsFirstMain = false
    private var switchOwner: LocalPlayer? = null
    private var switchRestoreSlot = -1
    private var switchToolSlot = -1
    private var doubleOwner: LocalPlayer? = null
    private var doubleRestoreSlot: Int? = null
    private var doubleInventorySlot: Int? = null
    private var doubleHotbarSlot = 0
    private var lastSlot = -1
    private var startPacket = false
    private var packetSpamming = false
    private var fastSyncCheck = false
    private var forceRetry = false
    private var sendingDouble = false
    private var mainRetries = 0
    private var brokenOnce = false
    private var mainTargetStartMs = 0L
    private var pendingStop: Runnable? = null

    var blockData: BlockData? = null
    var doubleData: BlockData? = null
    var onDoubleBreak = false
    private var pistonPowerPos: BlockPos? = null
    private var savedBlockData: BlockData? = null

    private const val MAX_STUCK_RETRIES = 1
    private const val INSTANT_REMINE_RETRY_MS = 500L
    private const val STUCK_COOLDOWN_MS = 3000L

    internal fun isCoolingDown(pos: BlockPos): Boolean {
        val until = failedPositions[pos] ?: return false
        if (System.currentTimeMillis() >= until) {
            failedPositions.remove(pos)
            return false
        }
        return true
    }

    override fun onDisable() {
        runSafe {
            restoreDoubleHand()
            restoreSwitch()
        }
        clearDoubleHand()
        switchOwner = null
        doubleIsFirstMain = false
        pistonPowerPos = null
        savedBlockData = null
        blockData = null
        doubleData = null
        pendingStop = null
        startPacket = false
        fastSyncCheck = false
        packetSpamming = false
        forceRetry = false
        sendingDouble = false
        mainRetries = 0
        brokenOnce = false
        mainTargetStartMs = 0L
        failedPositions.clear()
        timerReset()
        renderer.clear()
    }

    override fun onEnable() {
        runSafe {
            restoreDoubleHand()
            restoreSwitch()
        }
        clearDoubleHand()
        switchOwner = null
        doubleIsFirstMain = false
        pistonPowerPos = null
        savedBlockData = null
        blockData = null
        doubleData = null
        pendingStop = null
        startPacket = false
        fastSyncCheck = false
        packetSpamming = false
        forceRetry = false
        sendingDouble = false
        mainRetries = 0
        brokenOnce = false
        mainTargetStartMs = 0L
        failedPositions.clear()
        timerReset()
        renderer.clear()
    }

    override fun getHudInfo(): String {
        return mode0.name
    }

    init {
        listener<ConnectionEvent.Disconnect> { onDisable() }
        listener<WorldEvent.Unload> { onDisable() }

        safeEventListener<TickEvent.Pre> {
            pendingStop?.let {
                it.run()
                pendingStop = null
            }
        }

        safeEventListener<PacketEvents.Send>(Int.MIN_VALUE) { event ->
            when (val packet = event.packet) {
                is ServerboundMovePlayerPacket -> {
                    val data = blockData
                    if (bypassGround
                        && !player.isFallFlying
                        && data != null
                        && !world.isEmptyBlock(data.blockPos)
                        && bypassTime > 0
                        && isInMineRange(data.blockPos, extra = 2.0)
                    ) {
                        val remaining = data.breakTime - bypassTime
                        if (remaining <= 0f || System.currentTimeMillis() - data.startTime >= remaining) {
                            packet.onGround = true
                        }
                    }
                }

                is ServerboundSetCarriedItemPacket -> {
                    if (packet.slot != lastSlot) {
                        lastSlot = packet.slot
                        if (switchReset) {
                            startPacket = false
                            blockData?.let {
                                it.startTime = System.currentTimeMillis()
                            }
                            timerReset()
                        }
                    }
                }

                is ServerboundPlayerActionPacket -> {
                    if (packet.action == Action.ABORT_DESTROY_BLOCK && cancelAbort) {
                        event.cancelled = true
                        return@safeEventListener
                    }
                    val currentPos = blockData?.blockPos ?: return@safeEventListener
                    if (packet.pos != currentPos) return@safeEventListener
                    if (packet.action == Action.START_DESTROY_BLOCK) {
                        if (grimDisabler && !sendingDouble) {
                            connection.send(
                                ServerboundPlayerActionPacket(Action.STOP_DESTROY_BLOCK, packet.pos, packet.direction)
                            )
                        }
                        startPacket = true
                    } else if (packet.action == Action.STOP_DESTROY_BLOCK) {
                        if (mode0 != PacketMode.Instant && mode0 != PacketMode.Spam) {
                            startPacket = false
                        }
                    }
                }
            }
        }

        safeEventListener<WorldEvent.ClientBlockUpdate> { event ->
            val broke = event.newState.isAir || event.newState.block is FireBlock
            if (!broke) return@safeEventListener
            if (event.pos == doubleData?.blockPos) {
                clearDoubleTarget()
                failedPositions.remove(event.pos)
            }
            if (event.pos == blockData?.blockPos) {
                mainRetries = 0
                forceRetry = false
                brokenOnce = true
                mainTargetStartMs = 0L
                failedPositions.remove(event.pos)
            }
        }

        safeEventListener<BlockEvent> { event ->
            validateDoubleData()
            val activeDouble = if (doubleBreak) doubleData?.takeUnless {
                world.isEmptyBlock(it.blockPos) || world.getBlockState(it.blockPos).block is FireBlock
            } else null
            if (eatingCheck() || onDoubleBreak || CombatManager.protectsFromMining(event.pos) || activeDouble?.blockPos == event.pos) return@safeEventListener
            if (!isInMineRange(event.pos)) return@safeEventListener
            if (pistonPowerPos != null && pistonPowerPos != event.pos) {
                pistonPowerPos = null
                savedBlockData = null
                blockData = null
            }
            if (!canBreak(event.pos, false)) {
                clearMainTarget(clearDoubleIfMatching = false)
                return@safeEventListener
            }
            val tool = toolFor(event.pos)
            if (world.getBlockState(event.pos).block is WebBlock && tool?.item?.item?.isSword != true) {
                clearMainTarget(clearDoubleIfMatching = false)
                return@safeEventListener
            }
            if (blockData?.blockPos == event.pos) {
                blockData?.facing = resolveMiningSide(event.pos, event.facing)
                return@safeEventListener
            }
            val resolvedFacing = resolveMiningSide(event.pos, event.facing)
            val breakTime = calcBreakTime(event.pos, inventoryBypass, noSwitch)
            if (!breakTime.isFinite() || breakTime < 0f) {
                clearMainTarget(clearDoubleIfMatching = false)
                return@safeEventListener
            }
            val now = System.currentTimeMillis()
            failedPositions.remove(event.pos)
            BlockData(
                event.pos, resolvedFacing, tool, now, breakTime
            ).apply {
                startPacket = false
                forceRetry = false
                mainRetries = 0
                brokenOnce = false
                mainTargetStartMs = now
                pendingStop = null
                blockData = this
                if (startDelayTimer.passed(startDelay)) {
                    if (doubleBreak) {
                        val activeDoubleNow = doubleData?.takeUnless {
                            world.isEmptyBlock(it.blockPos) || world.getBlockState(it.blockPos).block is FireBlock
                        }
                        if (activeDoubleNow == null) {
                            doubleData = BlockData(
                                blockPos, facing, mineTool, now, calcDoubleBreakTime(blockPos)
                            )
                            sendDoubleStartStop(this)
                        }
                    }
                    sendMinePacket(Start, this)
                    startDelayTimer.reset()
                }
                timerReset()
                packetSpamming = true
            }
        }

        onLoop {
            addhaste(haste)
            validateDoubleData()
            restoreSwitchIfIdle()
            val now = System.currentTimeMillis()
            if (failedPositions.isNotEmpty()) {
                failedPositions.entries.removeIf { now >= it.value }
            }
            blockData?.let { data ->
                if (!world.isEmptyBlock(data.blockPos)) {
                    if (mainTargetStartMs == 0L) mainTargetStartMs = now
                    packetSpamming = true
                    packetTimer.reset()
                    if (eatingCheck() || CombatManager.protectsFromMining(data.blockPos)) {
                        forceRetry = false
                        retryTimer.reset()
                    } else if (startPacket) {
                        val retryWindow = if (brokenOnce) {
                            INSTANT_REMINE_RETRY_MS
                        } else {
                            maxOf(data.breakTime * 1.35f, data.breakTime + 600f).toLong()
                        }
                        forceRetry = (now - data.startTime) >= data.breakTime && retryTimer.passed(retryWindow)
                    } else {
                        forceRetry = false
                    }
                } else {
                    brokenOnce = true
                    forceRetry = false
                    mainRetries = 0
                    mainTargetStartMs = 0L
                    retryTimer.reset()
                }
                if (packetTimer.passed(safeSpamFactor) && world.isEmptyBlock(data.blockPos)) {
                    packetSpamming = false
                }
                fastSyncCheck = if (!mode0.ignoreCheck) {
                    world.isEmptyBlock(data.blockPos)
                } else {
                    packetTimer.passed(data.breakTime)
                }
            }
        }

        onMotion {
            mode0 = (mode.value as PacketMode)
            validateDoubleData()
            autoSwitchDouble()
            if (ManualCev.isEnabled) {
                if (ManualCev.stage == ManualCev.CevStage.Block || ManualCev.stage == ManualCev.CevStage.Place) {
                    retryTimer.reset()
                    return@onMotion
                }
            }
            blockData?.let { data ->
                val state = world.getBlockState(data.blockPos)
                val outOfRange = !isInMineRange(data.blockPos)
                val unbreakable = !state.isAir && (
                        state.block is FireBlock
                                || !canBreak(data.blockPos, false)
                                || (state.block is WebBlock && toolFor(data.blockPos)?.item?.item?.isSword != true)
                        )
                if (unbreakable || outOfRange) {
                    if (unbreakable && !outOfRange && !cancelAbort) {
                        sendSequencedPacket(world) { minePacket(PacketType.Abort, data, it) }
                    }
                    clearMainTarget(clearDoubleIfMatching = true, closeContainer = outOfRange)
                    return@let
                }
                if (CombatManager.protectsFromMining(data.blockPos)) {
                    retryTimer.reset()
                    return@let
                }
                if (!startPacket) {
                    if (state.isAir || eatingCheck()) {
                        retryTimer.reset()
                        return@let
                    }
                    if (startDelayTimer.passed(startDelay)) {
                        val now = System.currentTimeMillis()
                        data.startTime = now
                        if (mainTargetStartMs == 0L) mainTargetStartMs = now
                        if (doubleBreak) {
                            val activeDouble = doubleData?.takeUnless {
                                world.isEmptyBlock(it.blockPos) || world.getBlockState(it.blockPos).block is FireBlock
                            }
                            if (activeDouble == null) {
                                doubleData = BlockData(
                                    data.blockPos, data.facing, data.mineTool, now, calcDoubleBreakTime(data.blockPos)
                                )
                                sendDoubleStartStop(data)
                            }
                        }
                        sendMinePacket(Start, data)
                        startDelayTimer.reset()
                    }
                    if (!startPacket && retryTimer.passed(maxOf(startDelay.toLong() + 1000L, 1500L))) {
                        abandonStuckTarget(data)
                    }
                    return@let
                }
                val now = System.currentTimeMillis()
                if ((now - data.startTime) < data.breakTime) return@let
                if (isInMineRange(data.blockPos)) {
                    if (((mode0.ignoreCheck && packetSpamming) || !fastSyncCheck) && !eatingCheck() && stopDelayTimer.passed(
                            stopDelay
                        )
                    ) {
                        val action = if (state.block is RedstoneTorchBlock) Start else Stop
                        if (noGhostHand) {
                            pendingStop = Runnable {
                                runSafe {
                                    if (blockData?.blockPos == data.blockPos && isInMineRange(data.blockPos)) {
                                        sendMinePacket(action, data)
                                        stopDelayTimer.reset()
                                    }
                                }
                            }
                        } else {
                            sendMinePacket(action, data)
                            stopDelayTimer.reset()
                        }
                    }
                    if ((mode0.retry || forceRetry) && !eatingCheck()) {
                        if (forceRetry && !world.isEmptyBlock(data.blockPos)) {
                            if (brokenOnce) {
                                forceRetry = false
                                restartMainTarget(data)
                                return@let
                            }
                            if (mainRetries >= MAX_STUCK_RETRIES) {
                                abandonStuckTarget(data)
                                return@let
                            }
                            mainRetries++
                            forceRetry = false
                            restartMainTarget(data)
                            return@let
                        } else if (mode0.retry && !world.isEmptyBlock(data.blockPos)) {
                            val stuckDuration = now - mainTargetStartMs
                            if (mainRetries >= MAX_STUCK_RETRIES && stuckDuration >= maxOf(
                                    data.breakTime * 1.5f,
                                    1200f
                                )
                            ) {
                                abandonStuckTarget(data)
                                return@let
                            }
                            mainRetries++
                            restartMainTarget(data)
                            return@let
                        }
                    }
                    if (mode0.strict && !world.isEmptyBlock(data.blockPos) && !eatingCheck()) {
                        val stuckDuration = now - mainTargetStartMs
                        if (mainRetries >= MAX_STUCK_RETRIES && stuckDuration >= maxOf(data.breakTime * 1.5f, 1200f)) {
                            abandonStuckTarget(data)
                            return@let
                        }
                        mainRetries++
                        startPacket = false
                        val nextBreak = calcBreakTime(data.blockPos, inventoryBypass, noSwitch)
                        if (!nextBreak.isFinite() || nextBreak < 0f) {
                            abandonStuckTarget(data)
                            return@let
                        }
                        blockData = BlockData(
                            data.blockPos,
                            resolveMiningSide(data.blockPos, data.facing),
                            toolFor(data.blockPos),
                            now,
                            nextBreak
                        )
                    }
                }
            }
        }

        onRender3D {
            blockData?.let { blockData ->
                renderer.add(
                    AABB(blockData.blockPos).scale(
                        Easing.OUT_CUBIC.inc(
                            Easing.toDelta(
                                blockData.startTime, blockData.breakTime
                            )
                        ).toDouble()
                    ), if (world.isEmptyBlock(blockData.blockPos)) ColorRGB(32, 255, 32) else mainColor.toRGB()
                )
                renderer.render(it.matrices, true)
            }
            doubleData?.takeUnless {
                it.blockPos == blockData?.blockPos || world.isEmptyBlock(it.blockPos) || world.getBlockState(it.blockPos).block is FireBlock
            }?.let { data ->
                renderer.add(
                    AABB(data.blockPos).scale(
                        Easing.OUT_CUBIC.inc(
                            Easing.toDelta(
                                data.startTime, data.breakTime
                            )
                        ).toDouble()
                    ), doubleColor.toRGB()
                )
                renderer.render(it.matrices, true)
            }
        }
    }

    private fun SafeClientEvent.calcDoubleBreakTime(pos: BlockPos): Float {
        return calcBreakTime(pos, inventoryBypass, noSwitch) / 0.7f
    }

    private fun SafeClientEvent.sendDoubleStartStop(data: BlockData) {
        if (!isInMineRange(data.blockPos)) return
        data.facing = resolveMiningSide(data.blockPos, data.facing)
        if (rotate.value) addRotations(getHitVec(data.blockPos, data.facing), prio = true)
        doubleIsFirstMain = true
        sendingDouble = true
        try {
            sendSequencedPacket(world) { minePacket(Start, data, it) }
            sendSequencedPacket(world) { minePacket(Stop, data, it) }
        } finally {
            sendingDouble = false
        }
    }

    private fun SafeClientEvent.clearMainTarget(
        clearDoubleIfMatching: Boolean = true,
        closeContainer: Boolean = false
    ) {
        val pos = blockData?.blockPos
        blockData = null
        startPacket = false
        packetSpamming = false
        fastSyncCheck = false
        forceRetry = false
        pendingStop = null
        mainRetries = 0
        brokenOnce = false
        mainTargetStartMs = 0L
        timerReset()
        if (pos != null && pistonPowerPos == pos) {
            pistonPowerPos = null
            savedBlockData = null
        }
        if (clearDoubleIfMatching && pos != null && doubleData?.blockPos == pos) {
            clearDoubleTarget()
        }
        if (closeContainer) {
            connection.send(ServerboundContainerClosePacket(player.containerMenu.containerId))
        }
    }

    private fun SafeClientEvent.restartMainTarget(data: BlockData) {
        val pos = data.blockPos
        val state = world.getBlockState(pos)
        if (state.isAir || state.block is FireBlock || !canBreak(pos, false) || !isInMineRange(pos)) {
            clearMainTarget(clearDoubleIfMatching = true)
            return
        }
        val tool = toolFor(pos)
        if (state.block is WebBlock && tool?.item?.item?.isSword != true) {
            clearMainTarget(clearDoubleIfMatching = true)
            return
        }
        val breakTime = calcBreakTime(pos, inventoryBypass, noSwitch)
        if (!breakTime.isFinite() || breakTime < 0f) {
            abandonStuckTarget(data)
            return
        }
        val side = resolveMiningSide(pos, data.facing)
        val now = System.currentTimeMillis()
        if (!cancelAbort && isInMineRange(pos)) {
            sendSequencedPacket(world) { minePacket(PacketType.Abort, data, it) }
        }
        val refreshed = BlockData(pos, side, tool, now, breakTime)
        blockData = refreshed
        startPacket = false
        forceRetry = false
        brokenOnce = false
        pendingStop = null
        packetSpamming = true
        fastSyncCheck = false
        timerReset()
        sendMinePacket(Start, refreshed)
        startDelayTimer.reset()
    }

    private fun SafeClientEvent.abandonStuckTarget(data: BlockData) {
        val pos = data.blockPos.immutable()
        failedPositions[pos] = System.currentTimeMillis() + STUCK_COOLDOWN_MS
        if (!cancelAbort && isInMineRange(pos)) {
            sendSequencedPacket(world) { minePacket(PacketType.Abort, data, it) }
        }
        clearMainTarget(clearDoubleIfMatching = true, closeContainer = false)
    }

    private fun SafeClientEvent.clearDoubleTarget() {
        restoreDoubleHand()
        doubleData = null
        doubleIsFirstMain = false
    }

    private fun SafeClientEvent.validateDoubleData() {
        val second = doubleData
        if (second == null || second.blockPos != blockData?.blockPos) doubleIsFirstMain = false
        if (second != null) {
            val now = System.currentTimeMillis()
            val state = world.getBlockState(second.blockPos)
            val brokenOrInvalid = !doubleBreak
                    || !player.isAlive
                    || state.isAir
                    || state.block is FireBlock
                    || !canBreak(second.blockPos, false)
                    || !second.breakTime.isFinite()
                    || second.breakTime < 0f
                    || !isInMineRange(second.blockPos)
                    || CombatManager.protectsFromMining(second.blockPos)
            val checkTimeOut = !inventoryBypass || firstMainTimeOut || !doubleIsFirstMain
            val timeoutLimit = if (checkTimeOut) {
                maxOf(second.breakTime * doubleTimeOut, 250.0)
            } else {
                // Even when FirstMainTimeOut is disabled, cap lifetime so a stuck block cannot lock DoubleBreak forever.
                maxOf(second.breakTime * maxOf(doubleTimeOut, 1.5), second.breakTime + 1500.0)
            }
            val timedOut = now - second.startTime > timeoutLimit
            if (brokenOrInvalid || timedOut) {
                val stuckDouble = timedOut && !brokenOrInvalid && second.blockPos != blockData?.blockPos
                        && !eatingCheck() && !mc.options.keyUse.isDown && !mc.options.keyAttack.isDown
                if (stuckDouble) {
                    failedPositions[second.blockPos.immutable()] = now + STUCK_COOLDOWN_MS
                }
                clearDoubleTarget()
            }
        }
        if (onDoubleBreak && (doubleData == null || doubleOwner !== player)) restoreDoubleHand()
    }

    private fun SafeClientEvent.autoSwitchDouble() {
        val second = doubleData
        if (!doubleBreak || second == null || world.isEmptyBlock(second.blockPos) || world.getBlockState(second.blockPos).block is FireBlock) {
            if (onDoubleBreak) restoreDoubleHand()
            return
        }
        val toolSlot = toolFor(second.blockPos)
        if (toolSlot != null
            && !mc.options.keyUse.isDown
            && !mc.options.keyAttack.isDown
            && !eatingCheck()
            && System.currentTimeMillis() - second.startTime >= second.breakTime * doubleStart
        ) {
            if (!onDoubleBreak && holdDoubleHand(toolSlot.containerSlot)) {
                onDoubleBreak = true
                if (setGround) player.onGround = true
            }
        } else if (onDoubleBreak && (toolSlot == null || world.isEmptyBlock(second.blockPos) || eatingCheck())) {
            restoreDoubleHand()
        }
    }

    internal fun SafeClientEvent.mineDistanceSq(pos: BlockPos, eyePos: Vec3 = player.eyePosition): Double {
        return when (rangeMode.value as RangeMode) {
            RangeMode.Closest -> {
                val state = world.getBlockState(pos)
                val shape = state.getShape(world, pos)
                val box = if (shape.isEmpty) null else shape.bounds()
                val minX = pos.x + (box?.minX ?: 0.0)
                val minY = pos.y + (box?.minY ?: 0.0)
                val minZ = pos.z + (box?.minZ ?: 0.0)
                val maxX = pos.x + (box?.maxX ?: 1.0)
                val maxY = pos.y + (box?.maxY ?: 1.0)
                val maxZ = pos.z + (box?.maxZ ?: 1.0)
                val dx = maxOf(minX - eyePos.x, 0.0, eyePos.x - maxX)
                val dy = maxOf(minY - eyePos.y, 0.0, eyePos.y - maxY)
                val dz = maxOf(minZ - eyePos.z, 0.0, eyePos.z - maxZ)
                dx * dx + dy * dy + dz * dz
            }

            RangeMode.Center -> eyePos.distanceSqToCenter(pos)
        }
    }

    internal fun SafeClientEvent.isInMineRange(
        pos: BlockPos,
        extra: Double = 0.0,
        maxRange: Double = range,
        wallLimit: Double = wallRange
    ): Boolean {
        val limit = maxRange + extra
        if (limit <= 0.0) return false
        val distSq = mineDistanceSq(pos)
        if (distSq >= limit * limit) return false
        val effectiveWall = minOf(limit, wallLimit + extra)
        return !(effectiveWall < limit && distSq >= effectiveWall * effectiveWall && !canSeeBlock(pos))
    }

    internal fun SafeClientEvent.resolveMiningSide(pos: BlockPos, preferred: Direction? = null): Direction {
        if (preferred != null) {
            if (!strictDirection || preferred in getVisibleSides(pos)) {
                return preferred
            }
        }
        return getMiningSide(pos)
            ?: getClickSide(pos, strictDirection, range)
            ?: run {
                val vector = player.eyePosition.subtract(pos.x + 0.5, pos.y + 0.5, pos.z + 0.5)
                Direction.getApproximateNearest(vector.x.toFloat(), vector.y.toFloat(), vector.z.toFloat())
            }
    }

    fun SafeClientEvent.hookPos(blockPos: BlockPos, reset: Boolean = false) {
        validateDoubleData()
        if (!isInMineRange(blockPos)) return
        if (!reset && isCoolingDown(blockPos)) return
        val activeDouble = if (doubleBreak) doubleData?.takeUnless {
            world.isEmptyBlock(it.blockPos) || world.getBlockState(it.blockPos).block is FireBlock
        } else null
        if (eatingCheck() || onDoubleBreak || CombatManager.protectsFromMining(blockPos) || (!reset && activeDouble?.blockPos == blockPos)) return
        if (!reset && blockData?.blockPos == blockPos) {
            blockData?.facing = resolveMiningSide(blockPos, blockData?.facing)
            return
        }
        if (reset) clearMainTarget(clearDoubleIfMatching = true)
        world.getBlockState(blockPos).attack(world, blockPos, player)
        val side = resolveMiningSide(blockPos)
        BlockEvent(blockPos, side).post()
    }

    internal fun SafeClientEvent.minePistonPower(pos: BlockPos): Boolean {
        if (!isEnabled || eatingCheck() || onDoubleBreak || CombatManager.protectsFromMining(pos)
            || !isInMineRange(pos) || !canBreak(pos, false)
        ) return false
        if (blockData?.blockPos == pos || doubleData?.blockPos == pos) return true
        val torch = world.getBlockState(pos).block is RedstoneTorchBlock
        val tool = if (torch) player.currentHotbarSlot else toolFor(pos) ?: return false
        releasePistonPower()
        savedBlockData = blockData
        pistonPowerPos = pos
        val now = System.currentTimeMillis()
        val data = BlockData(
            pos, resolveMiningSide(pos), tool,
            now, if (torch) 0f else calcBreakTime(pos, inventoryBypass, noSwitch)
        )
        blockData = data
        startPacket = false
        forceRetry = false
        mainRetries = 0
        brokenOnce = false
        mainTargetStartMs = now
        pendingStop = null
        sendMinePacket(Start, data)
        timerReset()
        packetSpamming = true
        return true
    }

    internal fun SafeClientEvent.releasePistonPower() {
        val pos = pistonPowerPos ?: return
        val previous = savedBlockData
        pistonPowerPos = null
        savedBlockData = null
        if (blockData != null && blockData?.blockPos != pos) return
        clearMainTarget(clearDoubleIfMatching = false)
        if (!isEnabled || previous == null || !isInMineRange(previous.blockPos)) return
        val now = System.currentTimeMillis()
        previous.startTime = now
        blockData = previous
        mainTargetStartMs = now
        packetSpamming = true
        fastSyncCheck = false
        forceRetry = false
        if (canBreak(previous.blockPos, false)) sendMinePacket(Start, previous)
    }

    internal fun SafeClientEvent.cancelMainMine(pos: BlockPos) {
        if (blockData?.blockPos != pos) return
        if (doubleBreak && doubleData?.blockPos == pos) return
        clearMainTarget(clearDoubleIfMatching = false)
    }

    private fun timerReset() {
        packetTimer.reset()
        retryTimer.reset()
        spamTimer.reset()
    }

    private fun SafeClientEvent.sendMinePacket(
        action: PacketType, blockData: BlockData, force: Boolean = false
    ) {
        if (CombatManager.protectsFromMining(blockData.blockPos)) return
        if (!isInMineRange(blockData.blockPos)) return
        if (world.getBlockState(blockData.blockPos).block is FireBlock || eatingCheck()) return
        val torch = world.getBlockState(blockData.blockPos).block is RedstoneTorchBlock
        if (((action == Stop && !spamTimer.passed(if (mode0.ignoreCheck) spamDelay else 0)) || (world.isEmptyBlock(
                blockData.blockPos
            ) && action == Stop)) && !force
        ) return
        val side = resolveMiningSide(blockData.blockPos, blockData.facing)
        blockData.facing = side
        if (rotate.value) addRotations(getHitVec(blockData.blockPos, side), prio = true)
        if (swing) player.swing(InteractionHand.MAIN_HAND, player.mainHandItem.attackAnimation, false)
        val currentSwitchMode = switchMode.value as CombatSystem.SwitchMode
        val toolSlot = if (action == Start || torch || noSwitch) null else toolFor(blockData.blockPos)
        if (toolSlot == null || toolSlot.item.isEmpty) {
            sendSequencedPacket(world) { minePacket(action, blockData, it) }
        } else {
            val selected = player.inventory.selectedSlot
            val slot = toolSlot.containerSlot
            // Keep the tool held for the second target while sending the main target's STOP.
            val toolSwitchMode = if (onDoubleBreak && currentSwitchMode == CombatSystem.SwitchMode.Switch) {
                CombatSystem.SwitchMode.Silent
            } else currentSwitchMode
            if (!withSlot(slot, toolSwitchMode) {
                    if (toolSwitchMode == CombatSystem.SwitchMode.Switch) rememberSwitch(selected, slot)
                    sendSequencedPacket(world) { minePacket(action, blockData, it) }
                }) return
        }
        spamTimer.reset()
    }

    private fun SafeClientEvent.toolFor(pos: BlockPos): HotbarSlot? {
        if (noSwitch) return player.currentHotbarSlot
        val item = findBestItem(pos, inventoryBypass) ?: return null
        return if (inventoryBypass) player.playerScreenHandlerSlots.firstItem(item)?.let { HotbarSlot(it) }
        else player.hotbarSlots.firstItem(item)
    }

    private fun SafeClientEvent.rememberSwitch(selected: Int, slot: Int) {
        if (selected == slot) return
        if (switchOwner !== player || switchToolSlot != selected) switchRestoreSlot = selected
        switchOwner = player
        switchToolSlot = slot
    }

    private fun SafeClientEvent.restoreSwitchIfIdle() {
        if (switchOwner == null) return
        if (switchOwner === player && player.isAlive &&
            (doubleData != null || isPendingMine(blockData) || isPendingMine(savedBlockData))
        ) return
        restoreSwitch()
    }

    private fun SafeClientEvent.isPendingMine(data: BlockData?): Boolean = data != null
            && !world.isEmptyBlock(data.blockPos) && world.getBlockState(data.blockPos).block !is FireBlock
            && isInMineRange(data.blockPos)

    private fun SafeClientEvent.restoreSwitch() {
        if (switchOwner === player && player.inventory.selectedSlot == switchToolSlot) doSwap(switchRestoreSlot)
        switchOwner = null
    }

    private fun SafeClientEvent.holdDoubleHand(slot: Int): Boolean {
        val mode = switchMode.value
        val selected = player.inventory.selectedSlot
        if (slot !in 0..35) return false
        doubleOwner = player
        doubleHotbarSlot = selected
        if (slot == selected || mode == CombatSystem.SwitchMode.None) return true
        if (mode == CombatSystem.SwitchMode.Bypass && (!CombatSystem.pickSwap || slot >= 9)) {
            if (!inventorySwap(slot)) return false
            doubleInventorySlot = slot
        } else {
            if (slot !in 0..8) return false
            if (mode == CombatSystem.SwitchMode.Switch) rememberSwitch(selected, slot)
            else doubleRestoreSlot = selected
            doSwap(slot)
        }
        return true
    }

    private fun SafeClientEvent.restoreDoubleHand() {
        if (doubleOwner === player) {
            doubleInventorySlot?.let {
                if (inventorySwap(it, doubleHotbarSlot, restore = true) && CombatSystem.inventorySync
                    && player.containerMenu === player.inventoryMenu
                ) {
                    connection.send(ServerboundContainerClosePacket(player.containerMenu.containerId))
                }
            }
            doubleRestoreSlot?.let { doSwap(it) }
        }
        clearDoubleHand()
    }

    private fun clearDoubleHand() {
        doubleOwner = null
        doubleRestoreSlot = null
        doubleInventorySlot = null
        onDoubleBreak = false
    }

    private fun SafeClientEvent.addhaste(haste: Boolean) {
        if (player.hasEffect(MobEffects.HASTE) || !haste) return
        player.addEffect(
            MobEffectInstance(
                MobEffects.HASTE,
                1,
                amplifier - 1,
                false,
                false,
                true
            )
        )
    }

    @Suppress("UNUSED")
    enum class PacketMode(val strict: Boolean, val retry: Boolean = false, val ignoreCheck: Boolean = false) {
        Instant(false), Spam(false, ignoreCheck = true), Packet(true), Legit(true, true)
    }

    @Suppress("UNUSED")
    enum class RangeMode {
        Closest, Center
    }

    @Suppress("UNUSED")
    enum class PacketType(val action: Action) {
        Start(Action.START_DESTROY_BLOCK), Abort(Action.ABORT_DESTROY_BLOCK), Stop(Action.STOP_DESTROY_BLOCK)
    }

    fun SafeClientEvent.eatingCheck(): Boolean {
        return player.isUsingItem && CombatSystem.eating
    }

    class BlockData(
        val blockPos: BlockPos,
        var facing: Direction,
        val mineTool: HotbarSlot?,
        var startTime: Long,
        val breakTime: Float
    )
}
