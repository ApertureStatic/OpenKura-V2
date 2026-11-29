package dev.dyzjct.kura.graphics.shaders

import dev.dyzjct.kura.KuraIdentifier
import org.joml.Matrix4f
import java.nio.FloatBuffer

open class DrawShader(vertShaderPath: KuraIdentifier, fragShaderPath: KuraIdentifier) : Shader(vertShaderPath, fragShaderPath) {
    fun updateMatrix() {}
    fun updateProjectionMatrix() {}
    fun updateProjectionMatrix(matrix: Matrix4f) {}
    fun uploadProjectionMatrix(buffer: FloatBuffer) {}
    fun updateModelViewMatrix() {}
    fun updateModelViewMatrix(matrix: Matrix4f) {}
    fun uploadModelViewMatrix(buffer: FloatBuffer) {}
}
