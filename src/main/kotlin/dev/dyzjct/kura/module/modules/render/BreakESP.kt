package dev.dyzjct.kura.module.modules.render

import dev.dyzjct.kura.util.math.toVec3dCenter
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.event.eventbus.listener
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.event.events.ConnectionEvent
import dev.dyzjct.kura.event.events.TickEvent
import dev.dyzjct.kura.event.events.WorldEvent
import dev.dyzjct.kura.manager.FriendManager
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.module.modules.player.PacketMine
import dev.dyzjct.kura.system.render.graphic.Render3DEngine
import dev.dyzjct.kura.util.animation.Easing
import dev.dyzjct.kura.util.extension.sq
import dev.dyzjct.kura.util.graphics.ESPRenderer
import dev.dyzjct.kura.util.math.MathUtils
import dev.dyzjct.kura.util.math.distanceSqToCenter
import dev.dyzjct.kura.util.math.scale
import dev.dyzjct.kura.util.math.toBox
import dev.dyzjct.kura.util.time.TimerUtils
import dev.dyzjct.kura.util.world.BlockUtil.canBreak
import dev.dyzjct.kura.util.world.BlockUtil.getBreakSpeed
import dev.dyzjct.kura.util.world.BlockUtil.getBreakSpeedObi
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.world.entity.player.Player
import net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import java.awt.Color
import java.util.concurrent.ConcurrentHashMap

@Suppress("unused")
object BreakESP : Module(name = "BreakESP", category = Category.RENDER) {
    private var renderMode = msetting("RenderMode", RenderMode.Percent)
    private var renderSelf by bsetting("RenderSelf", false)
    private var renderAir by bsetting("RenderAir", false)
    private var renderRange by isetting("Range", 36, 1, 36)
    private var doubleBreak by bsetting("DoubleBreak", true)
    private var doubleTimeout by dsetting("DoubleTimeout", 2.0, 0.0, 3.0).isTrue { doubleBreak }
    private var minTimeout by dsetting("MinTimeout", 2.0, 0.0, 10.0).isTrue { doubleBreak }
    private var breakTimeout by dsetting("BreakTimeout", 1.5, 0.0, 3.0)
    private var friendColor by csetting("FriendColor", Color(255, 198, 206, 120))
    private var targetColor by csetting("TargetColor", Color(98, 34, 166, 120))
    private var doubleBoxColor by csetting("DoubleBoxColor", Color(255, 255, 255, 255)).isTrue { doubleBreak }
    private var doubleFillColor by csetting("DoubleFillColor", Color(255, 255, 255, 100)).isTrue { doubleBreak }
    private var doubleTextColor by csetting("DoubleTextColor", Color(255, 179, 96, 255)).isTrue { doubleBreak }
    private var textColor by csetting("TextColor", Color(98, 245, 32, 120))
    private var statusColor by csetting("StatusColor", Color(98, 245, 32, 120)).enumIs(renderMode, RenderMode.Status)

    private val breakMap = ConcurrentHashMap<Int, BreakData>()
    private val doubleMap = ConcurrentHashMap<Int, BreakData>()

    override fun onDisable() {
        breakMap.clear()
        doubleMap.clear()
    }

