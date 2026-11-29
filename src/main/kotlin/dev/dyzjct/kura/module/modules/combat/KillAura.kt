package dev.dyzjct.kura.module.modules.combat

import net.minecraft.world.phys.Vec3
import dev.dyzjct.kura.util.inventory.isSword
import dev.dyzjct.kura.util.combat.getEntityTarget
import dev.dyzjct.kura.util.concurrent.runSafe
import dev.dyzjct.kura.util.graphics.ESPRenderer
import dev.dyzjct.kura.util.inventory.attackDamage
import dev.dyzjct.kura.util.math.distanceSqTo
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.manager.RotationManager.addRotations
import dev.dyzjct.kura.manager.HotbarManager.spoofHotbarWithSetting
import dev.dyzjct.kura.manager.HotbarManager.findItemSlot
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.module.modules.client.CombatSystem
import dev.dyzjct.kura.module.modules.client.CombatSystem.swing
import dev.dyzjct.kura.module.modules.client.UiSetting
import dev.dyzjct.kura.util.extension.sq
import dev.dyzjct.kura.util.math.TpsCalculator
import net.minecraft.world.entity.Entity
import net.minecraft.world.item.ShieldItem
import net.minecraft.world.InteractionHand
import kotlin.math.max

object KillAura : Module(name = "KillAura", category = Category.COMBAT) {
    private var range by dsetting("Range", 6.0, 1.0, 8.0)
    private var animals by bsetting("Animals", false)
    private var mobs by bsetting("Mobs", false)
    private var swapWeapon by bsetting("SwapWeapon", false)
    private var onlySword by bsetting("OnlySword", true)
    private var pauseIfCA by bsetting("PauseIfCA", true)
    private var autoBlock = bsetting("AutoBlock", false)
    private var abRange by dsetting("ABRange", 3.5, 1.0, 10.0)
    private var pauseInHit by bsetting("ABPauseInHit", false).isTrue(autoBlock)
    private var render by bsetting("Render", false)

    private var target: Entity? = null
    private var stop = false

    var kadamage = 0.0

    init {
        onMotion {
            if (pauseIfCA) {
                if (AnchorAura.isEnabled && AnchorAura.placeInfo != null) return@onMotion
            }
            target = getEntityTarget(
                if (autoBlock.value) max(range, abRange) else range,
                mob = mobs,
                ani = animals
            )
            target?.let { target ->
                val weapon = (0 until if (CombatSystem.inventorySwitch) 36 else 9)
                    .map { player.inventory.getItem(it) }
                    .firstOrNull { it.item.isSword && findItemSlot(it.item) != null }
                kadamage = (weapon ?: player.mainHandItem).attackDamage.toDouble()
                if (!CombatSystem.isBestAura(CombatSystem.AuraType.Anchor) && CombatSystem.calculateKA) return@onMotion
                if (onlySword && !player.mainHandItem.item.isSword && (!swapWeapon || weapon == null)) return@onMotion
                if (autoBlock.value && player.distanceSqTo(target.position()) <= abRange.sq) {
                    if (player.offhandItem.item is ShieldItem) {
                        if (player.offhandItem.item is ShieldItem) {
                            addRotations(Vec3.atCenterOf(target.blockPosition().above()))
                            playerController.useItem(player, InteractionHand.OFF_HAND)
                        }
                    }
                }
                if (!delayCheck() || player.distanceSqTo(target.position()) > range.sq) return@onMotion
                if (autoBlock.value && pauseInHit) {
                    if (player.offhandItem.item is ShieldItem) {
                        playerController.releaseUsingItem(player)
                    }
                }
                fun attack() {
                    playerController.attack(player, target)
                    swing()
                    player.resetAttackStrengthTicker()
                }
                if (swapWeapon && weapon != null) {
                    if (!spoofHotbarWithSetting(weapon.item) { attack() }) return@onMotion
                } else attack()
                stop = true
            }
            if (target == null) {
                if (autoBlock.value && stop) {
                    playerController.releaseUsingItem(player)
                }
                kadamage = 0.0
            }
        }

        onRender3D { event ->
            if (render) {
                if (!player.mainHandItem.item.isSword) return@onRender3D
                target?.let {
                    val renderer = ESPRenderer()
                    renderer.aFilled = 120
                    renderer.aOutline = 0
                    renderer.add(
                        it.boundingBox, UiSetting.getThemeSetting().primary
                    )
                    renderer.render(event.matrices, false)
                }
            }
        }
    }

    override fun onDisable() {
        runSafe {
            if (target == null && autoBlock.value) playerController.releaseUsingItem(player)
        }
    }

    private fun SafeClientEvent.delayCheck(): Boolean {
        var delay = 0.5f
        delay /= (TpsCalculator.tickRate / 20f)
        return player.getAttackStrengthScale(delay) >= 1
    }

    override fun getHudInfo(): String? {
        return target?.name?.string
    }
}
