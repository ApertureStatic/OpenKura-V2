package dev.dyzjct.kura.graphics.shaders

import dev.dyzjct.kura.KuraIdentifier
import dev.dyzjct.kura.graphics.GLObject
import dev.dyzjct.kura.util.color.ColorRGB
import dev.dyzjct.kura.util.interfaces.Helper
import org.joml.Matrix4f

/**
 * Legacy Shader compatibility stub for Minecraft 26.3.
 * Direct GL20 shader compilation is replaced by RenderPipeline (see KuraShaderPipelines).
 */
open class Shader(val vertShaderId: KuraIdentifier, val fragShaderId: KuraIdentifier) : GLObject, Helper {
    final override val id: Int = 0

    override fun bind() {}
    override fun unbind() {}
    override fun destroy() {}

    fun set(name: String, v: Boolean) {}
    fun set(name: String, v: Int) {}
    fun set(name: String, v: Double) {}
    fun set(name: String, v1: Double, v2: Double) {}
    fun set(name: String, color: ColorRGB) {}
    fun set(name: String, mat: Matrix4f) {}
}
