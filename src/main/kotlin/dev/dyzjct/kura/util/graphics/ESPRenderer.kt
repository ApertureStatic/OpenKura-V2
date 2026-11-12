package dev.dyzjct.kura.util.graphics

import dev.dyzjct.kura.system.render.graphic.Render3DEngine
import dev.dyzjct.kura.system.render.graphic.mask.DirectionMask
import dev.dyzjct.kura.util.color.ColorRGB
import net.minecraft.client.util.math.MatrixStack
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.Box
import java.awt.Color

class ESPRenderer {
    private var toRender0: MutableList<Info> = ArrayList()

    val toRender: List<Info>
        get() = toRender0

    var aFilled = 0
    var aOutline = 0
    var cOutLine: ColorRGB? = null
    var aTracer = 0
    var thickness = 2f
    var through = true
    var tracerOffset = 50

    val size: Int
        get() = toRender0.size

    fun add(pos: BlockPos, color: Color, outlineColor: Color = color) {
        add(pos, color, outlineColor, DirectionMask.ALL)
    }

    fun add(pos: BlockPos, color: ColorRGB, outlineColor: Color = Color(color.r, color.g, color.b, color.a)) {
        add(pos, color, outlineColor, DirectionMask.ALL)
    }

    fun add(pos: BlockPos, color: Color, outlineColor: Color = color, sides: Int) {
        add(Box(pos), color, outlineColor, sides)
    }

    fun add(
        pos: BlockPos, color: ColorRGB, outlineColor: Color = Color(color.r, color.g, color.b, color.a), sides: Int
    ) {
        add(Box(pos), color, outlineColor, sides)
    }

    fun add(box: Box, color: ColorRGB, outlineColor: Color = Color(color.r, color.g, color.b, color.a)) {
        add(box, color, outlineColor, DirectionMask.ALL)
    }

    fun add(box: Box, color: Color, outlineColor: Color = color) {
        add(box, ColorRGB(color), outlineColor, DirectionMask.ALL)
    }

    fun add(box: Box, color: Color, outlineColor: Color = color, sides: Int) {
        add(Info(box, ColorRGB(color), sides), outlineColor)
    }

    fun add(box: Box, color: ColorRGB, outlineColor: Color = Color(color.r, color.g, color.b, color.a), sides: Int) {
        add(Info(box, color, sides), outlineColor)
    }

    fun add(info: Info, outlineColor: Color = Color(info.color.r, info.color.g, info.color.b, info.color.a)) {
        toRender0.add(info.copy(outlineColor = ColorRGB(outlineColor)))
    }

    fun replaceAll(list: MutableList<Info>) {
        toRender0 = list
    }

    fun clear() {
        toRender0.clear()
    }

    fun render(stack: MatrixStack, clear: Boolean) {
        val filled = aFilled != 0
        val outline = aOutline != 0
        val tracer = aTracer != 0
        if (toRender0.isEmpty() || (!filled && !outline && !tracer)) return

        val camera = Render3DEngine.mc.gameRenderer.camera
        val direction = camera.rotation.transform(org.joml.Vector3f(0f, 0f, -1f))
        val tracerStart = camera.pos.add(direction.x * 0.1, direction.y * 0.1, direction.z * 0.1)
        for (info in toRender0) {
            if (filled) {
                val color = info.color
                val alpha = (aFilled * color.a / 255f).toInt()
                Render3DEngine.drawFilledBox(stack, info.box, Color(color.r, color.g, color.b, alpha.coerceIn(0, 255)), info.sides, through)
            }
            if (tracer) {
                val color = info.color
                val alpha = (aTracer * color.a / 255f).toInt().coerceIn(0, 255)
                Render3DEngine.drawLine(stack, tracerStart, info.box.center, Color(color.r, color.g, color.b, alpha), thickness, through)
            }
            if (outline) {
                val color = cOutLine ?: info.outlineColor
                val alpha = (aOutline * color.a / 255f).toInt()
                Render3DEngine.drawBoxOutline(info.box, Color(color.r, color.g, color.b, alpha.coerceIn(0, 255)), thickness, through)
            }
        }
        if (clear) clear()
    }

    data class Info(val box: Box, val color: ColorRGB, val sides: Int, val outlineColor: ColorRGB = color) {
        constructor(box: Box) : this(box, ColorRGB(255, 255, 255), DirectionMask.ALL)
        constructor(box: Box, color: ColorRGB) : this(box, color, DirectionMask.ALL)
        constructor(pos: BlockPos) : this(Box(pos), ColorRGB(255, 255, 255), DirectionMask.ALL)
        constructor(pos: BlockPos, color: ColorRGB) : this(Box(pos), color, DirectionMask.ALL)
        constructor(pos: BlockPos, color: ColorRGB, sides: Int) : this(Box(pos), color, sides)
        constructor(pos: BlockPos, color: Color) : this(Box(pos), ColorRGB(color), DirectionMask.ALL)
        constructor(pos: BlockPos, color: Color, sides: Int) : this(Box(pos), ColorRGB(color), sides)
    }
}
