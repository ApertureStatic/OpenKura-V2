package dev.dyzjct.kura.module.modules.render

import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.util.interfaces.tickDelta
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.event.events.render.Render2DEvent
import kotlin.math.roundToInt
import dev.dyzjct.kura.manager.FriendManager
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.module.modules.client.UiSetting
import dev.dyzjct.kura.system.render.graphic.Render2DEngine
import dev.dyzjct.kura.system.render.graphic.Render3DEngine
import dev.dyzjct.kura.system.render.newfont.FontRenderers
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.multiplayer.PlayerInfo
import com.mojang.blaze3d.platform.Lighting
import org.joml.Matrix3x2fStack
import net.minecraft.world.effect.MobEffect
import dev.dyzjct.kura.util.inventory.armorItems
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.nbt.ListTag
import net.minecraft.ChatFormatting
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.minecraft.world.level.GameType
import org.joml.Vector4d
import java.awt.Color
import java.math.BigDecimal
import java.math.RoundingMode

object NameTags : Module(name = "NameTags", category = Category.RENDER) {
    private val fillColorA = csetting("Color", Color(-0x80000000))
    private val armorMode = msetting("ArmorMode", Armor.Full)
    private val font = msetting("FontMode", Font.Fancy)
    private val gameMode = bsetting("GameMode", true)
    private val ping = bsetting("Ping", true)
    private val health = bsetting("Health", true)
    private val distance = bsetting("Distance", true)
    private val outline = bsetting("Outline", true)
    private val enchantment = bsetting("Enchants", true)
    private val potions = bsetting("Potions", true)
    private val box = bsetting("AABB", true)

    @Suppress("UNUSED")
    enum class Font {
        Fancy, Fast
    }

    enum class Armor {
        None, Full, Durability
    }

