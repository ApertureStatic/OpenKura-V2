package dev.dyzjct.kura.system.render.pipeline

import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import com.mojang.math.Axis
import com.mojang.renderpearl.api.commands.RenderPass
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology
import com.mojang.renderpearl.api.pipeline.RenderPipeline
import dev.dyzjct.kura.event.events.render.Render3DEvent
import dev.dyzjct.kura.system.render.graphic.ProjectionUtils
import dev.dyzjct.kura.system.render.graphic.mask.DirectionMask
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionContext
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelTerrainRenderContext
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.renderer.StagedVertexBuffer
import net.minecraft.client.renderer.entity.state.AvatarRenderState
import net.minecraft.client.renderer.rendertype.RenderType
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.network.chat.Component
import net.minecraft.util.LightCoordsUtil
import net.minecraft.util.Mth
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import org.joml.Matrix4f
import org.joml.Matrix4fc
import org.joml.Vector3f
import org.joml.Vector4f
import java.awt.Color
import java.util.Optional
import java.util.OptionalDouble
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Rewritten Minecraft 26.3 Blaze3D / RenderPearl rendering pipeline.
 *
 * Follows the two-phase architecture:
 * 1. Extraction phase (LevelExtractionEvents.END_EXTRACTION): collects immutable render states.
 * 2. Preparation & Drawing phase (LevelRenderEvents.BEFORE_RENDER_PASS and END_MAIN):
 *    uploads geometry to StagedVertexBuffers and issues RenderPass drawIndexed calls.
 */
object KuraRenderPipeline {
    private val COLOR_MODULATOR = Vector4f(1f, 1f, 1f, 1f)
    private val MODEL_OFFSET = Vector3f()
    private val TEXTURE_MATRIX = Matrix4f()
    private val GEOMETRY_MATRIX = Matrix4f()

    private val filledThroughBuffer = StagedVertexBuffer({ "Kura ESP Filled Through" }, RenderType.SMALL_BUFFER_SIZE)
    private val filledDepthBuffer = StagedVertexBuffer({ "Kura ESP Filled Depth" }, RenderType.SMALL_BUFFER_SIZE)
    private val linesThroughBuffer = StagedVertexBuffer({ "Kura ESP Lines Through" }, RenderType.SMALL_BUFFER_SIZE)
    private val linesDepthBuffer = StagedVertexBuffer({ "Kura ESP Lines Depth" }, RenderType.SMALL_BUFFER_SIZE)

    private var filledThroughDraw: StagedVertexBuffer.Draw? = null
    private var filledDepthDraw: StagedVertexBuffer.Draw? = null
    private var linesThroughDraw: StagedVertexBuffer.Draw? = null
    private var linesDepthDraw: StagedVertexBuffer.Draw? = null

    private val frameKey = RenderStateDataKey.create<FrameState> { "Kura world geometry" }

    private class GeometryCollector {
        val boxes = ConcurrentLinkedQueue<BoxState>()
        val fadeBoxes = ConcurrentLinkedQueue<FadeBoxState>()
        val quads = ConcurrentLinkedQueue<QuadState>()
        val avatars = ConcurrentLinkedQueue<AvatarState>()
        val lines = ConcurrentLinkedQueue<LineState>()
        val labels = ConcurrentLinkedQueue<LabelState>()
    }

    private data class FrameState(
        val boxes: List<BoxState>,
        val fadeBoxes: List<FadeBoxState>,
        val quads: List<QuadState>,
        val avatars: List<AvatarState>,
        val lines: List<LineState>,
        val labels: List<LabelState>
    )

    private data class LabelState(val text: String, val position: Vec3, val offset: Vec3, val textOffset: Float, val color: Int)
    private data class QuadState(val positions: List<Vec3>, val startColor: Int, val endColor: Int, val through: Boolean)
    private data class AvatarState(val renderState: AvatarRenderState, val scale: Float, val color: Int, val position: Vec3)

    @Volatile
    private var collector: GeometryCollector? = null

    private var initialized = false

