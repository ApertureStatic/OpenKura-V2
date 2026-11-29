package dev.dyzjct.kura.module.modules.render

import dev.dyzjct.kura.system.render.pipeline.KuraRenderPipeline
import net.minecraft.world.phys.Vec3
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.event.eventbus.listener
import dev.dyzjct.kura.event.eventbus.safeConcurrentListener
import dev.dyzjct.kura.event.events.ConnectionEvent
import dev.dyzjct.kura.event.events.TickEvent
import dev.dyzjct.kura.event.events.WorldEvent
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.util.animation.Easing
import dev.dyzjct.kura.util.combat.CrystalUtils
import net.minecraft.world.level.block.Blocks
import net.minecraft.core.BlockPos
import java.awt.Color
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

object HoleESP : Module(name = "HoleESP", category = Category.RENDER) {
    private val rangeXZ by isetting("RangeXZ", 10, 1, 64)
    private val rangeY by isetting("RangeY", 5, 1, 32)
    private val doubleHole by bsetting("DoubleHole", true)
    private val quadHole by bsetting("QuadHole", true)

    private val obiColor by csetting("ObiColor", Color(0x7A, 0x00, 0xFF))
    private val bedrockColor by csetting("BedrockColor", Color(0x00, 0xFF, 0x51))

    private val fillAlpha by isetting("FillAlpha", 75, 0, 255)
    private val outlineAlpha by isetting("OutlineAlpha", 220, 0, 255)
    private val glowAlpha by isetting("GlowAlpha", 130, 0, 255)
    private val glowHeight by fsetting("GlowHeight", 0.2f, 0.0f, 1.0f)
    private val lineWidth by fsetting("LineWidth", 1.5f, 0.1f, 5.0f)
    private val through by bsetting("Through", true)
    private val fadeTime by isetting("FadeTime", 300, 0, 1500)

    private const val FLOOR_Y_OFFSET = 0.004
    private const val EDGE_INSET = 0.003

    // Smooth quadratic falloff bands along the upward glow: (heightFraction, alphaMultiplier)
    private val GLOW_BANDS = arrayOf(
        floatArrayOf(0.0f, 1.0f),
        floatArrayOf(0.35f, 0.4225f),
        floatArrayOf(0.70f, 0.09f),
        floatArrayOf(1.0f, 0.0f)
    )

    private val SURROUND_1X1 = arrayOf(
        intArrayOf(0, -1, 0),
        intArrayOf(-1, 0, 0),
        intArrayOf(1, 0, 0),
        intArrayOf(0, 0, -1),
        intArrayOf(0, 0, 1)
    )

    private val SURROUND_2X1_X = arrayOf(
        intArrayOf(0, -1, 0),
        intArrayOf(1, -1, 0),
        intArrayOf(-1, 0, 0),
        intArrayOf(2, 0, 0),
        intArrayOf(0, 0, -1),
        intArrayOf(1, 0, -1),
        intArrayOf(0, 0, 1),
        intArrayOf(1, 0, 1)
    )

    private val SURROUND_1X2_Z = arrayOf(
        intArrayOf(0, -1, 0),
        intArrayOf(0, -1, 1),
        intArrayOf(0, 0, -1),
        intArrayOf(0, 0, 2),
        intArrayOf(-1, 0, 0),
        intArrayOf(-1, 0, 1),
        intArrayOf(1, 0, 0),
        intArrayOf(1, 0, 1)
    )

    private val SURROUND_2X2 = arrayOf(
        intArrayOf(0, -1, 0),
        intArrayOf(1, -1, 0),
        intArrayOf(0, -1, 1),
        intArrayOf(1, -1, 1),
        intArrayOf(-1, 0, 0),
        intArrayOf(-1, 0, 1),
        intArrayOf(2, 0, 0),
        intArrayOf(2, 0, 1),
        intArrayOf(0, 0, -1),
        intArrayOf(1, 0, -1),
        intArrayOf(0, 0, 2),
        intArrayOf(1, 0, 2)
    )

    @Volatile
    private var scannedHoles: Map<HoleKey, HoleKind> = emptyMap()
    private val renderHoles = ConcurrentHashMap<HoleKey, HoleEntry>()
    private val scanning = AtomicBoolean(false)
    private var lastFrameTimeNs = 0L

    override fun onEnable() {
        clearState()
    }

    override fun onDisable() {
        clearState()
    }

    private fun clearState() {
        scannedHoles = emptyMap()
        renderHoles.clear()
        lastFrameTimeNs = 0L
    }

