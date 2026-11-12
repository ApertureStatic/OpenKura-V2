package dev.dyzjct.kura.module.hud

import dev.dyzjct.kura.KuraIdentifier
import dev.dyzjct.kura.util.chat.ChatUtil
import com.mojang.blaze3d.systems.RenderSystem
import dev.dyzjct.kura.gui.clickgui.ClickGuiScreen
import dev.dyzjct.kura.gui.clickgui.HudEditorScreen
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.HUDModule
import dev.dyzjct.kura.module.modules.client.UiSetting
import dev.dyzjct.kura.module.modules.client.UiSetting.Theme
import dev.dyzjct.kura.module.modules.client.UiSetting.theme
import dev.dyzjct.kura.util.animation.Easing
import net.minecraft.client.gui.DrawContext
import java.awt.Color

object Image : HUDModule(name = "Image", langName = "二次元小图片", category = Category.HUD, x = 150f, y = 150f) {
    val mode = msetting("Mode", Mode.Rimuru)
    private val scale by fsetting("Scale", 1.0f, 0.0f, 2.0f)
    private val animation by msetting("AnimationType", AnimationType.Center)

    var startTime = System.currentTimeMillis()

    override fun onRender(context: DrawContext) {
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
        val blend = org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_BLEND)
        try {
            val progress =
                if (mc.currentScreen is ClickGuiScreen || mc.currentScreen is HudEditorScreen) Easing.IN_QUAD.inc(
                    Easing.toDelta(
                        startTime,
                        UiSetting.animationLength
                    )
                ) else Easing.IN_QUAD.dec(Easing.toDelta(startTime, UiSetting.animationLength))
            if (progress > 0.0f && scale > 0f) {
                RenderSystem.enableBlend()
                RenderSystem.defaultBlendFunc()
                width = 302f * scale
                height = 460f * scale
                val animationX =
                    if (animation == AnimationType.Center) x + ((width - width * progress) / 2) else if (animation == AnimationType.TopLeft || animation == AnimationType.DownLeft) x else x + (width - width * progress)
                val animationY =
                    if (animation == AnimationType.Center) y + ((height - height * progress) / 2) else if (animation == AnimationType.TopLeft || animation == AnimationType.TopRight) y else y + (height - height * progress)
                context.drawTexture(
                    img,
                    animationX.toInt(),
                    animationY.toInt(),
                    0F,
                    0F,
                    (width * progress).toInt().coerceAtLeast(1),
                    (height * progress).toInt().coerceAtLeast(1),
                    (width * progress).toInt().coerceAtLeast(1),
                    (height * progress).toInt().coerceAtLeast(1)
                )
                RenderSystem.disableBlend()
            }
        } catch (e: Exception) {
            ChatUtil.sendNoSpamMessage("Image failed!!")
        } finally {
            if (blend) RenderSystem.enableBlend() else RenderSystem.disableBlend()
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