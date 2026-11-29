package dev.dyzjct.kura.graphics

import com.mojang.blaze3d.systems.RenderSystem
import org.joml.Matrix4f
import org.lwjgl.BufferUtils
import java.nio.FloatBuffer

object MatrixUtils {
    val matrixBuffer: FloatBuffer = BufferUtils.createFloatBuffer(16)
    private val currentMatrix = Matrix4f()

    fun loadProjectionMatrix(): MatrixUtils {
        currentMatrix.identity()
        return this
    }

    fun loadModelViewMatrix(): MatrixUtils {
        currentMatrix.set(RenderSystem.getModelViewMatrixCopy())
        return this
    }

    fun loadMatrix(matrix: Matrix4f): MatrixUtils {
        currentMatrix.set(matrix)
        return this
    }

    fun getMatrix(): Matrix4f = Matrix4f(currentMatrix)

    fun uploadMatrix(programId: Int, location: Int) {}
}