    init {
        listener<ConnectionEvent.Disconnect> {
            breakMap.clear()
            doubleMap.clear()
        }

        listener<WorldEvent.Unload> {
            breakMap.clear()
            doubleMap.clear()
        }

        safeEventListener<TickEvent.Pre> {
            if (!isEnabled) return@safeEventListener

            if (doubleBreak) {
                val iterator = doubleMap.entries.iterator()
                while (iterator.hasNext()) {
                    val (entityId, data) = iterator.next()
                    val timeoutMs = maxOf(minTimeout * 1000.0, data.breakTime * doubleTimeout).toLong()
                    if (world.getEntity(entityId) !is Player
                        || world.isEmptyBlock(data.pos)
                        || data.timer.passedMs(timeoutMs)
                    ) {
                        iterator.remove()
                    }
                }
            } else {
                doubleMap.clear()
            }

            val breakIterator = breakMap.entries.iterator()
            while (breakIterator.hasNext()) {
                val (entityId, data) = breakIterator.next()
                if (world.getEntity(entityId) !is Player) {
                    breakIterator.remove()
                    continue
                }
                data.breakTime = maxOf(calcBreakTime(entityId, data.pos, extraBreak = false), 50f)
                if (!canBreak(data.pos, true)) {
                    data.complete = false
                    data.failed = true
                } else if (world.isEmptyBlock(data.pos)) {
                    data.complete = true
                    data.failed = false
                } else if (!data.complete && data.timer.passedMs((data.breakTime * breakTimeout).toLong())) {
                    data.failed = true
                }
            }
        }

        onPacketReceive { event ->
            val packet = event.packet as? ClientboundBlockDestructionPacket ?: return@onPacketReceive
            val pos = packet.pos ?: return@onPacketReceive
            val entityId = packet.id
            val breaker = world.getEntity(entityId) as? Player ?: return@onPacketReceive
            if (!renderSelf && entityId == player.id) return@onPacketReceive
            if (breaker.eyePosition.distanceToSqr(pos.toVec3dCenter()) > 64.0) return@onPacketReceive

            if (doubleBreak && packet.progress != 255) {
                if (packet.progress != 0) {
                    val doubleData = doubleMap[entityId]
                    if (doubleData != null) {
                        if (doubleData.pos != pos) {
                            doubleData.pos = pos
                            doubleData.renderBox = pos.toBox()
                            doubleData.breakTime = maxOf(calcBreakTime(entityId, pos, extraBreak = true), 50f)
                            doubleData.startTime = System.currentTimeMillis()
                        }
                        doubleData.timer.reset()
                    } else if (canBreak(pos, false)) {
                        doubleMap[entityId] = BreakData(
                            pos.toBox(),
                            pos,
                            maxOf(calcBreakTime(entityId, pos, extraBreak = true), 50f),
                            System.currentTimeMillis()
                        )
                    }
                    return@onPacketReceive
                }

                val doubleData = doubleMap[entityId]
                if (doubleData != null && doubleData.pos == pos && !doubleData.timer.passedMs(150_000L)) {
                    return@onPacketReceive
                }
            }

            if (packet.progress == 255) return@onPacketReceive

            val current = breakMap[entityId]
            if (current != null && !current.failed && current.pos == pos) {
                return@onPacketReceive
            }

            if (!canBreak(pos, false)) return@onPacketReceive

            val now = System.currentTimeMillis()
            breakMap[entityId] = BreakData(
                pos.toBox(),
                pos,
                maxOf(calcBreakTime(entityId, pos, extraBreak = false), 50f),
                now
            )

            if (doubleBreak && !doubleMap.containsKey(entityId)) {
                doubleMap[entityId] = BreakData(
                    pos.toBox(),
                    pos,
                    maxOf(calcBreakTime(entityId, pos, extraBreak = true), 50f),
                    now
                )
            }
        }

        onRender3D { event ->
            breakMap.forEach { (entityId, renderInfo) ->
                val targetEntity = world.getEntity(entityId) as? Player ?: return@forEach
                if (!renderSelf && entityId == player.id) return@forEach
                if (!renderAir && world.isEmptyBlock(renderInfo.pos)) return@forEach
                if (renderInfo.pos.distanceSqToCenter(player.position()) > renderRange.sq) return@forEach
                val targetName = targetEntity.name.string
                val scale = Easing.OUT_CIRC.inc(Easing.toDelta(renderInfo.startTime, renderInfo.breakTime))
                val color = if (FriendManager.isFriend(targetName)) friendColor else targetColor
                val textState = when (renderMode.value) {
                    RenderMode.Percent -> {
                        when {
                            renderInfo.failed -> "Failed"
                            renderInfo.complete -> "Broke"
                            else -> MathUtils.round(scale * 100, 2).toString()
                        }
                    }

                    else -> {
                        when {
                            renderInfo.failed -> "Failed"
                            !world.isEmptyBlock(renderInfo.pos) -> "Breaking..."
                            else -> "Broke"
                        }
                    }
                }
                val stateColor = if (renderMode.value == RenderMode.Percent) {
                    if (renderInfo.failed) {
                        Color(255, 0, 0)
                    } else {
                        when (scale * 100) {
                            in 0.0..50.00 -> Color(255, 0, 0)
                            in 50.0..99.0 -> Color(255, 100, 0)
                            else -> Color(0, 255, 0)
                        }
                    }
                } else {
                    if (renderInfo.failed) Color(255, 0, 0) else statusColor
                }
                renderBreakEntry(
                    event.matrices,
                    renderInfo.renderBox,
                    scale,
                    color,
                    color,
                    textState,
                    stateColor,
                    targetName
                )
            }

            if (doubleBreak) {
                val iterator = doubleMap.entries.iterator()
                while (iterator.hasNext()) {
                    val (entityId, doubleData) = iterator.next()
                    val targetEntity = world.getEntity(entityId) as? Player
                    if (targetEntity == null || world.isEmptyBlock(doubleData.pos)) {
                        iterator.remove()
                        continue
                    }
                    if (!renderSelf && entityId == player.id) continue
                    if (doubleData.pos.distanceSqToCenter(player.position()) > renderRange.sq) continue
                    val singleData = breakMap[entityId]
                    if (singleData == null || singleData.pos != doubleData.pos) {
                        val scale = Easing.OUT_CIRC.inc(Easing.toDelta(doubleData.startTime, doubleData.breakTime))
                        renderBreakEntry(
                            event.matrices,
                            doubleData.renderBox,
                            scale,
                            doubleFillColor,
                            doubleBoxColor,
                            "Double",
                            doubleTextColor,
                            targetEntity.name.string
                        )
                    }
                }
            }
        }
    }