    private data class BoxState(
        val minX: Double,
        val minY: Double,
        val minZ: Double,
        val maxX: Double,
        val maxY: Double,
        val maxZ: Double,
        val color: Int,
        val sides: Int,
        val through: Boolean
    )

    private data class FadeBoxState(
        val minX: Double,
        val minY: Double,
        val minZ: Double,
        val maxX: Double,
        val maxY: Double,
        val maxZ: Double,
        val bottomColor: Int,
        val topColor: Int,
        val through: Boolean
    )

    private data class LineState(
        val x1: Double,
        val y1: Double,
        val z1: Double,
        val x2: Double,
        val y2: Double,
        val z2: Double,
        val color: Int,
        val through: Boolean,
        val width: Float
    )

    fun init() {
        if (initialized) return
        initialized = true
        KuraShaderPipelines.WORLD_ESP_FILLED
        LevelExtractionEvents.END_EXTRACTION.register(::onEndExtraction)
        LevelRenderEvents.COLLECT_SUBMITS.register(::submitLabels)
        LevelRenderEvents.BEFORE_RENDER_PASS.register(::onBeforeRenderPass)
        LevelRenderEvents.END_MAIN.register { context ->
            try {
                if (filledDepthDraw == null && filledThroughDraw == null && linesDepthDraw == null && linesThroughDraw == null) return@register
                val target = context.gameRenderer().mainRenderTarget()
                val color = target.colorTextureView ?: return@register
                val depth = target.depthTextureView ?: return@register
                RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                    { "Kura world overlays" }, color, Optional.empty(), depth, OptionalDouble.empty()
                ).use(::draw)
            } finally {
                endFrame()
            }
        }
    }

    fun submitFilledBox(box: AABB, color: Color, sides: Int = DirectionMask.ALL, through: Boolean = true) {
        if (sides and DirectionMask.ALL == 0 || color.alpha == 0) return
        collector?.boxes?.add(
            BoxState(box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ, color.rgb, sides, through)
        )
    }

    fun submitFadeBox(box: AABB, bottomColor: Color, topColor: Color, through: Boolean = true) {
        if (bottomColor.alpha == 0 && topColor.alpha == 0) return
        collector?.fadeBoxes?.add(
            FadeBoxState(box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ, bottomColor.rgb, topColor.rgb, through)
        )
    }

    fun submitQuad(first: Vec3, second: Vec3, third: Vec3, fourth: Vec3, startColor: Color, endColor: Color, through: Boolean) {
        if (startColor.alpha == 0 && endColor.alpha == 0) return
        collector?.quads?.add(QuadState(
            listOf(first, second, third, fourth).map { Vec3(it.x, it.y, it.z) },
            startColor.rgb, endColor.rgb, through
        ))
    }

    @JvmOverloads
    fun submitAvatar(state: AvatarRenderState, scale: Float, color: Color, position: Vec3 = Vec3(state.x, state.y, state.z)) {
        if (color.alpha != 0) collector?.avatars?.add(AvatarState(state, scale, color.rgb, position))
    }

    fun submitLine(start: Vec3, end: Vec3, color: Color, through: Boolean = true, width: Float = 1f) {
        if (color.alpha == 0 || start == end || !width.isFinite() || width <= 0f) return
        collector?.lines?.add(LineState(start.x, start.y, start.z, end.x, end.y, end.z, color.rgb, through, width))
    }

    fun submitLabel(text: String, position: Vec3, offset: Vec3, textOffset: Float, color: Color) {
        if (text.isEmpty() || color.alpha == 0) return
        collector?.labels?.add(LabelState(text,
            Vec3(position.x, position.y, position.z), Vec3(offset.x, offset.y, offset.z), textOffset, color.rgb
        ))
    }

    private fun submitLabels(context: LevelRenderContext) {
        val camera = context.levelState().cameraRenderState
        val labels = camera.getData(frameKey)?.labels ?: return
        if (labels.isEmpty()) return
        val font = Minecraft.getInstance().font
        val pose = PoseStack()
        for (label in labels) {
            pose.setIdentity()
            pose.translate(label.position.subtract(camera.pos))
            pose.rotate(camera.orientation)
            pose.translate(label.offset)
            pose.scale(0.025f, -0.025f, 0.025f)
            val text = Component.literal(label.text).visualOrderText
            context.submitNodeCollector().submitText(
                pose, label.textOffset - font.width(text) * 0.5f, 0f, text, false,
                Font.DisplayMode.SEE_THROUGH, LightCoordsUtil.FULL_BRIGHT, label.color, 0, 0
            )
        }
    }

    fun submitBoxOutline(box: AABB, color: Color, through: Boolean = true, width: Float = 1f) {
        if (color.alpha == 0 || !width.isFinite() || width <= 0f) return
        val lines = collector?.lines ?: return
        val x1 = box.minX
        val y1 = box.minY
        val z1 = box.minZ
        val x2 = box.maxX
        val y2 = box.maxY
        val z2 = box.maxZ
        val rgb = color.rgb
        fun edge(startX: Double, startY: Double, startZ: Double, endX: Double, endY: Double, endZ: Double) {
            if (startX == endX && startY == endY && startZ == endZ) return
            lines.add(LineState(startX, startY, startZ, endX, endY, endZ, rgb, through, width))
        }
        for (height in listOf(y1, y2).distinct()) {
            edge(x1, height, z1, x2, height, z1)
            edge(x2, height, z1, x2, height, z2)
            edge(x2, height, z2, x1, height, z2)
            edge(x1, height, z2, x1, height, z1)
        }
        edge(x1, y1, z1, x1, y2, z1)
        edge(x1, y1, z2, x1, y2, z2)
        edge(x2, y1, z1, x2, y2, z1)
        edge(x2, y1, z2, x2, y2, z2)
    }

    private fun onEndExtraction(context: LevelExtractionContext) {
        val camera = context.levelState().cameraRenderState
        ProjectionUtils.updateMatrix(camera)
        val frame = GeometryCollector()
        collector = frame
        try {
            Render3DEvent(PoseStack(), context.deltaTracker().getGameTimeDeltaPartialTick(true)).post()
        } finally {
            collector = null
        }
        camera.setData(frameKey, FrameState(
            frame.boxes.toList(), frame.fadeBoxes.toList(), frame.quads.toList(),
            frame.avatars.toList(), frame.lines.toList(), frame.labels.toList()
        ))
    }

    private fun onBeforeRenderPass(context: LevelTerrainRenderContext) {
        val cameraState = context.levelState().cameraRenderState
        val frame = cameraState.getData(frameKey) ?: return
        val camera = cameraState.pos

        filledThroughDraw = prepareFilledBuffer(
            filledThroughBuffer,
            KuraShaderPipelines.WORLD_ESP_FILLED,
            frame, camera,
            through = true
        )
        filledDepthDraw = prepareFilledBuffer(
            filledDepthBuffer,
            KuraShaderPipelines.WORLD_ESP_DEPTH_FILLED,
            frame, camera,
            through = false
        )
        linesThroughDraw = prepareLineBuffer(
            linesThroughBuffer,
            KuraShaderPipelines.WORLD_ESP_LINES,
            frame.lines, camera,
            through = true
        )
        linesDepthDraw = prepareLineBuffer(
            linesDepthBuffer,
            KuraShaderPipelines.WORLD_ESP_DEPTH_LINES,
            frame.lines, camera,
            through = false
        )
        RenderSystem.resizeAllAutoStorageIndexBuffers()
    }

    private fun prepareFilledBuffer(
        stagedBuffer: StagedVertexBuffer,
        pipeline: RenderPipeline,
        frame: FrameState,
        camera: Vec3,
        through: Boolean
    ): StagedVertexBuffer.Draw? {
        val hasBoxes = frame.boxes.any { it.through == through }
        val hasFade = frame.fadeBoxes.any { it.through == through }
        if (!hasBoxes && !hasFade && frame.quads.none { it.through == through } && (!through || frame.avatars.isEmpty())) return null

        val formatBinding = pipeline.getVertexFormatBinding(0) ?: return null
        val primitive = pipeline.primitiveTopology
        val draw = stagedBuffer.appendDraw(
            formatBinding,
            primitive,
            if (primitive == PrimitiveTopology.QUADS) RenderSystem.getProjectionType().vertexSorting() else null
        )
        val builder = stagedBuffer.getVertexBuilder(draw)

        for (box in frame.boxes) {
            if (box.through != through) continue
            emitBoxQuads(
                builder, GEOMETRY_MATRIX,
                (box.minX - camera.x).toFloat(), (box.minY - camera.y).toFloat(), (box.minZ - camera.z).toFloat(),
                (box.maxX - camera.x).toFloat(), (box.maxY - camera.y).toFloat(), (box.maxZ - camera.z).toFloat(),
                box.color, box.sides
            )
        }
        for (fade in frame.fadeBoxes) {
            if (fade.through != through) continue
            emitFadeBoxQuads(
                builder, GEOMETRY_MATRIX,
                (fade.minX - camera.x).toFloat(), (fade.minY - camera.y).toFloat(), (fade.minZ - camera.z).toFloat(),
                (fade.maxX - camera.x).toFloat(), (fade.maxY - camera.y).toFloat(), (fade.maxZ - camera.z).toFloat(),
                fade.bottomColor, fade.topColor
            )
        }
        for (quad in frame.quads) {
            if (quad.through != through) continue
            quad.positions.forEachIndexed { index, pos ->
                builder.addVertex((pos.x - camera.x).toFloat(), (pos.y - camera.y).toFloat(), (pos.z - camera.z).toFloat())
                    .setColor(if (index < 2) quad.startColor else quad.endColor)
            }
        }
        if (through) {
            val dispatcher = Minecraft.getInstance().entityRenderDispatcher
            val pose = PoseStack()
            for (avatar in frame.avatars) {
                val state = avatar.renderState
                val model = dispatcher.getRenderer(state).model
                pose.pushPose()
                pose.translate(avatar.position.subtract(camera))
                pose.rotateDegrees(Axis.YP, 180f - state.bodyRot)
                pose.scale(-avatar.scale, -avatar.scale, avatar.scale)
                pose.translate(0f, -1.501f, 0f)
                model.setupAnim(state)
                model.renderToBuffer(pose, builder, LightCoordsUtil.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, avatar.color)
                pose.popPose()
            }
        }

        stagedBuffer.upload()
        stagedBuffer.requestIndexCount(draw)
        return draw
    }

    private fun prepareLineBuffer(
        stagedBuffer: StagedVertexBuffer,
        pipeline: RenderPipeline,
        lines: List<LineState>,
        camera: Vec3,
        through: Boolean
    ): StagedVertexBuffer.Draw? {
        val hasLines = lines.any { it.through == through }
        if (!hasLines) return null

        val formatBinding = pipeline.getVertexFormatBinding(0) ?: return null
        val primitive = pipeline.primitiveTopology
        val draw = stagedBuffer.appendDraw(formatBinding, primitive, null)
        val builder = stagedBuffer.getVertexBuilder(draw)

        for (line in lines) {
            if (line.through != through) continue
            emitLineSegment(
                builder,
                (line.x1 - camera.x).toFloat(), (line.y1 - camera.y).toFloat(), (line.z1 - camera.z).toFloat(),
                (line.x2 - camera.x).toFloat(), (line.y2 - camera.y).toFloat(), (line.z2 - camera.z).toFloat(),
                line.color, line.width
            )
        }

        stagedBuffer.upload()
        stagedBuffer.requestIndexCount(draw)
        return draw
    }

    private fun draw(renderPass: RenderPass) {
        executeDraw(renderPass, filledDepthBuffer, filledDepthDraw, KuraShaderPipelines.WORLD_ESP_DEPTH_FILLED, "Kura Filled Depth")
        executeDraw(renderPass, linesDepthBuffer, linesDepthDraw, KuraShaderPipelines.WORLD_ESP_DEPTH_LINES, "Kura Lines Depth")
        executeDraw(renderPass, filledThroughBuffer, filledThroughDraw, KuraShaderPipelines.WORLD_ESP_FILLED, "Kura Filled Through")
        executeDraw(renderPass, linesThroughBuffer, linesThroughDraw, KuraShaderPipelines.WORLD_ESP_LINES, "Kura Lines Through")
    }

    private fun executeDraw(
        renderPass: RenderPass,
        stagedBuffer: StagedVertexBuffer,
        draw: StagedVertexBuffer.Draw?,
        pipeline: RenderPipeline,
        debugLabel: String
    ) {
        if (draw == null) return
        val info = stagedBuffer.getExecuteInfo(draw) ?: return
        val dynamicTransforms = RenderSystem.getDynamicUniforms()
            .writeTransform(RenderSystem.getModelViewMatrixCopy(), COLOR_MODULATOR, MODEL_OFFSET, TEXTURE_MATRIX)

        renderPass.pushDebugGroup { debugLabel }
        renderPass.setPipeline(RenderSystem.getCompiledPipeline(pipeline))
        RenderSystem.bindDefaultUniforms(renderPass)
        renderPass.setUniform("DynamicTransforms", dynamicTransforms)
        renderPass.setVertexBuffer(0, info.vertexBuffer().slice())
        renderPass.setIndexBuffer(info.indexBuffer(), info.indexType())
        renderPass.drawIndexed(info.indexCount(), 1, info.firstIndex(), info.baseVertex(), 0)
        renderPass.popDebugGroup()
    }

    private fun emitBoxQuads(
        buffer: VertexConsumer,
        matrix: Matrix4fc,
        minX: Float, minY: Float, minZ: Float,
        maxX: Float, maxY: Float, maxZ: Float,
        argb: Int,
        sides: Int
    ) {
        if (sides and DirectionMask.DOWN != 0) {
            buffer.addVertex(matrix, minX, minY, minZ).setColor(argb)
            buffer.addVertex(matrix, maxX, minY, minZ).setColor(argb)
            buffer.addVertex(matrix, maxX, minY, maxZ).setColor(argb)
            buffer.addVertex(matrix, minX, minY, maxZ).setColor(argb)
        }
        if (sides and DirectionMask.NORTH != 0) {
            buffer.addVertex(matrix, minX, minY, minZ).setColor(argb)
            buffer.addVertex(matrix, minX, maxY, minZ).setColor(argb)
            buffer.addVertex(matrix, maxX, maxY, minZ).setColor(argb)
            buffer.addVertex(matrix, maxX, minY, minZ).setColor(argb)
        }
        if (sides and DirectionMask.EAST != 0) {
            buffer.addVertex(matrix, maxX, minY, minZ).setColor(argb)
            buffer.addVertex(matrix, maxX, maxY, minZ).setColor(argb)
            buffer.addVertex(matrix, maxX, maxY, maxZ).setColor(argb)
            buffer.addVertex(matrix, maxX, minY, maxZ).setColor(argb)
        }
        if (sides and DirectionMask.SOUTH != 0) {
            buffer.addVertex(matrix, minX, minY, maxZ).setColor(argb)
            buffer.addVertex(matrix, maxX, minY, maxZ).setColor(argb)
            buffer.addVertex(matrix, maxX, maxY, maxZ).setColor(argb)
            buffer.addVertex(matrix, minX, maxY, maxZ).setColor(argb)
        }
        if (sides and DirectionMask.WEST != 0) {
            buffer.addVertex(matrix, minX, minY, minZ).setColor(argb)
            buffer.addVertex(matrix, minX, minY, maxZ).setColor(argb)
            buffer.addVertex(matrix, minX, maxY, maxZ).setColor(argb)
            buffer.addVertex(matrix, minX, maxY, minZ).setColor(argb)
        }
        if (sides and DirectionMask.UP != 0) {
            buffer.addVertex(matrix, minX, maxY, minZ).setColor(argb)
            buffer.addVertex(matrix, minX, maxY, maxZ).setColor(argb)
            buffer.addVertex(matrix, maxX, maxY, maxZ).setColor(argb)
            buffer.addVertex(matrix, maxX, maxY, minZ).setColor(argb)
        }
    }

    private fun emitFadeBoxQuads(
        buffer: VertexConsumer,
        matrix: Matrix4fc,
        minX: Float, minY: Float, minZ: Float,
        maxX: Float, maxY: Float, maxZ: Float,
        bottomArgb: Int,
        topArgb: Int
    ) {
        buffer.addVertex(matrix, minX, minY, minZ).setColor(bottomArgb)
        buffer.addVertex(matrix, minX, maxY, minZ).setColor(topArgb)
        buffer.addVertex(matrix, maxX, maxY, minZ).setColor(topArgb)
        buffer.addVertex(matrix, maxX, minY, minZ).setColor(bottomArgb)

        buffer.addVertex(matrix, maxX, minY, minZ).setColor(bottomArgb)
        buffer.addVertex(matrix, maxX, maxY, minZ).setColor(topArgb)
        buffer.addVertex(matrix, maxX, maxY, maxZ).setColor(topArgb)
        buffer.addVertex(matrix, maxX, minY, maxZ).setColor(bottomArgb)

        buffer.addVertex(matrix, minX, minY, maxZ).setColor(bottomArgb)
        buffer.addVertex(matrix, maxX, minY, maxZ).setColor(bottomArgb)
        buffer.addVertex(matrix, maxX, maxY, maxZ).setColor(topArgb)
        buffer.addVertex(matrix, minX, maxY, maxZ).setColor(topArgb)

        buffer.addVertex(matrix, minX, minY, minZ).setColor(bottomArgb)
        buffer.addVertex(matrix, minX, minY, maxZ).setColor(bottomArgb)
        buffer.addVertex(matrix, minX, maxY, maxZ).setColor(topArgb)
        buffer.addVertex(matrix, minX, maxY, minZ).setColor(topArgb)

        buffer.addVertex(matrix, minX, maxY, minZ).setColor(topArgb)
        buffer.addVertex(matrix, minX, maxY, maxZ).setColor(topArgb)
        buffer.addVertex(matrix, maxX, maxY, maxZ).setColor(topArgb)
        buffer.addVertex(matrix, maxX, maxY, minZ).setColor(topArgb)
    }

    private fun emitLineSegment(
        buffer: VertexConsumer,
        x1: Float, y1: Float, z1: Float,
        x2: Float, y2: Float, z2: Float,
        argb: Int,
        width: Float
    ) {
        val dx = x2 - x1
        val dy = y2 - y1
        val dz = z2 - z1
        val len = Mth.sqrt(dx * dx + dy * dy + dz * dz)
        val nx = if (len > 0f) dx / len else 0f
        val ny = if (len > 0f) dy / len else 1f
        val nz = if (len > 0f) dz / len else 0f
        buffer.addVertex(x1, y1, z1).setColor(argb).setNormal(nx, ny, nz).setLineWidth(width)
        buffer.addVertex(x2, y2, z2).setColor(argb).setNormal(nx, ny, nz).setLineWidth(width)
    }

    private fun endFrame() {
        filledThroughDraw = null
        filledDepthDraw = null
        linesThroughDraw = null
        linesDepthDraw = null
        filledThroughBuffer.endDraw()
        filledDepthBuffer.endDraw()
        linesThroughBuffer.endDraw()
        linesDepthBuffer.endDraw()
        filledThroughBuffer.endFrame()
        filledDepthBuffer.endFrame()
        linesThroughBuffer.endFrame()
        linesDepthBuffer.endFrame()
    }

    fun close() {
        filledThroughBuffer.close()
        filledDepthBuffer.close()
        linesThroughBuffer.close()
        linesDepthBuffer.close()
    }
}