    init {
        safeEventListener<Render2DEvent> { event ->
            val context = event.drawContext
            for (ent in world.players()) {
                if (ent === player && mc.options.cameraType.isFirstPerson) continue
                val x: Double = ent.xo + (ent.x - ent.xo) * mc.tickDelta
                val y: Double = ent.yo + (ent.y - ent.yo) * mc.tickDelta
                val z: Double = ent.zo + (ent.z - ent.zo) * mc.tickDelta
                var vector = Vec3(x, y + 2, z)
                var position0: Vector4d? = null
                vector = Render3DEngine.worldSpaceToScreenSpace(Vec3(vector.x, vector.y, vector.z))
                if (vector.z > 0 && vector.z < 1) {
                    position0 = Vector4d(vector.x, vector.y, vector.x, vector.y)
                    position0.x = vector.x.coerceAtMost(position0.x)
                    position0.y = vector.y.coerceAtMost(position0.y)
                    position0.z = vector.x.coerceAtLeast(position0.z)
                }
                val p: Player = ent as Player
                var finalString = ""
                if (ping.value) {
                    finalString += getEntityPing(p).toString() + "ms "
                }
                if (gameMode.value) {
                    finalString += translateGamemode(getEntityGamemode(p)) + " "
                }
                finalString += p.displayName!!.string + " "
                if (health.value) {
                    finalString += getHealthColor(p) + round2((p.absorptionAmount + p.health).toDouble()) + " "
                }
                if (distance.value) {
                    finalString += java.lang.String.format("%.1f", player.distanceTo(p)) + "m "
                }
                position0?.let { position ->
                    val posX = position.x
                    val posY = position.y
                    val endPosX = position.z
                    val diff = (endPosX - posX).toFloat() / 2
                    val textWidth = if (font.value === Font.Fancy) {
                        FontRenderers.ui.getStringWidth(finalString) * 1
                    } else {
                        mc.font.width(finalString).toFloat()
                    }
                    val tagX = ((posX + diff - textWidth / 2) * 1).toFloat()
                    val stacks = ArrayList<ItemStack>()
                    if (armorMode.value !== Armor.Durability) {
                        stacks.add(p.offhandItem)
                    }
                    stacks.addAll(p.armorItems)
                    if (armorMode.value !== Armor.Durability) {
                        stacks.add(p.mainHandItem)
                    }
                    var itemOffset = 0f
                    if (armorMode.value !== Armor.None) for (armorComponent in stacks) {
                        if (!armorComponent.isEmpty) {
                            if (armorMode.value === Armor.Full) {
                                context.pose().pushMatrix()
                                context.pose().translate((posX - 55 + itemOffset).toFloat(), (posY - 35f).toFloat())
                                context.pose().scale(1.1f, 1.1f)
                                context.item(armorComponent, 0, 0)
                                context.itemDecorations(mc.font, armorComponent, 0, 0)
                                context.pose().popMatrix()
                            } else {
                                context.pose().pushMatrix()
                                context.pose().translate((posX - 35 + itemOffset).toFloat(), (posY - 20).toFloat())
                                context.pose().scale(0.7f, 0.7f)
                                val durability: Float = (armorComponent.maxDamage - armorComponent.damageValue).toFloat()
                                val percent: Int = (durability / armorComponent.maxDamage.toFloat() * 100f).toInt()
                                val color = if (percent <= 33) {
                                    Color.RED
                                } else if (percent in 34..65) {
                                    Color.YELLOW
                                } else {
                                    Color.GREEN
                                }
                                context.text(mc.font, "$percent%", 0, 0, color.rgb, false)
                                context.pose().popMatrix()
                            }
                            var enchantmentY = 0f
                            if (enchantment.value) {
                                val enchants = armorComponent.enchantments
                                for (entry in enchants.entrySet()) {
                                    val id = entry.key.unwrapKey().orElse(null)?.identifier()?.toString() ?: continue
                                    val level = entry.intValue
                                    val encName = when (id) {
                                        "minecraft:protection" -> "P$level"
                                        "minecraft:blast_protection" -> "B$level"
                                        "minecraft:thorns" -> "T$level"
                                        "minecraft:sharpness" -> "S$level"
                                        "minecraft:efficiency" -> "E$level"
                                        "minecraft:unbreaking" -> "U$level"
                                        "minecraft:power" -> "PO$level"
                                        else -> continue
                                    }
                                    if (font.value === Font.Fancy) {
                                        FontRenderers.ui.drawString(
                                            context.pose(),
                                            encName,
                                            posX - 50 + itemOffset,
                                            posY.toFloat() - 45 + enchantmentY.toDouble(),
                                            -1
                                        )
                                    } else {
                                        context.text(
                                            mc.font,
                                            encName,
                                            (posX.toInt() - 50 + itemOffset).toInt(),
                                            (posY.toInt() - 45 + enchantmentY).toInt(),
                                            -1,
                                            false
                                        )
                                    }
                                    enchantmentY -= 8f
                                }
                            }
                        }
                        itemOffset += 18f
                    }
                    UiSetting.drawStyledBox(
                        context.pose(),
                        tagX - 3f,
                        (posY - 14f).toFloat(),
                        textWidth + 6f,
                        12f,
                        bgColor = fillColorA.value,
                        borderColor = if (outline.value) UiSetting.getAccentColor(0) else null,
                        radius = UiSetting.effectiveRadius(2.5f),
                        shadow = false
                    )
                    if (font.value === Font.Fancy) {
                        FontRenderers.ui.drawString(
                            context.pose(),
                            finalString,
                            tagX,
                            posY.toFloat() - 10,
                            if (!FriendManager.isFriend(ent.name.string)) -1 else Color(0, 255, 255).rgb
                        )
                    } else {
                        context.text(
                            mc.font,
                            finalString,
                            tagX.toInt(),
                            (posY.toFloat() - 11).toInt(),
                            if (!FriendManager.isFriend(ent.name.string)) -1 else Color(0, 255, 255).rgb,
                            false
                        )
                    }
                    if (box.value) drawBox(p, context)
                }
            }
        }

    }

