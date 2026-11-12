package dev.dyzjct.kura.graphics

import com.mojang.blaze3d.systems.RenderSystem
import org.joml.Matrix4f
import org.lwjgl.opengl.GL41
import java.nio.Buffer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

object MatrixUtils {
    val matrixBuffer: FloatBuffer = ByteBuffer.allocateDirect(16 * java.lang.Float.BYTES).order(ByteOrder.nativeOrder()).asFloatBuffer()

    fun loadProjectionMatrix(): MatrixUtils {
        RenderSystem.assertOnRenderThread()
        (matrixBuffer as Buffer).clear()
        RenderSystem.getProjectionMatrix().get(matrixBuffer)
        return this
    }

    fun loadModelViewMatrix(): MatrixUtils {
        RenderSystem.assertOnRenderThread()
        (matrixBuffer as Buffer).clear()
        RenderSystem.getModelViewMatrix().get(matrixBuffer)
        return this
    }

    fun loadMatrix(matrix: Matrix4f): MatrixUtils {
        RenderSystem.assertOnRenderThread()
        matrix.get(matrixBuffer)
        return this
    }

    fun getMatrix(): Matrix4f {
        RenderSystem.assertOnRenderThread()
        return Matrix4f(matrixBuffer)
    }

    fun getMatrix(matrix: Matrix4f): Matrix4f {
        RenderSystem.assertOnRenderThread()
        (matrixBuffer as Buffer).rewind() // 确保从缓冲区开头开始读取
        matrix.set(matrixBuffer)
        return matrix
    }

    fun uploadMatrix(location: Int) {
        RenderSystem.assertOnRenderThread()
        RenderSystem.glUniformMatrix4(location, false, matrixBuffer)
    }

    fun uploadMatrix(id: Int, location: Int) {
        RenderSystem.assertOnRenderThread()
        GL41.glProgramUniformMatrix4fv(id, location, false, matrixBuffer)
    }
}
