package dev.dyzjct.kura.system.render.pipeline

import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.renderpearl.api.GpuFormat
import com.mojang.renderpearl.api.pipeline.BlendFunction
import com.mojang.renderpearl.api.pipeline.ColorTargetState
import com.mojang.renderpearl.api.pipeline.DepthStencilState
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology
import com.mojang.renderpearl.api.pipeline.RenderPipeline
import com.mojang.renderpearl.api.vertex.VertexFormat
import net.minecraft.client.renderer.BindGroupLayouts
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.resources.Identifier
import java.util.Optional

/**
 * Custom Blaze3D / RenderPearl shader pipelines for Minecraft 26.3.
 */
object KuraShaderPipelines {
    private fun kuraId(path: String): Identifier = Identifier.fromNamespaceAndPath("kura", path)
    private val readOnlyDepth = DepthStencilState(DepthStencilState.DEFAULT.depthTest(), false)
    private val translucent = ColorTargetState(BlendFunction.TRANSLUCENT)

    val GUI_PARTICLES: RenderPipeline = RenderPipelines.register(
        RenderPipeline.builder()
            .withLocation(kuraId("pipeline/gui_particles"))
            .withVertexShader(kuraId("core/kura_gui_particles"))
            .withFragmentShader(kuraId("core/kura_gui_particles"))
            .withBindGroupLayout(BindGroupLayouts.GLOBALS)
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
            .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withColorTargetState(translucent)
            .withDepthStencilState(Optional.empty())
            .withCull(false)
            .build()
    )

    val GUI_SDF_ROUND: RenderPipeline = RenderPipelines.register(
        RenderPipeline.builder()
            .withLocation(kuraId("pipeline/gui_sdf_round"))
            .withVertexShader(kuraId("core/kura_sdf_round"))
            .withFragmentShader(kuraId("core/kura_sdf_round"))
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
            .withVertexBinding(0, VertexFormat.builder(0)
                .addAttribute(DefaultVertexFormat.POSITION_SEMANTIC_NAME, GpuFormat.RGB32_FLOAT)
                .addAttribute(DefaultVertexFormat.COLOR_SEMANTIC_NAME, GpuFormat.RGBA8_UNORM)
                .addAttribute(DefaultVertexFormat.UV0_SEMANTIC_NAME, GpuFormat.RG32_FLOAT)
                .addAttribute(DefaultVertexFormat.UV1_SEMANTIC_NAME, GpuFormat.RG16_UINT)
                .addAttribute(DefaultVertexFormat.UV2_SEMANTIC_NAME, GpuFormat.RG16_FLOAT)
                .addAttribute(DefaultVertexFormat.UV3_SEMANTIC_NAME, GpuFormat.RG32_FLOAT)
                .addAttribute(DefaultVertexFormat.LINE_WIDTH_SEMANTIC_NAME, GpuFormat.R32_FLOAT)
                .build())
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withColorTargetState(translucent)
            .withDepthStencilState(Optional.empty())
            .withCull(false)
            .build()
    )

    val WORLD_ESP_FILLED: RenderPipeline = RenderPipelines.register(
        RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
            .withLocation(kuraId("pipeline/world_esp_filled"))
            .withVertexShader(kuraId("core/kura_world_esp"))
            .withFragmentShader(kuraId("core/kura_world_esp"))
            .withDepthStencilState(Optional.empty())
            .build()
    )

    val WORLD_ESP_DEPTH_FILLED: RenderPipeline = RenderPipelines.register(
        RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
            .withLocation(kuraId("pipeline/world_esp_depth_filled"))
            .withVertexShader(kuraId("core/kura_world_esp"))
            .withFragmentShader(kuraId("core/kura_world_esp"))
            .withDepthStencilState(readOnlyDepth)
            .build()
    )

    val WORLD_ESP_LINES: RenderPipeline = RenderPipelines.register(
        RenderPipeline.builder(RenderPipelines.LINES_SNIPPET)
            .withLocation(kuraId("pipeline/world_esp_lines"))
            .withVertexShader(kuraId("core/kura_esp_lines"))
            .withFragmentShader(kuraId("core/kura_esp_lines"))
            .withColorTargetState(translucent)
            .withDepthStencilState(Optional.empty())
            .build()
    )

    val WORLD_ESP_DEPTH_LINES: RenderPipeline = RenderPipelines.register(
        RenderPipeline.builder(RenderPipelines.LINES_SNIPPET)
            .withLocation(kuraId("pipeline/world_esp_depth_lines"))
            .withVertexShader(kuraId("core/kura_esp_lines"))
            .withFragmentShader(kuraId("core/kura_esp_lines"))
            .withColorTargetState(translucent)
            .withDepthStencilState(readOnlyDepth)
            .build()
    )
}
