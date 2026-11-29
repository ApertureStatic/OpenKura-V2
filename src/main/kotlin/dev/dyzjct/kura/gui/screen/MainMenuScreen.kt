package dev.dyzjct.kura.gui.screen

import dev.dyzjct.kura.Kura
import dev.dyzjct.kura.KuraIdentifier
import dev.dyzjct.kura.module.modules.client.MainMenu
import dev.dyzjct.kura.system.render.graphic.Render2DEngine
import dev.dyzjct.kura.system.render.newfont.FontRenderers
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.renderer.RenderPipelines
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen
import net.minecraft.client.gui.screens.options.OptionsScreen
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen
import net.minecraft.network.chat.Component
import com.mojang.blaze3d.Blaze3D
import net.minecraft.util.Mth
import java.awt.Color
import java.net.URI
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

class MainMenuScreen : Screen(Component.literal(Kura.MOD_NAME + "-menu")) {
    private val mc = Minecraft.getInstance()

    private val buttonWidth = 80
    private val buttonHeight = 16

    private var lastCharTime: Long = 0
    private var pauseStartTime: Long = 0

    // Animation
    private val buttonAnimations: MutableMap<String, ButtonAnimation> = HashMap()
    private var isFirstRender = true
    private var titleAlpha = 0.0f
    private var openTime: Long = 0


    private class ButtonAnimation(var targetX: Float, var targetY: Float, var startX: Float, var startY: Float) {
        var hoverAlpha: Float = 0.0f
        var lastHoverTime: Long = System.currentTimeMillis()
        var isHovering: Boolean = false
    }


    override fun init() {
        super.init()

        openTime = System.currentTimeMillis()
        titleAlpha = 0.0f
        lastCharTime = System.currentTimeMillis()
        pauseStartTime = System.currentTimeMillis()

        buttonAnimations["Singleplayer"] =
            ButtonAnimation(width / 2f - buttonWidth - 2, height / 2f, -buttonWidth.toFloat(), height / 2f)
        buttonAnimations["Multiplayer"] =
            ButtonAnimation(width / 2f, height / 2f, width / 2f, (height + buttonHeight).toFloat())
        buttonAnimations["Game Settings"] =
            ButtonAnimation(width / 2f + buttonWidth + 2, height / 2f, (width + buttonWidth).toFloat(), height / 2f)
        buttonAnimations["Quit Game"] = ButtonAnimation(
            width - buttonWidth / 2f - 2,
            (height - buttonHeight - 2).toFloat(),
            (width + buttonWidth).toFloat(),
            (height - buttonHeight - 2).toFloat()
        )
    }

    override fun isPauseScreen(): Boolean {
        return false
    }

    override fun shouldCloseOnEsc(): Boolean {
        return false
    }

