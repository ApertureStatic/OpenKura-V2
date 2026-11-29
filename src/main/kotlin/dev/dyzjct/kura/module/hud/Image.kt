package dev.dyzjct.kura.module.hud

import net.minecraft.client.renderer.RenderPipelines
import dev.dyzjct.kura.KuraIdentifier
import dev.dyzjct.kura.gui.clickgui.ClickGuiScreen
import dev.dyzjct.kura.gui.clickgui.HudEditorScreen
import dev.dyzjct.kura.gui.clickgui.render.DrawScope
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.HUDModule
import dev.dyzjct.kura.system.render.m3.SpringSpec
import dev.dyzjct.kura.system.render.m3.SpringValue
import dev.dyzjct.kura.util.chat.ChatUtil
import net.minecraft.client.gui.GuiGraphicsExtractor

object Image : HUDModule(name = "Image", langName = "二次元小图片", category = Category.HUD, x = 420f, y = 80f) {
    val mode = msetting("Mode", Mode.Rimuru)
    private val scale by fsetting("Scale", 0.55f, 0.1f, 2.0f)
    private val animation by msetting("AnimationType", AnimationType.Center)

    var startTime = System.currentTimeMillis()
    private val progressSpring = SpringValue(0f, { SpringSpec.spatialDefault() }, epsilon = 0.002f)

    override fun prepareEditorLayout() {
        width = (302f * scale).coerceAtLeast(24f)
        height = (460f * scale).coerceAtLeast(24f)
    }

    override fun onRender(context: GuiGraphicsExtractor) {
        val visible = mc.gui.screen() is ClickGuiScreen || mc.gui.screen() is HudEditorScreen
        renderImage(context, visible)
    }

    override fun DrawScope.renderEditorPreview(mouseX: Float, mouseY: Float) {
        renderImage(context, visible = true)
    }

    private fun renderImage(context: GuiGraphicsExtractor, visible: Boolean) {
        val img = when (mode.value) {
            Mode.Rimuru -> rimuru
            Mode.Arona -> arona
            Mode.Roxy -> roxy
            Mode.Mahiru -> mahiru
            Mode.Gura -> gura
            Mode.Mikoto -> mikoto
            Mode.Miku -> miku
            Mode.Ayachinene -> ayachinene
            else -> mahiro
        }
        try {
            val progress = progressSpring.animateTo(if (visible) 1f else 0f).coerceIn(0f, 1.12f)
            prepareEditorLayout()
            if (progress > 0.01f && scale > 0f) {
                val drawW = (width * progress).coerceAtLeast(1f)
                val drawH = (height * progress).coerceAtLeast(1f)
                val animationX = when (animation) {
                    AnimationType.Center -> x + (width - drawW) * 0.5f
                    AnimationType.TopLeft, AnimationType.DownLeft -> x
                    else -> x + (width - drawW)
                }
                val animationY = when (animation) {
                    AnimationType.Center -> y + (height - drawH) * 0.5f
                    AnimationType.TopLeft, AnimationType.TopRight -> y
                    else -> y + (height - drawH)
                }
                context.blit(
                    RenderPipelines.GUI_TEXTURED,
                    img,
                    animationX.toInt(),
                    animationY.toInt(),
                    0f,
                    0f,
                    drawW.toInt().coerceAtLeast(1),
                    drawH.toInt().coerceAtLeast(1),
                    drawW.toInt().coerceAtLeast(1),
                    drawH.toInt().coerceAtLeast(1)
                )
            }
        } catch (e: Exception) {
            ChatUtil.sendNoSpamMessage("Image failed!!")
        }
    }

    private val rimuru = KuraIdentifier("textures/rimuru.png")
    private val arona = KuraIdentifier("textures/arona.png")
    private val mahiro = KuraIdentifier("textures/mahiro.png")
    private val mahiru = KuraIdentifier("textures/mahiru.png")
    private val roxy = KuraIdentifier("textures/roxy.png")
    private val gura = KuraIdentifier("textures/gura.png")
    private val mikoto = KuraIdentifier("textures/mikoto.png")
    private val ayachinene = KuraIdentifier("textures/ayachinene.png")
    private val miku = KuraIdentifier("textures/miku.png")

    @Suppress("UNUSED")
    enum class Mode {
        Rimuru, Arona, Mahiro, Roxy, Mahiru, Gura, Mikoto, Miku, Ayachinene
    }

    @Suppress("UNUSED")
    enum class AnimationType {
        TopLeft, TopRight, DownLeft, DownRight, Center
    }
}
