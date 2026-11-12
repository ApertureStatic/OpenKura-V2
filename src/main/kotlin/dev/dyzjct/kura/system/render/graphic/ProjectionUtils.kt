package dev.dyzjct.kura.system.render.graphic

import dev.dyzjct.kura.util.interfaces.MinecraftWrapper
import net.minecraft.util.math.Vec3d
import org.joml.Matrix4f
import org.joml.Vector4f

object ProjectionUtils : MinecraftWrapper {
    private val modelMatrix = Matrix4f()
    private val projectionMatrix = Matrix4f()

    var projectPos = Vec3d.ZERO
        private set
    var camPos = Vec3d.ZERO
        private set

    fun toAbsoluteScreenPos(pos: Vec3d): Vec3d {
        return toScreenPos(pos, mc.window.framebufferWidth.toFloat(), mc.window.framebufferHeight.toFloat())
    }

    fun toScreenPos(pos: Vec3d, width: Float, height: Float): Vec3d {
        val vector4f = transformVec3(pos)
        if (!vector4f.isFinite || vector4f.w <= 0f) return Vec3d(0.0, 0.0, -1.0)

        vector4f.x = (vector4f.x + 1f) * width * 0.5f
        vector4f.y = (1f - vector4f.y) * height * 0.5f
        val posZ = if (isVisible(vector4f, width, height)) 0.0 else -1.0

        return Vec3d(vector4f.x.toDouble(), vector4f.y.toDouble(), posZ)
    }

    private fun transformVec3(vec3d: Vec3d): Vector4f {
        // 计算相对于相机的相对坐标
        val relativeX = (vec3d.x - projectPos.x).toFloat()
        val relativeY = (vec3d.y - projectPos.y).toFloat()
        val relativeZ = (vec3d.z - projectPos.z).toFloat()

        val vector4f = Vector4f(relativeX, relativeY, relativeZ, 1.0f)

        // 使用 JOML 内置方法替代 transformVec4
        modelMatrix.transform(vector4f)
        projectionMatrix.transform(vector4f)

        if (vector4f.w > 0f) {
            val invert = 1.0f / vector4f.w
            vector4f.x *= invert
            vector4f.y *= invert
            vector4f.z *= invert
        }

        return vector4f
    }

    private fun isVisible(vector4f: Vector4f, width: Float, height: Float): Boolean {
        return vector4f.x in 0.0f..width && vector4f.y in 0.0f..height && vector4f.z in -1f..1f
    }

    fun updateMatrix() {
        projectionMatrix.set(Render3DEngine.lastProjMat)
        modelMatrix.set(Render3DEngine.lastModMat).mul(Render3DEngine.lastWorldSpaceMatrix)
        projectPos = mc.gameRenderer.camera.pos
        camPos = projectPos
    }
}