    override fun extractRenderState(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        if (isFirstRender) {
            openTime = System.currentTimeMillis()
            isFirstRender = false
        }

        val matrices = context.pose()
        val animProgress = animationProgress
        val imageTint = ((255 * min(0.3f, animProgress)).toInt() shl 24) or 0xFFFFFF

        titleAlpha = min(1.0, (animProgress * 2.0f).toDouble()).toFloat()
        val textAlpha = min(1.0, (animProgress * 1.5f).toDouble()).toFloat()
        // 背景
        context.pose().pushMatrix()
        context.blit(RenderPipelines.GUI_TEXTURED, MainMenu.getBackground(), 0, 0, 0f, 0f, width, height, width, height, imageTint)
        context.pose().popMatrix()

        for (i in 0..<width) {
            val color: Color = getRainbow(2L, 0.7f, 1.0f, 255, i * 5L)
            Render2DEngine.renderQuad(matrices, i.toFloat(), 0F, i + 1F, 1F, color.rgb, color.rgb, color.rgb, color.rgb)
        }

        val titleColor: Color = getRainbow(2L, 0.5f, 1.0f, (255 * titleAlpha).toInt(), width / 2 * 5L)

        context.pose().pushMatrix()
        fun draw() {
            context.blit(RenderPipelines.GUI_TEXTURED,
                KuraIdentifier("textures/button.png"),
                (width / 2) - 140,
                (height / 2) - 75,
                0f,
                0f,
                280,
                140,
                280,
                140, imageTint
            )
        }
        draw()
        context.pose().popMatrix()

        context.pose().pushMatrix()
        context.blit(RenderPipelines.GUI_TEXTURED,
            KuraIdentifier("logo/logo.png"),
            width / 2 - 52 - 2, height / 2 - 51,
            0f, 0f,
            50, 50,
            50, 50, imageTint
        )
        context.pose().popMatrix()
        FontRenderers.jbMono.drawString(
            context.pose(),
            "ura",
            width / 2f - FontRenderers.jbMono.getStringWidth("Kura") / 2 + 28 - 2,
            height / 2f - FontRenderers.jbMono.getFontHeight("Kura") + 5,
            titleColor.rgb
        )

        val date = SimpleDateFormat("MM/dd/yy").format(Date()) + " " + SimpleDateFormat("hh:mm a", Locale.US).format(
            Date()
        )
        val timeColor = Color(Color.GRAY.red, Color.GRAY.green, Color.GRAY.blue, (255 * textAlpha).toInt())
        drawText(context, date, width / 2f - FontRenderers.default.getStringWidth(date) / 2f, 6f, 1f, timeColor)

        val versionColor = Color(Color.GRAY.red, Color.GRAY.green, Color.GRAY.blue, (255 * textAlpha).toInt())
        drawText(
            context,
            Kura.MOD_NAME + " " + Kura.VERSION + "-mc" + net.minecraft.SharedConstants.getCurrentVersion().name() + ".",
            2f,
            height - FontRenderers.default.getFontHeight("Kura") - 1,
            1f,
            versionColor
        )

        drawAnimatedButton(context, "Singleplayer", mouseX, mouseY, animProgress)
        drawAnimatedButton(context, "Multiplayer", mouseX, mouseY, animProgress)
        drawAnimatedButton(context, "Game Settings", mouseX, mouseY, animProgress)
        drawAnimatedButton(context, "Quit Game", mouseX, mouseY, animProgress)

        drawClientStatus(context, textAlpha)
        updateHoverStates(mouseX, mouseY)
    }

    private val animationProgress: Float
        get() {
            val elapsed = (System.currentTimeMillis() - openTime).toFloat()
            return min(1.0, (elapsed / ANIMATION_DURATION).toDouble()).toFloat()
        }

    private fun drawAnimatedButton(context: GuiGraphicsExtractor, text: String, mouseX: Int, mouseY: Int, animProgress: Float) {
        val anim = buttonAnimations[text] ?: return

        val progress = easeOutCubic(animProgress)
        val currentX = anim.startX + (anim.targetX - anim.startX) * progress
        val currentY = anim.startY + (anim.targetY - anim.startY) * progress

        val currentTime = System.currentTimeMillis()
        val hoverDelta = (currentTime - anim.lastHoverTime) / 200.0f // 200ms transition
        anim.lastHoverTime = currentTime

        if (anim.isHovering) {
            anim.hoverAlpha = min(1.0, (anim.hoverAlpha + hoverDelta).toDouble()).toFloat()
        } else {
            anim.hoverAlpha = max(0.0, (anim.hoverAlpha - hoverDelta).toDouble()).toFloat()
        }

        val bgColor = Color(0, 0, 0, 100 + (30 * anim.hoverAlpha).toInt())
        val textColor = Color(
            Color.GRAY.red + ((Color.WHITE.red - Color.GRAY.red) * anim.hoverAlpha).toInt(),
            Color.GRAY.green + ((Color.WHITE.green - Color.GRAY.green) * anim.hoverAlpha).toInt(),
            Color.GRAY.blue + ((Color.WHITE.blue - Color.GRAY.blue) * anim.hoverAlpha).toInt(),
            255
        )

        Render2DEngine.renderQuad(
            context.pose(),
            currentX - buttonWidth / 2f,
            currentY,
            currentX + buttonWidth / 2f,
            currentY + buttonHeight,
            bgColor.rgb,
            bgColor.rgb,
            bgColor.rgb,
            bgColor.rgb
        )
        drawText(context, text, currentX - FontRenderers.default.getStringWidth(text) / 2f, currentY + 6, 1f, textColor)
    }

    private fun updateHoverStates(mouseX: Int, mouseY: Int) {
        for ((_, anim) in buttonAnimations) {
            anim.isHovering =
                isHoveringButton(anim.targetX.toDouble(), anim.targetY.toDouble(), mouseX.toDouble(), mouseY.toDouble())
        }
    }