    private fun drawBox(ent: Player, context: GuiGraphicsExtractor) {
        val x: Double = ent.xo + (ent.x - ent.xo) * mc.tickDelta
        val y: Double = ent.yo + (ent.y - ent.yo) * mc.tickDelta
        val z: Double = ent.zo + (ent.z - ent.zo) * mc.tickDelta
        val axisAlignedBB2: AABB = ent.boundingBox
        val axisAlignedBB = AABB(
            axisAlignedBB2.minX - ent.x + x - 0.05,
            axisAlignedBB2.minY - ent.y + y,
            axisAlignedBB2.minZ - ent.z + z - 0.05,
            axisAlignedBB2.maxX - ent.x + x + 0.05,
            axisAlignedBB2.maxY - ent.y + y + 0.15,
            axisAlignedBB2.maxZ - ent.z + z + 0.05
        )
        val vectors: Array<Vec3> = arrayOf(
            Vec3(axisAlignedBB.minX, axisAlignedBB.minY, axisAlignedBB.minZ),
            Vec3(axisAlignedBB.minX, axisAlignedBB.maxY, axisAlignedBB.minZ),
            Vec3(axisAlignedBB.maxX, axisAlignedBB.minY, axisAlignedBB.minZ),
            Vec3(axisAlignedBB.maxX, axisAlignedBB.maxY, axisAlignedBB.minZ),
            Vec3(axisAlignedBB.minX, axisAlignedBB.minY, axisAlignedBB.maxZ),
            Vec3(axisAlignedBB.minX, axisAlignedBB.maxY, axisAlignedBB.maxZ),
            Vec3(axisAlignedBB.maxX, axisAlignedBB.minY, axisAlignedBB.maxZ),
            Vec3(axisAlignedBB.maxX, axisAlignedBB.maxY, axisAlignedBB.maxZ)
        )
        var position: Vector4d? = null
        for (vector0 in vectors) {
            val vector = Render3DEngine.worldSpaceToScreenSpace(Vec3(vector0.x, vector0.y, vector0.z))
            if (vector.z > 0 && vector.z < 1) {
                if (position == null) position = Vector4d(vector.x, vector.y, vector.x, vector.y)
                position.x = vector.x.coerceAtMost(position.x)
                position.y = vector.y.coerceAtMost(position.y)
                position.z = vector.x.coerceAtLeast(position.z)
                position.w = vector.y.coerceAtLeast(position.w)
            }
        }
        if (position != null) {
            val posX: Double = position.x
            val posY: Double = position.y
            val endPosX: Double = position.z
            val endPosY: Double = position.w
            Render2DEngine.drawRectDumbWay(
                context.pose(),
                (posX - 1f).toFloat(),
                posY.toFloat(),
                (posX + 0.5).toFloat(),
                (endPosY + 0.5).toFloat(),
                Color.BLACK,
                Color.BLACK,
                Color.BLACK,
                Color.BLACK
            )
            Render2DEngine.drawRectDumbWay(
                context.pose(),
                (posX - 1f).toFloat(),
                (posY - 0.5).toFloat(),
                (endPosX + 0.5).toFloat(),
                (posY + 0.5 + 0.5).toFloat(),
                Color.BLACK,
                Color.BLACK,
                Color.BLACK,
                Color.BLACK
            )
            Render2DEngine.drawRectDumbWay(
                context.pose(),
                (endPosX - 0.5 - 0.5).toFloat(),
                posY.toFloat(),
                (endPosX + 0.5).toFloat(),
                (endPosY + 0.5).toFloat(),
                Color.BLACK,
                Color.BLACK,
                Color.BLACK,
                Color.BLACK
            )
            Render2DEngine.drawRectDumbWay(
                context.pose(),
                (posX - 1).toFloat(),
                (endPosY - 0.5 - 0.5).toFloat(),
                (endPosX + 0.5).toFloat(),
                (endPosY + 0.5).toFloat(),
                Color.BLACK,
                Color.BLACK,
                Color.BLACK,
                Color.BLACK
            )
            Render2DEngine.drawRectDumbWay(
                context.pose(),
                (posX - 0.5f).toFloat(),
                posY.toFloat(),
                (posX + 0.5 - 0.5).toFloat(),
                endPosY.toFloat(),
                UiSetting.getAccentColor(270),
                UiSetting.getAccentColor(0),
                UiSetting.getAccentColor(0),
                UiSetting.getAccentColor(270)
            )
            Render2DEngine.drawRectDumbWay(
                context.pose(),
                posX.toFloat(),
                (endPosY - 0.5f).toFloat(),
                endPosX.toFloat(),
                endPosY.toFloat(),
                UiSetting.getAccentColor(0),
                UiSetting.getAccentColor(180),
                UiSetting.getAccentColor(180),
                UiSetting.getAccentColor(0)
            )
            Render2DEngine.drawRectDumbWay(
                context.pose(),
                (posX - 0.5).toFloat(),
                posY.toFloat(),
                endPosX.toFloat(),
                (posY + 0.5).toFloat(),
                UiSetting.getAccentColor(180),
                UiSetting.getAccentColor(90),
                UiSetting.getAccentColor(90),
                UiSetting.getAccentColor(180)
            )
            Render2DEngine.drawRectDumbWay(
                context.pose(),
                (endPosX - 0.5).toFloat(),
                posY.toFloat(),
                endPosX.toFloat(),
                endPosY.toFloat(),
                UiSetting.getAccentColor(90),
                UiSetting.getAccentColor(270),
                UiSetting.getAccentColor(270),
                UiSetting.getAccentColor(90)
            )
            Render2DEngine.drawRectDumbWay(
                context.pose(),
                (endPosX + 5).toFloat(),
                posY.toFloat(),
                endPosX.toFloat() + 3,
                endPosY.toFloat(),
                Color.BLACK,
                Color.BLACK,
                Color.BLACK,
                Color.BLACK
            )
            Render2DEngine.drawRectDumbWay(
                context.pose(),
                (endPosX + 5).toFloat(),
                (endPosY + (posY - endPosY) * (ent.health / ent.maxHealth.coerceAtLeast(1f)).coerceIn(0f, 1f)).toFloat(),
                endPosX.toFloat() + 3,
                endPosY.toFloat(),
                Color.RED,
                Color.RED,
                Color.RED,
                Color.RED
            )
            if (potions.value) drawPotions(context.pose(), ent, (endPosX + 7).toFloat(), posY.toFloat())
        }
    }

