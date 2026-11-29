package dev.dyzjct.kura.system.render.shader

import com.mojang.renderpearl.api.pipeline.RenderPipeline
import dev.dyzjct.kura.system.render.pipeline.KuraShaderPipelines
import net.minecraft.resources.Identifier

/**
 * 26.3 Blaze3D / RenderPearl pipeline wrapper replacing legacy ShaderProgram.
 */
open class GlProgram(val id: Identifier) {
    open val pipeline: RenderPipeline
        get() = KuraShaderPipelines.WORLD_ESP_FILLED

    protected open fun setup() {}
}