    init {
        listener<WorldEvent.Unload> {
            clearState()
        }

        listener<ConnectionEvent.Disconnect> {
            clearState()
        }

        safeConcurrentListener<TickEvent.Pre> {
            if (!isEnabled) return@safeConcurrentListener
            if (!scanning.compareAndSet(false, true)) return@safeConcurrentListener
            try {
                runCatching {
                    scannedHoles = findHoles()
                }
            } finally {
                scanning.set(false)
            }
        }

        onRender3D { event ->
            val now = System.nanoTime()
            val dtMs = if (lastFrameTimeNs == 0L) 0f else ((now - lastFrameTimeNs) / 1_000_000f).coerceIn(0f, 100f)
            lastFrameTimeNs = now

            val tickDelta = event.tickDelta.toDouble()
            val playerX = player.xo + (player.x - player.xo) * tickDelta
            val playerY = player.yo + (player.y - player.yo) * tickDelta
            val playerZ = player.zo + (player.z - player.zo) * tickDelta

            val currentRangeXZ = rangeXZ.toDouble()
            val currentRangeXZSq = currentRangeXZ * currentRangeXZ
            val currentRangeY = rangeY.toDouble()

            for (entry in renderHoles.values) {
                entry.active = false
            }

            val currentScanned = scannedHoles
            for ((key, kind) in currentScanned) {
                val centerX = key.x + key.sizeX * 0.5
                val centerZ = key.z + key.sizeZ * 0.5
                val dx = centerX - playerX
                val dz = centerZ - playerZ
                val dy = abs(key.y - playerY)
                if (dx * dx + dz * dz <= currentRangeXZSq && dy <= currentRangeY) {
                    val existing = renderHoles[key]
                    if (existing != null) {
                        existing.kind = kind
                        existing.active = true
                    } else {
                        val initialProgress = if (fadeTime <= 0) 1f else 0f
                        renderHoles[key] = HoleEntry(key, kind, initialProgress, active = true)
                    }
                }
            }

            if (renderHoles.isEmpty()) return@onRender3D

            val step = if (fadeTime <= 0) 1f else dtMs / fadeTime.toFloat()
            val visibleEntries = ArrayList<HoleEntry>(renderHoles.size)

            val iterator = renderHoles.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next().value
                if (entry.active) {
                    entry.progress = (entry.progress + step).coerceAtMost(1f)
                } else {
                    entry.progress = (entry.progress - step).coerceAtLeast(0f)
                    if (entry.progress <= 0f) {
                        iterator.remove()
                        continue
                    }
                }
                if (entry.progress > 0f) {
                    visibleEntries.add(entry)
                }
            }

            if (visibleEntries.isEmpty()) return@onRender3D


            val doFill = fillAlpha > 0
            val doGlow = glowAlpha > 0 && glowHeight > 0.001f
            val doOutline = outlineAlpha > 0 && lineWidth > 0f

            if (!doFill && !doGlow && !doOutline) return@onRender3D

            if (doFill || doGlow) {



                for (entry in visibleEntries) {
                    val fade = Easing.IN_OUT_SINE.inc(entry.progress)
                    if (fade <= 0.001f) continue

                    val baseColor = entry.color()
                    val colorAlphaScale = (baseColor.alpha / 255f) * fade
                    val r = baseColor.red
                    val g = baseColor.green
                    val b = baseColor.blue

                    val key = entry.key
                    val minX = (key.x + EDGE_INSET).toDouble()
                    val maxX = (key.x + key.sizeX - EDGE_INSET).toDouble()
                    val minZ = (key.z + EDGE_INSET).toDouble()
                    val maxZ = (key.z + key.sizeZ - EDGE_INSET).toDouble()
                    val baseY = (key.y + FLOOR_Y_OFFSET).toDouble()

                    if (doFill) {
                        val alpha = (fillAlpha * colorAlphaScale).roundToInt().coerceIn(0, 255)
                        if (alpha > 0) {
                            KuraRenderPipeline.submitQuad(
                                Vec3(minX, baseY, minZ), Vec3(maxX, baseY, minZ),
                                Vec3(maxX, baseY, maxZ), Vec3(minX, baseY, maxZ),
                                Color(r, g, b, alpha), Color(r, g, b, alpha),
                                through
                            )
                        }
                    }

                    if (doGlow) {
                        val baseGlowAlpha = glowAlpha * colorAlphaScale
                        if (baseGlowAlpha >= 0.5f) {
                            appendUpwardGlow(

                                minX,
                                maxX,
                                minZ,
                                maxZ,
                                baseY,
                                glowHeight,
                                r,
                                g,
                                b,
                                baseGlowAlpha
                            )
                        }
                    }
                }

            }

            if (doOutline) {




                for (entry in visibleEntries) {
                    val fade = Easing.IN_OUT_SINE.inc(entry.progress)
                    if (fade <= 0.001f) continue

                    val baseColor = entry.color()
                    val alpha = (outlineAlpha * (baseColor.alpha / 255f) * fade).roundToInt().coerceIn(0, 255)
                    if (alpha <= 0) continue

                    val lineColor = Color(baseColor.red, baseColor.green, baseColor.blue, alpha)
                    val key = entry.key
                    val minX = (key.x + EDGE_INSET).toDouble()
                    val maxX = (key.x + key.sizeX - EDGE_INSET).toDouble()
                    val minZ = (key.z + EDGE_INSET).toDouble()
                    val maxZ = (key.z + key.sizeZ - EDGE_INSET).toDouble()
                    val baseY = (key.y + FLOOR_Y_OFFSET).toDouble()

                    KuraRenderPipeline.submitLine(Vec3(minX, baseY, minZ), Vec3(maxX, baseY, minZ), lineColor, through, lineWidth)
                    KuraRenderPipeline.submitLine(Vec3(maxX, baseY, minZ), Vec3(maxX, baseY, maxZ), lineColor, through, lineWidth)
                    KuraRenderPipeline.submitLine(Vec3(maxX, baseY, maxZ), Vec3(minX, baseY, maxZ), lineColor, through, lineWidth)
                    KuraRenderPipeline.submitLine(Vec3(minX, baseY, maxZ), Vec3(minX, baseY, minZ), lineColor, through, lineWidth)
                }

            }
        }
    }

    private fun appendUpwardGlow(
        minX: Double,
        maxX: Double,
        minZ: Double,
        maxZ: Double,
        baseY: Double,
        height: Float,
        r: Int,
        g: Int,
        b: Int,
        baseAlpha: Float
    ) {
        for (i in 0 until GLOW_BANDS.size - 1) {
            val yLow = baseY + height * GLOW_BANDS[i][0]
            val yHigh = baseY + height * GLOW_BANDS[i + 1][0]
            val aLow = (baseAlpha * GLOW_BANDS[i][1]).roundToInt().coerceIn(0, 255)
            val aHigh = (baseAlpha * GLOW_BANDS[i + 1][1]).roundToInt().coerceIn(0, 255)
            if (aLow <= 0 && aHigh <= 0) continue

            // North edge: (minX, minZ) -> (maxX, minZ)
            appendGlowQuad(minX, minZ, maxX, minZ, yLow, yHigh, r, g, b, aLow, aHigh)
            // East edge: (maxX, minZ) -> (maxX, maxZ)
            appendGlowQuad(maxX, minZ, maxX, maxZ, yLow, yHigh, r, g, b, aLow, aHigh)
            // South edge: (maxX, maxZ) -> (minX, maxZ)
            appendGlowQuad(maxX, maxZ, minX, maxZ, yLow, yHigh, r, g, b, aLow, aHigh)
            // West edge: (minX, maxZ) -> (minX, minZ)
            appendGlowQuad(minX, maxZ, minX, minZ, yLow, yHigh, r, g, b, aLow, aHigh)
        }
    }

    private fun appendGlowQuad(
        x1: Double,
        z1: Double,
        x2: Double,
        z2: Double,
        yLow: Double,
        yHigh: Double,
        r: Int,
        g: Int,
        b: Int,
        aLow: Int,
        aHigh: Int
    ) {
        KuraRenderPipeline.submitQuad(
            Vec3(x1, yLow, z1), Vec3(x2, yLow, z2),
            Vec3(x2, yHigh, z2), Vec3(x1, yHigh, z1),
            Color(r, g, b, aLow), Color(r, g, b, aHigh),
            through
        )
    }

    private fun SafeClientEvent.findHoles(): Map<HoleKey, HoleKind> {
        val found = HashMap<HoleKey, HoleKind>()
        val centerX = floor(player.x).toInt()
        val centerY = floor(player.y).toInt()
        val centerZ = floor(player.z).toInt()

        // Slight scan padding so holes are already discovered right before entering range
        val scanXZ = rangeXZ + 2
        val scanY = rangeY + 1
        val scanRadiusSq = (rangeXZ + 2.5) * (rangeXZ + 2.5)

        val minY = (centerY - scanY).coerceAtLeast(world.minY + 1)
        val maxY = (centerY + scanY).coerceAtMost(world.maxY - 3)
        val checkDouble = doubleHole
        val checkQuad = quadHole

        val mutablePos = BlockPos.MutableBlockPos()

        for (x in centerX - scanXZ..centerX + scanXZ) {
            val dx = x - player.x
            val dxSq = dx * dx
            for (z in centerZ - scanXZ..centerZ + scanXZ) {
                val dz = z - player.z
                if (dxSq + dz * dz > scanRadiusSq) continue

                for (y in minY..maxY) {
                    if (!isAirColumn(mutablePos, x, y, z)) continue
                    if (classifyBlock(mutablePos, x, y - 1, z) == SurroundMaterial.NONE) continue

                    val singleKind = checkSurround(mutablePos, x, y, z, SURROUND_1X1)
                    if (singleKind != null) {
                        found[HoleKey(x, y, z, 1, 1)] = singleKind
                        continue
                    }

                    var matchedDouble = false
                    if (checkDouble) {
                        if (isAirColumn(mutablePos, x + 1, y, z)) {
                            val doubleXKind = checkSurround(mutablePos, x, y, z, SURROUND_2X1_X)
                            if (doubleXKind != null) {
                                found[HoleKey(x, y, z, 2, 1)] = doubleXKind
                                matchedDouble = true
                            }
                        }
                        if (!matchedDouble && isAirColumn(mutablePos, x, y, z + 1)) {
                            val doubleZKind = checkSurround(mutablePos, x, y, z, SURROUND_1X2_Z)
                            if (doubleZKind != null) {
                                found[HoleKey(x, y, z, 1, 2)] = doubleZKind
                                matchedDouble = true
                            }
                        }
                    }

                    if (!matchedDouble && checkQuad) {
                        if (isAirColumn(mutablePos, x + 1, y, z)
                            && isAirColumn(mutablePos, x, y, z + 1)
                            && isAirColumn(mutablePos, x + 1, y, z + 1)
                        ) {
                            val quadKind = checkSurround(mutablePos, x, y, z, SURROUND_2X2)
                            if (quadKind != null) {
                                found[HoleKey(x, y, z, 2, 2)] = quadKind
                            }
                        }
                    }
                }
            }
        }
        return found
    }

    private fun SafeClientEvent.isAirColumn(mutablePos: BlockPos.MutableBlockPos, x: Int, y: Int, z: Int): Boolean {
        return world.getBlockState(mutablePos.set(x, y, z)).isAir
            && world.getBlockState(mutablePos.set(x, y + 1, z)).isAir
            && world.getBlockState(mutablePos.set(x, y + 2, z)).isAir
    }

    private fun SafeClientEvent.classifyBlock(mutablePos: BlockPos.MutableBlockPos, x: Int, y: Int, z: Int): SurroundMaterial {
        val state = world.getBlockState(mutablePos.set(x, y, z))
        if (state.isAir) return SurroundMaterial.NONE
        if (state.block == Blocks.BEDROCK) return SurroundMaterial.BEDROCK
        return if (CrystalUtils.isResistant(state)) SurroundMaterial.OBSIDIAN else SurroundMaterial.NONE
    }

    private fun SafeClientEvent.checkSurround(
        mutablePos: BlockPos.MutableBlockPos,
        x: Int,
        y: Int,
        z: Int,
        offsets: Array<IntArray>
    ): HoleKind? {
        var allBedrock = true
        for (offset in offsets) {
            when (classifyBlock(mutablePos, x + offset[0], y + offset[1], z + offset[2])) {
                SurroundMaterial.NONE -> return null
                SurroundMaterial.OBSIDIAN -> allBedrock = false
                SurroundMaterial.BEDROCK -> {}
            }
        }
        return if (allBedrock) HoleKind.BEDROCK else HoleKind.OBSIDIAN
    }

    private fun HoleEntry.color(): Color = when (kind) {
        HoleKind.BEDROCK -> bedrockColor
        HoleKind.OBSIDIAN -> obiColor
    }

    private enum class SurroundMaterial {
        NONE,
        OBSIDIAN,
        BEDROCK
    }

    private enum class HoleKind {
        BEDROCK,
        OBSIDIAN
    }

    private data class HoleKey(
        val x: Int,
        val y: Int,
        val z: Int,
        val sizeX: Int,
        val sizeZ: Int
    )

    private class HoleEntry(
        val key: HoleKey,
        var kind: HoleKind,
        var progress: Float,
        var active: Boolean
    )
}
