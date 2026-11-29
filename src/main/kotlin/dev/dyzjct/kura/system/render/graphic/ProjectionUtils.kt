package dev.dyzjct.kura.system.render.graphic

import dev.dyzjct.kura.util.interfaces.MinecraftWrapper
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.world.phys.Vec3
import org.joml.Matrix4f
import org.joml.Vector4f

object ProjectionUtils : MinecraftWrapper {
    private val modelMatrix = Matrix4f()
    private val projectionMatrix = Matrix4f()

    var projectPos = Vec3.ZERO
        private set
    var camPos = Vec3.ZERO
        private set

    fun toAbsoluteScreenPos(pos: Vec3): Vec3 {
        return toScreenPos(pos, mc.window.width.toFloat(), mc.window.height.toFloat())
    }

    fun toScreenPos(pos: Vec3, width: Float, height: Float): Vec3 {
        val vector4f = transformVec3(pos)
        if (!vector4f.isFinite || vector4f.w <= 0f) return Vec3(0.0, 0.0, -1.0)

        vector4f.x = (vector4f.x + 1f) * width * 0.5f
        vector4f.y = (1f - vector4f.y) * height * 0.5f
        val posZ = if (isVisible(vector4f, width, height)) 0.0 else -1.0

        return Vec3(vector4f.x.toDouble(), vector4f.y.toDouble(), posZ)
    }

    private fun transformVec3(vec3d: Vec3): Vector4f {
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

    fun updateMatrix(camera: CameraRenderState) {
        projectionMatrix.set(camera.projectionMatrix)
        modelMatrix.set(camera.viewRotationMatrix)
        Render3DEngine.lastProjMat.set(projectionMatrix)
        Render3DEngine.lastModMat.set(modelMatrix)
        Render3DEngine.lastWorldSpaceMatrix.identity()
        projectPos = camera.pos
        camPos = projectPos
    }
}