    private fun easeOutCubic(x: Float): Float {
        return 1 - (1 - x).toDouble().pow(3.0).toFloat()
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        val mouseX = event.x()
        val mouseY = event.y()
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            if (width / 2f - FontRenderers.default.getStringWidth("Kura") <= mouseX && height / 2f - FontRenderers.default.getFontHeight(
                    "Kura"
                ) * 2 - 5 <= mouseY && width / 2f + FontRenderers.default.getStringWidth(
                    "Kura"
                ) > mouseX && height / 2f - 5 > mouseY
            ) {
                try {
                    Blaze3D.openUri(URI("https://youtu.be/INE4RacaApQ?si=ShQU8VjfpgdxW8nb"))
                } catch (ignored: Exception) {
                }
                playClickSound()
            }

            val singleplayerAnim = buttonAnimations["Singleplayer"]
            if (singleplayerAnim != null && isHoveringButton(
                    singleplayerAnim.targetX.toDouble(),
                    singleplayerAnim.targetY.toDouble(),
                    mouseX,
                    mouseY
                )
            ) {
                mc.gui.setScreen(SelectWorldScreen(this))
                playClickSound()
            }

            val multiplayerAnim = buttonAnimations["Multiplayer"]
            if (multiplayerAnim != null && isHoveringButton(
                    multiplayerAnim.targetX.toDouble(),
                    multiplayerAnim.targetY.toDouble(),
                    mouseX,
                    mouseY
                )
            ) {
                mc.gui.setScreen(JoinMultiplayerScreen(this))
                playClickSound()
            }

            val settingsAnim = buttonAnimations["Game Settings"]
            if (settingsAnim != null && isHoveringButton(
                    settingsAnim.targetX.toDouble(),
                    settingsAnim.targetY.toDouble(),
                    mouseX,
                    mouseY
                )
            ) {
                mc.gui.setScreen(OptionsScreen(this, mc.options))
                playClickSound()
            }

            val quitAnim = buttonAnimations["Quit Game"]
            if (quitAnim != null && isHoveringButton(
                    quitAnim.targetX.toDouble(),
                    quitAnim.targetY.toDouble(),
                    mouseX,
                    mouseY
                )
            ) {
                mc.stop()
                playClickSound()
            }
        }

        return super.mouseClicked(event, doubleClick)
    }

    private fun drawClientStatus(context: GuiGraphicsExtractor, alpha: Float) {
        var primaryText = ""
        var secondaryText = ""
        var baseColor = Color.WHITE

        if (primaryText.isEmpty()) return

        val color = Color(baseColor.red, baseColor.green, baseColor.blue, (baseColor.alpha * alpha).toInt())

        if (!secondaryText.isEmpty()) drawText(
            context,
            secondaryText,
            width / 2f - FontRenderers.default.getStringWidth(secondaryText) / 2f,
            (height - 30).toFloat(),
            1f,
            color
        )
        drawText(
            context,
            primaryText,
            width / 2f - FontRenderers.default.getStringWidth(primaryText) / 2f,
            (height - 20).toFloat(),
            1f,
            color
        )
    }

    fun isHoveringButton(x: Double, y: Double, mouseX: Double, mouseY: Double): Boolean {
        return x - buttonWidth / 2f <= mouseX && y <= mouseY && x + buttonWidth / 2f > mouseX && y + buttonHeight > mouseY
    }

    private fun drawText(context: GuiGraphicsExtractor, text: String, x: Float, y: Float, scale: Float, color: Color) {
        context.pose().pushMatrix()
        context.pose().translate(x, y)
        context.pose().scale(scale, scale)
        FontRenderers.default.drawString(context.pose(), text, 0.0, 0.0, color.rgb)
        context.pose().popMatrix()
    }

    private fun playClickSound() {
//        mc.getSoundManager().play(PositionedSoundInstance.master(SoundEvent.UI_BUTTON_CLICK, 1.0f))
    }

    companion object {
        private const val ANIMATION_DURATION = 800.0f
    }

    fun getRainbow(speed: Long, saturation: Float, brightness: Float, alpha: Int, index: Long): Color {
        var speed = speed
        speed = Mth.clamp(speed, 1, 20)

        val hue =
            ((System.currentTimeMillis() + index) % (10500 - (500 * speed))) / (10500.0f - (500.0f * speed.toFloat()))
        val color = Color(
            Color.HSBtoRGB(
                Mth.clamp(hue, 0.0f, 1.0f),
                Mth.clamp(saturation, 0.0f, 1.0f),
                Mth.clamp(brightness, 0.0f, 1.0f)
            )
        )

        return Color(color.red, color.green, color.blue, alpha)
    }

}
