package dev.dyzjct.kura.module.modules.render

import dev.dyzjct.kura.util.chat.ChatUtil
import dev.dyzjct.kura.event.eventbus.safeConcurrentListener
import dev.dyzjct.kura.event.events.TickEvent
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.module.modules.client.UiSetting
import dev.dyzjct.kura.system.render.graphic.Render3DEngine
import dev.dyzjct.kura.system.render.newfont.FontRenderers
import net.minecraft.world.entity.player.Player
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket
import net.minecraft.world.phys.Vec3
import org.joml.Vector4d
import java.awt.Color
import java.util.*
import java.util.concurrent.ConcurrentHashMap

object LogESP : Module(name = "LogESP", category = Category.RENDER) {
    private val playerCache = ConcurrentHashMap<UUID, Player>()
    private val logoutCache = ConcurrentHashMap<UUID, Player>()
    var color by csetting("Color", Color(-0x77ff0100))

    init {
        onPacketReceive { event ->
            if (event.packet is ClientboundPlayerInfoUpdatePacket) {
                if (ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER in event.packet.actions()) {
                    for (ple in event.packet.newEntries()) {
                        for (uuid in logoutCache.keys) {
                            if (uuid != ple.profileId()) continue
                            logoutCache[uuid]?.let {
                                ChatUtil.sendMessage("${it.name.string} logged${ChatUtil.GREEN} back${ChatUtil.RESET} at at X: ${it.x.toInt()} Y: ${it.y.toInt()} Z: ${it.z.toInt()}")
                            }
                            logoutCache.remove(uuid)
                        }
                    }
                }
                playerCache.clear()
            }

            if (event.packet is ClientboundPlayerInfoRemovePacket) {
                for (uuid2 in event.packet.profileIds) {
                    for (uuid in playerCache.keys) {
                        if (uuid != uuid2) continue
                        playerCache[uuid]?.let {
                            ChatUtil.sendMessage("${it.name.string} logged${ChatUtil.RED} out${ChatUtil.RESET} at X: ${it.x.toInt()} Y: ${it.y.toInt()} Z: ${it.z.toInt()}")
                            if (!logoutCache.containsKey(uuid)) logoutCache[uuid] = it
                        }
                    }
                }
                playerCache.clear()
            }
        }

        safeConcurrentListener<TickEvent.Pre> {
            for (target in world.players()) {
                if (target == player) continue
                playerCache[target.gameProfile.id] = target
            }
        }

        onRender3D {
            for (uuid in logoutCache.keys) {
                logoutCache[uuid]?.let {
                    Render3DEngine.drawBoxOutline(
                        it.boundingBox,
                        color,
                        2f
                    )
                }
            }
        }

        onRender2D { event ->
            for (uuid in logoutCache.keys) {
                logoutCache[uuid]?.let { data ->
                    var vector = Vec3(data.x, data.y + 2, data.z)
                    var position0: Vector4d? = null
                    vector = Render3DEngine.worldSpaceToScreenSpace(Vec3(vector.x, vector.y, vector.z))
                    if (vector.z > 0 && vector.z < 1) {
                        position0 = Vector4d(vector.x, vector.y, vector.z, 0.0)
                        position0.x = vector.x.coerceAtMost(position0.x)
                        position0.y = vector.y.coerceAtMost(position0.y)
                        position0.z = vector.x.coerceAtLeast(position0.z)
                    }
                    val string = data.name.string + " " + String.format(
                        "%.1f",
                        data.health + data.absorptionAmount
                    ) + " X: " + data.x.toInt() + " " + " Z: " + data.z.toInt()
                    position0?.let { position ->
                        val font = FontRenderers.ui
                        val theme = UiSetting.getThemeSetting()
                        val diff = (position.z - position.x).toFloat() / 2
                        val textWidth: Float = font.getStringWidth(string)
                        val tagX = (position.x + diff - textWidth / 2).toFloat()
                        val tagY = position.y.toFloat() - 14f
                        UiSetting.drawStyledBox(
                            event.drawContext.pose(),
                            tagX - 3f,
                            tagY,
                            textWidth + 6f,
                            font.fontHeight + 4f,
                            bgColor = UiSetting.getHudBgColor(),
                            borderColor = UiSetting.getAccentColor(0),
                            radius = UiSetting.effectiveRadius(2.5f),
                            shadow = false
                        )
                        font.drawString(
                            event.drawContext.pose(),
                            string,
                            tagX,
                            tagY + 2f,
                            theme.text.rgb
                        )
                    }
                }
            }
        }
    }

    override fun onEnable() {
        playerCache.clear()
        logoutCache.clear()
    }
}
