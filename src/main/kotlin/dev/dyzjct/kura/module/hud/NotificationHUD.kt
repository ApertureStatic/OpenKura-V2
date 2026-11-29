package dev.dyzjct.kura.module.hud

import dev.dyzjct.kura.gui.clickgui.render.DrawScope
import dev.dyzjct.kura.manager.NotificationManager
import dev.dyzjct.kura.module.HUDModule
import dev.dyzjct.kura.module.modules.client.ClickGui
import dev.dyzjct.kura.module.modules.client.UiSetting
import dev.dyzjct.kura.module.modules.client.UiSetting.theme
import dev.dyzjct.kura.system.render.graphic.Render2DEngine
import dev.dyzjct.kura.system.render.m3.M3Shapes
import dev.dyzjct.kura.system.render.newfont.FontAdapter
import dev.dyzjct.kura.system.render.newfont.FontRenderers
import dev.dyzjct.kura.util.chat.ChatUtil
import net.minecraft.client.gui.GuiGraphicsExtractor
import java.awt.Color
import kotlin.math.PI

object NotificationHUD : HUDModule(
    name = "NotificationHUD", langName = "通知界面", x = 360f, y = 260f
) {
    private const val DEFAULT_WIDTH = 198f
    private const val CARD_HEIGHT = 27f
    private const val CARD_PADDING_RIGHT = 10f
    private const val BADGE_AREA_WIDTH = 24f
    private const val MIN_CARD_WIDTH = 104f
    private const val ROW_GAP = 5f
    private const val MAX_SLIDE_DISTANCE = 48f

    private val mode by msetting("Mode", NoticeMode.Pill)
    private val interval by isetting("Interval", 0, 0, 20)
    val duration by isetting("Duration", 2200, 500, 10000)
    val animationLength by isetting("AnimationLength", 260, 50, 1000)
    private val customBg by bsetting("CustomBg", false)
    private val color by csetting("MainColor", Color(26, 22, 34, 215)).isTrue { customBg }
    private val doubleColorSetting by csetting(
        "DoubleColor",
        Color(168, 228, 172)
    ).isTrue { theme == UiSetting.Theme.Custom }
    private val direction by msetting("FadeDirection", Direction.Left)
    private val fontMode by msetting("FontColorMode", FontColorMode.Auto)

    private enum class NoticeKind {
        ENABLE, DISABLE, WARN, INFO
    }

    override fun prepareEditorLayout() {
        width = DEFAULT_WIDTH
        height = CARD_HEIGHT
    }

    override fun onRender(context: GuiGraphicsExtractor) {
        width = DEFAULT_WIDTH
        height = CARD_HEIGHT
        if (NotificationManager.taskList.isEmpty()) return

        val font = FontRenderers.ui
        val screenW = mc.window.guiScaledWidth.toFloat().coerceAtLeast(1f)
        val screenH = mc.window.guiScaledHeight.toFloat().coerceAtLeast(1f)
        val maxCardWidth = (screenW - 12f).coerceAtLeast(MIN_CARD_WIDTH)
        val anchorRight = (x + width * 0.5f) >= screenW * 0.5f
        val stackUp = (y + height * 0.5f) >= screenH * 0.5f
        val baseY = y.coerceIn(4f, (screenH - height - 4f).coerceAtLeast(4f))
        val rowStep = height + ROW_GAP + interval

        val now = System.currentTimeMillis()
        var accumulatedSlot = 0f
        val finished = mutableListOf<NotificationManager.NewNotification>()
        val snapshot = NotificationManager.taskList.toList()

        for (notification in snapshot) {
            val sample = notification.sample(now)
            if (sample.isFinished) {
                finished.add(notification)
                continue
            }

            val visualSlot = notification.updateSlot(accumulatedSlot, now)
            accumulatedSlot += sample.slotWeight

            val slotOffset = visualSlot * rowStep
            val cardY = if (stackUp) baseY - slotOffset else baseY + slotOffset
            if (cardY + height < 0f || cardY > screenH) continue

            val kind = classifyNotice(notification.message)
            val (displayMessage, targetWidth) = measureCardWidth(font, notification.message, maxCardWidth)
            val cardWidth = notification.animateWidth(targetWidth).coerceIn(MIN_CARD_WIDTH, maxCardWidth)
            val baseX = (if (anchorRight) x + width - cardWidth else x)
                .coerceIn(4f, (screenW - cardWidth - 4f).coerceAtLeast(4f))
            val slideDistance = minOf(cardWidth * 0.38f, MAX_SLIDE_DISTANCE)
            val cardX = baseX + (if (anchorRight) slideDistance else -slideDistance) * sample.slideOffset
            renderNotificationCard(
                context = context,
                font = font,
                message = displayMessage,
                kind = kind,
                cardX = cardX,
                cardY = cardY,
                cardWidth = cardWidth,
                cardHeight = height,
                progressRatio = sample.progress,
                alphaFactor = sample.alpha,
                scaleFactor = sample.scale,
                iconScale = sample.iconScale
            )
        }

        if (finished.isNotEmpty()) {
            NotificationManager.taskList.removeAll(finished.toSet())
        }
    }

    override fun DrawScope.renderEditorPreview(mouseX: Float, mouseY: Float) {
        this@NotificationHUD.width = DEFAULT_WIDTH
        this@NotificationHUD.height = CARD_HEIGHT
        if (NotificationManager.taskList.isNotEmpty()) {
            onRender(context)
            return
        }

        val font = FontRenderers.ui
        val screenW = mc.window.guiScaledWidth.toFloat().coerceAtLeast(1f)
        val anchorRight = (this@NotificationHUD.x + DEFAULT_WIDTH * 0.5f) >= screenW * 0.5f
        val previewRaw = if (false) {
            "AutoCrystal 已开启"
        } else {
            "AutoCrystal enabled"
        }
        val (displayMessage, cardWidth) = measureCardWidth(font, previewRaw, DEFAULT_WIDTH)
        val previewX = if (anchorRight) {
            this@NotificationHUD.x + DEFAULT_WIDTH - cardWidth
        } else {
            this@NotificationHUD.x
        }
        renderNotificationCard(
            context = context,
            font = font,
            message = displayMessage,
            kind = NoticeKind.ENABLE,
            cardX = previewX,
            cardY = this@NotificationHUD.y,
            cardWidth = cardWidth,
            cardHeight = CARD_HEIGHT,
            progressRatio = 0.68f,
            alphaFactor = 1f,
            scaleFactor = 1f,
            iconScale = 1f
        )
    }

    private fun stripFormatting(raw: String): String {
        return raw.replace(Regex("§[0-9a-fA-Fk-oK-OrR]"), "").trim()
    }

    private fun classifyNotice(raw: String): NoticeKind {
        val plain = stripFormatting(raw).lowercase()
        return when {
            plain.contains("disable") || plain.contains("已关闭") -> NoticeKind.DISABLE
            plain.contains("enable") || plain.contains("已开启") -> NoticeKind.ENABLE
            plain.contains("fail") || plain.contains("warn") || plain.contains("error") -> NoticeKind.WARN
            else -> NoticeKind.INFO
        }
    }

    private fun resolveCardBg(): Color =
        if (customBg) color else UiSetting.getHudSurface(UiSetting.SurfaceLevel.HIGHEST, alphaBoost = 8)

    private fun resolveTextColor(): Color {
        val scheme = UiSetting.getM3Scheme()
        return when (fontMode) {
            FontColorMode.Light -> Color(245, 246, 250)
            FontColorMode.Dark -> Color(26, 28, 36)
            else -> scheme.onSurface
        }
    }

    private fun formatDisplayMessage(font: FontAdapter, rawMessage: String, maxTextWidth: Float): String {
        if (font.getStringWidth(rawMessage) <= maxTextWidth) return rawMessage
        val ellipsis = "..."
        val ellipsisWidth = font.getStringWidth(ellipsis)
        if (maxTextWidth <= ellipsisWidth) {
            return font.trimStringToWidth(rawMessage, maxTextWidth.toDouble()).trimEnd('§')
        }
        return font.trimStringToWidth(rawMessage, (maxTextWidth - ellipsisWidth).toDouble()).trimEnd('§') + ellipsis
    }

    private fun measureCardWidth(font: FontAdapter, message: String, maxCardWidth: Float): Pair<String, Float> {
        val maxTextWidth = (maxCardWidth - BADGE_AREA_WIDTH - CARD_PADDING_RIGHT).coerceAtLeast(36f)
        val displayMessage = formatDisplayMessage(font, message, maxTextWidth)
        val cardWidth = (font.getStringWidth(displayMessage) + BADGE_AREA_WIDTH + CARD_PADDING_RIGHT)
            .coerceIn(MIN_CARD_WIDTH, maxCardWidth)
        return displayMessage to cardWidth
    }

    private fun renderNotificationCard(
        context: GuiGraphicsExtractor,
        font: FontAdapter,
        message: String,
        kind: NoticeKind,
        cardX: Float,
        cardY: Float,
        cardWidth: Float,
        cardHeight: Float,
        progressRatio: Float,
        alphaFactor: Float,
        scaleFactor: Float,
        iconScale: Float
    ) {
        val clampedAlpha = alphaFactor.coerceIn(0f, 1f)
        if (clampedAlpha <= 0.01f || cardWidth <= 0f || cardHeight <= 0f) return

        val scheme = UiSetting.getM3Scheme()
        val radius = if (mode == NoticeMode.Pill) {
            if (UiSetting.roundedUi) cardHeight * 0.5f else 0f
        } else {
            UiSetting.expressiveRadius(UiSetting.ShapeToken.MEDIUM).coerceAtMost(cardHeight * 0.5f)
        }
        val cardBg = resolveCardBg()

        val (tintBg, iconFg, barAccent) = when (kind) {
            NoticeKind.ENABLE -> Triple(
                scheme.successContainer,
                scheme.success,
                if (theme == UiSetting.Theme.Custom) doubleColorSetting else scheme.success
            )
            NoticeKind.DISABLE -> Triple(
                scheme.errorContainer,
                scheme.error,
                scheme.error
            )
            NoticeKind.WARN -> Triple(
                scheme.warningContainer,
                scheme.warning,
                scheme.warning
            )
            NoticeKind.INFO -> Triple(
                scheme.primaryContainer,
                scheme.primary,
                scheme.primary
            )
        }

        val s = scaleFactor.coerceIn(0.78f, 1.08f)
        context.pose().pushMatrix()
        context.pose().translate(cardX + cardWidth * 0.5f, cardY + cardHeight * 0.5f)
        context.pose().scale(s, s)
        context.pose().translate(-cardWidth * 0.5f, -cardHeight * 0.5f)
        try {
            UiSetting.drawHudCard(
                matrices = context.pose(),
                x = 0f,
                y = 0f,
                width = cardWidth,
                height = cardHeight,
                preset = UiSetting.HudCardPreset.FLOATING,
                alphaFactor = clampedAlpha,
                fillColorOverride = cardBg,
                radiusOverride = radius
            )

            val clampedProgress = progressRatio.coerceIn(0f, 1f)
            val fromRight = direction == Direction.Right
            if (mode == NoticeMode.TonalFill && clampedProgress > 0f) {
                val fillColor = M3Shapes.withAlpha(tintBg, (72 * clampedAlpha).toInt())
                if (clampedProgress == 1f) {
                    M3Shapes.drawRoundedRect(context.pose(), 0f, 0f, cardWidth, cardHeight, radius, fillColor)
                } else {
                    val fillW = cardWidth * clampedProgress
                    val fillX = if (fromRight) cardWidth - fillW else 0f
                    Render2DEngine.addWindow(context.pose(), Render2DEngine.Rectangle(fillX, 0f, fillX + fillW, cardHeight))
                    try {
                        M3Shapes.drawRoundedRect(context.pose(), 0f, 0f, cardWidth, cardHeight, radius, fillColor)
                    } finally {
                        Render2DEngine.popWindow()
                    }
                }
            }

            // Minimalist spring-bouncing status icon + soft tonal halo
            val badgeCx = 12.5f
            val badgeCy = if (mode == NoticeMode.TonalFill) cardHeight * 0.5f else (cardHeight - 2.5f) * 0.5f
            val iScale = iconScale.coerceIn(0.35f, 1.35f)

            context.pose().pushMatrix()
            context.pose().translate(badgeCx, badgeCy)
            context.pose().scale(iScale, iScale)
            context.pose().translate(-badgeCx, -badgeCy)
            try {
                M3Shapes.drawCircle(
                    context.pose(),
                    badgeCx,
                    badgeCy,
                    6.2f,
                    M3Shapes.withAlpha(iconFg, (34 * clampedAlpha).toInt()),
                    12
                )
                val iconColor = M3Shapes.scaleAlpha(iconFg, clampedAlpha)
                when (kind) {
                    NoticeKind.ENABLE -> M3Shapes.drawCheckmark(context.pose(), badgeCx, badgeCy, 6.2f, iconColor, 1.3f)
                    NoticeKind.DISABLE -> M3Shapes.drawCross(context.pose(), badgeCx, badgeCy, 5.8f, iconColor, 1.3f)
                    NoticeKind.WARN -> {
                        M3Shapes.drawThickSegment(context.pose(), badgeCx, badgeCy - 2.6f, badgeCx, badgeCy + 0.6f, 1.3f, iconColor)
                        M3Shapes.drawCircle(context.pose(), badgeCx, badgeCy + 2.5f, 0.8f, iconColor, 10)
                    }
                    NoticeKind.INFO -> M3Shapes.drawCircle(context.pose(), badgeCx, badgeCy, 2.1f, iconColor, 12)
                }
            } finally {
                context.pose().popMatrix()
            }

            // Crisp message text
            val contentH = if (mode == NoticeMode.TonalFill) cardHeight else cardHeight - 2.5f
            val textY = centeredTextY(0f, contentH, font)
            val textColor = M3Shapes.scaleAlpha(resolveTextColor(), clampedAlpha)
            if (textColor.alpha > 4) {
                font.drawString(context.pose(), message, BADGE_AREA_WIDTH, textY, textColor.rgb)
            }

            // Ultra-clean hairline progress bar along bottom edge (no heavy track clutter)
            if (mode == NoticeMode.Pill && clampedProgress > 0.005f) {
                val barInset = (radius * 0.85f).coerceAtLeast(8f)
                val maxBarW = (cardWidth - barInset * 2f).coerceAtLeast(4f)
                val activeW = maxBarW * clampedProgress
                val activeX = if (fromRight) cardWidth - barInset - activeW else barInset
                if (activeW > 0.8f) {
                    M3Shapes.drawPill(
                        context.pose(),
                        activeX,
                        cardHeight - 2.6f,
                        activeW,
                        1.6f,
                        M3Shapes.scaleAlpha(barAccent, clampedAlpha * 0.92f)
                    )
                }
            }
        } finally {
            context.pose().popMatrix()
        }
    }

    fun defaultFontColor(): String {
        return when (fontMode) {
            FontColorMode.Light -> ChatUtil.WHITE
            FontColorMode.Dark -> ChatUtil.BLACK
            else -> if (UiSetting.isDarkSurface) ChatUtil.WHITE else ChatUtil.BLACK
        }
    }

    override fun onEnable() {
        NotificationManager.taskList.clear()
    }

    override fun onDisable() {
        NotificationManager.taskList.clear()
    }

    enum class NoticeMode {
        Pill, TonalFill
    }

    enum class FontColorMode {
        Auto, Light, Dark
    }

    @Suppress("UNUSED")
    enum class Direction {
        Left, Right
    }
}