    private fun renderBreakEntry(
        matrices: PoseStack,
        box: AABB,
        scale: Float,
        fillColor: Color,
        outlineColor: Color,
        topText: String,
        topColor: Color,
        bottomText: String
    ) {
        val renderer = ESPRenderer()
        renderer.aOutline = (255 * scale).toInt()
        renderer.aFilled = (255 * scale).toInt()
        renderer.add(box.scale(scale), fillColor, outlineColor)
        renderer.render(matrices, false)
        Render3DEngine.drawTextIn3D(topText, box.center, 0.0, 0.15, 0.0, topColor)
        Render3DEngine.drawTextIn3D(bottomText, box.center, 0.0, -0.04, 0.0, textColor)
    }

    fun SafeClientEvent.calcBreakTime(target: Int, pos: BlockPos): Float {
        return calcBreakTime(target, pos, extraBreak = false)
    }

    private fun SafeClientEvent.calcBreakTime(target: Int, pos: BlockPos, extraBreak: Boolean): Float {
        val blockState = world.getBlockState(pos)

        val hardness = blockState.getDestroySpeed(world, pos)
        if (hardness < 0.0f) return -1f
        if (hardness == 0.0f) return 50f

        val p = world.getEntity(target) as? Player ?: return 0f
        val breakSpeed = if (p != player) getBreakSpeedObi(blockState) else getBreakSpeed(
            blockState, PacketMine.inventoryTool, PacketMine.noSwitch
        )
        if (breakSpeed == -1.0f) {
            return -1f
        }
        val relativeDamage = breakSpeed / hardness / 30.0f
        val targetDamage = if (extraBreak) 1.0f else 0.7f
        val ticks = targetDamage / relativeDamage
        return ticks * 50f
    }

    enum class RenderMode {
        Percent, Status
    }

    class BreakData(
        var renderBox: AABB,
        var pos: BlockPos,
        var breakTime: Float,
        var startTime: Long,
        val timer: TimerUtils = TimerUtils(),
        var failed: Boolean = false,
        var complete: Boolean = false
    )
}