    private fun drawPotions(matrices: Matrix3x2fStack, entity: Player, posX: Float, posY: Float) {
        val effects = ArrayList<MobEffectInstance>()
        var yOffset = 0
        for (potionEffect in entity.activeEffects) {
            if (potionEffect.duration != 0) {
                effects.add(potionEffect)
                val potion: MobEffect = potionEffect.effect.value()
                val power: String = when (potionEffect.amplifier) {
                    0 -> "I"
                    1 -> "II"
                    2 -> "III"
                    3 -> "IV"
                    4 -> "V"
                    else -> "114514"
                }
                val s: String = potion.displayName.string + " " + power
                val s2 = getDuration(potionEffect) + ""
                FontRenderers.ui.drawString(matrices, "$s $s2", posX, posY + yOffset, -1)
                yOffset += 8
            }
        }
    }

    private fun translateGamemode(gameMode: GameType?): String {
        return if (gameMode == null) "[BOT]" else when (gameMode) {
            GameType.SURVIVAL -> "[S]"
            GameType.CREATIVE -> "[C]"
            GameType.SPECTATOR -> "[SP]"
            GameType.ADVENTURE -> "[A]"
        }
    }

    private fun getHealthColor(entity: Player): String {
        val health: Int = (entity.health.toInt() + entity.absorptionAmount).toInt()
        if (health in 8..15) return ChatFormatting.YELLOW.toString() + ""
        return if (health > 15) ChatFormatting.GREEN.toString() + "" else ChatFormatting.RED.toString() + ""
    }

    private fun getDuration(pe: MobEffectInstance): String {
        return if (pe.isInfiniteDuration) {
            "*:*"
        } else {
            val var1: Int = pe.duration
            val mins = var1 / 1200
            val sec = var1 % 1200 / 20
            "$mins:$sec"
        }
    }

    private fun SafeClientEvent.getEntityPing(entity: Player): Int {
        if (mc.connection == null) return 0
        val playerListEntry: PlayerInfo = connection.getPlayerInfo(entity.uuid) ?: return 0
        return playerListEntry.latency
    }

    private fun SafeClientEvent.getEntityGamemode(entity: Player?): GameType? {
        if (entity == null) return null
        return connection.getPlayerInfo(entity.uuid)?.gameMode
    }

    private fun round2(value: Double): Float {
        var bd = BigDecimal(value)
        bd = bd.setScale(1, RoundingMode.HALF_UP)
        return bd.toFloat()
    }
}
