package dev.dyzjct.kura.module.modules.client

import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.module.modules.combat.AnchorAura
import dev.dyzjct.kura.module.modules.combat.KillAura
import dev.dyzjct.kura.util.time.TimerUtils
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.EndCrystalItem
import java.util.concurrent.CopyOnWriteArrayList

object CombatSystem : Module(
    name = "CombatSystem",
    category = Category.CLIENT,
    alwaysEnable = true
) {
    val switchMode = msetting("SwitchMode", SwitchMode.Bypass)
    val pickSwap by bsetting("PickSwap", false).enumIs(switchMode, SwitchMode.Bypass)
    val inventorySync by bsetting("InventorySync", false).enumIs(switchMode, SwitchMode.Bypass)
    val inventorySwitch: Boolean get() = switchMode.value == SwitchMode.Bypass
    val eating by bsetting("EatingPause", true)
    val oldVersion by bsetting("1.12.2Support", false)
    val wallRange by dsetting("WallRange", 3.5, 0.0, 6.0).isTrue { oldVersion }
    val smartAura by bsetting("SmartAura", false)
    val calculateKA by bsetting("CalculateKA", false).isTrue { smartAura }
    val autoToggle by bsetting("[CA/AA]AutoToggle", false).isFalse { smartAura }
    val mainToggle by msetting("MainToggle", MainToggle.Crystal)
        .isFalse { smartAura }
    var predictTicks by isetting("PredictedTicks", 4, 0, 20)
    var maxTargets by isetting("MaxTarget", 3, 1, 8)
    private val swing by bsetting("Swing", true)
    private val swingHand by msetting("SwingHand", SwingHand.MainHand).isTrue { swing }
    val debug by bsetting("Debug", false)
    val rotation_timer = TimerUtils()
    val position_timer = TimerUtils()
    val ground_timer = TimerUtils()

    init {
        onPacketSend { packet ->
            if (packet.packet is ServerboundMovePlayerPacket) {
                if (packet.packet.hasPosition()) {
                    position_timer.reset()
                }
                if (packet.packet.hasRot) {
                    rotation_timer.reset()
                }
                ground_timer.reset()
            }
        }
    }

    fun isBestAura(aura: AuraType): Boolean {
        if (smartAura) {
            kotlin.runCatching {
                val auraList = CopyOnWriteArrayList<Aura>()
                if (KillAura.isEnabled && calculateKA) auraList.add(
                    Aura(
                        AuraType.Sword,
                        KillAura.kadamage
                    )
                )
                if (AnchorAura.isEnabled) auraList.add(Aura(AuraType.Anchor, AnchorAura.anchorDamage))
                return auraList.maxByOrNull { it.damage }!!.aura == aura
            }
        } else return true
        return false
    }

    fun SafeClientEvent.swing() {
        if (swing) {
            val hand = if (swingHand == SwingHand.OffHand || player.offhandItem.item is EndCrystalItem)
                InteractionHand.OFF_HAND else InteractionHand.MAIN_HAND
            player.swing(hand, player.getItemInHand(hand).attackAnimation, false)
            player.resetAttackStrengthTicker()
        }
    }

    enum class SwitchMode {
        None, Switch, Silent, Bypass
    }

    enum class MainToggle {
        Crystal, Anchor
    }

    enum class SwingHand {
        MainHand, OffHand
    }

    enum class AuraType {
        Crystal, Anchor, Sword
    }

    class Aura(val aura: AuraType, val damage: Double)
}
