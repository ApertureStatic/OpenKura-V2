package dev.dyzjct.kura.module.modules.player

import dev.dyzjct.kura.util.inventory.armorItems
import dev.dyzjct.kura.util.inventory.armorSlot
import dev.dyzjct.kura.util.inventory.armorProtection
import dev.dyzjct.kura.util.inventory.armorToughness
import net.minecraft.world.entity.EquipmentSlot
import dev.dyzjct.kura.module.modules.combat.AntiRegear
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.module.modules.movement.ElytraFly
import it.unimi.dsi.fastutil.objects.Object2IntMap
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.util.concurrent.runSafe
import dev.dyzjct.kura.util.inventory.InvUtils
import net.minecraft.world.item.enchantment.Enchantment
import net.minecraft.world.item.enchantment.Enchantments
import net.minecraft.world.item.*
import net.minecraft.resources.ResourceKey
import java.util.*

object AutoArmor : Module(
    name = "AutoArmor",
    description = "Automatically equips armour",
    category = Category.PLAYER
) {
    private var antiBreak = bsetting("AntiBreak", true)
    private var elytraCheck by bsetting("ElytraCheck", true)
    private var delay = isetting("TickDelay", 1, 0, 5)

    private val enchantments = Object2IntOpenHashMap<ResourceKey<Enchantment>>()
    private val armorPieces = arrayOfNulls<ArmorPiece>(4)
    private val helmet = ArmorPiece(3)
    private val chestplate = ArmorPiece(2)
    private val leggings = ArmorPiece(1)
    private val boots = ArmorPiece(0)
    private var timer = 0

    init {
        armorPieces[0] = helmet
        armorPieces[1] = chestplate
        armorPieces[2] = leggings
        armorPieces[3] = boots
    }

    override fun onEnable() {
        timer = 0
    }

    fun getEnchantments(itemStack: ItemStack, enchantments: Object2IntMap<ResourceKey<Enchantment>>) {
        enchantments.clear()
        if (!itemStack.isEmpty) {
            val itemEnchantments = itemStack.enchantments
            for (entry in itemEnchantments.entrySet()) {
                entry.key.unwrapKey().ifPresent { key ->
                    enchantments.put(key, entry.intValue)
                }
            }
        }
    }


    init {
        onMotion {
            if ((AutoSupply.isSupplying() || AntiRegear.ownsContainer()) && player.containerMenu !== player.inventoryMenu) return@onMotion
            if (timer > 0) {
                timer--
                return@onMotion
            }
            for (armorPiece in armorPieces) {
                if (armorPiece == null) continue
                armorPiece.reset()
                armorPiece.calculate()
            }
            for (i in 0 until player.inventory.nonEquipmentItems.size) {
                val itemStack = player.inventory.getItem(i)
                if (itemStack.isEmpty || itemStack.armorSlot == null) continue

                if (antiBreak.value && itemStack.isDamageableItem && itemStack.maxDamage - itemStack.damageValue <= 10) {
                    continue
                }
                getEnchantments(itemStack, enchantments)
                if (hasAvoidedEnchantment()) continue
                when (getItemSlotId(itemStack)) {
                    0 -> boots.add(itemStack, i)
                    1 -> leggings.add(itemStack, i)
                    2 -> chestplate.add(itemStack, i)
                    3 -> helmet.add(itemStack, i)
                }
            }
            Arrays.sort(armorPieces, Comparator.comparingInt { obj: ArmorPiece -> obj.sortScore })
            for (armorPiece in armorPieces) {
                if (armorPiece == null) continue
                armorPiece.apply()
            }
        }
    }

    private fun hasAvoidedEnchantment(): Boolean {
        for (enchantment in arrayOf(Enchantments.BINDING_CURSE, Enchantments.FROST_WALKER)) {
            if (enchantments.containsKey(enchantment)) return true
        }
        return false
    }

    private fun getItemSlotId(itemStack: ItemStack): Int {
        return itemStack.armorSlot?.index ?: if (itemStack.`is`(Items.ELYTRA)) 2 else -1
    }

    private fun getScore(itemStack: ItemStack): Int {
        if (itemStack.isEmpty) return 0
        var score = 0
        score += 3 * enchantments.getInt(Enchantments.BLAST_PROTECTION)
        score += enchantments.getInt(Enchantments.PROTECTION)
        score += enchantments.getInt(Enchantments.BLAST_PROTECTION)
        score += enchantments.getInt(Enchantments.FIRE_PROTECTION)
        score += enchantments.getInt(Enchantments.PROJECTILE_PROTECTION)
        score += enchantments.getInt(Enchantments.UNBREAKING)
        score += 2 * enchantments.getInt(Enchantments.MENDING)
        return (score + itemStack.armorProtection + itemStack.armorToughness).toInt()
    }

    private fun cannotSwap(): Boolean {
        return timer > 0
    }

    private fun swap(from: Int, armorSlotId: Int) {
        kotlin.runCatching {
            InvUtils.move().from(from).toArmor(armorSlotId)
            timer = delay.value
        }
    }

    private fun SafeClientEvent.moveToEmpty(armorSlotId: Int) {
        for (i in 0 until player.inventory.nonEquipmentItems.size) {
            if (player.inventory.getItem(i).isEmpty) {
                InvUtils.move().fromArmor(armorSlotId).to(i)
                timer = delay.value
                break
            }
        }
    }

    private class ArmorPiece(private val id: Int) {
        private var bestSlot = -1
        private var bestScore = -1
        private var bestHealthy = false
        private var bestDurabilityRatio = -1.0
        private var bestRemainingDurability = -1
        private var score = -1
        private var durability = Int.MAX_VALUE
        private var equippedStack: ItemStack = ItemStack.EMPTY
        private var equippedEmpty = true
        private var equippedLow = false

        fun reset() {
            bestSlot = -1
            bestScore = -1
            bestHealthy = false
            bestDurabilityRatio = -1.0
            bestRemainingDurability = -1
            score = -1
            durability = Int.MAX_VALUE
            equippedStack = ItemStack.EMPTY
            equippedEmpty = true
            equippedLow = false
        }

        fun add(itemStack: ItemStack, slot: Int) {
            if (score == Int.MAX_VALUE) return
            val candidateHealthy = !isLowArmorDurability(itemStack)
            if (equippedLow) {
                if (!hasHigherArmorDurability(itemStack, equippedStack)) return
            } else if (!equippedEmpty && !candidateHealthy) {
                return
            }

            val candidateScore = getScore(itemStack)
            val candidateRatio = armorDurabilityRatio(itemStack)
            val candidateRemaining = remainingDurability(itemStack)

            if (isBetterCandidate(candidateScore, candidateHealthy, candidateRatio, candidateRemaining)) {
                bestScore = candidateScore
                bestSlot = slot
                bestHealthy = candidateHealthy
                bestDurabilityRatio = candidateRatio
                bestRemainingDurability = candidateRemaining
            }
        }

        private fun isBetterCandidate(
            candidateScore: Int,
            candidateHealthy: Boolean,
            candidateRatio: Double,
            candidateRemaining: Int
        ): Boolean {
            if (bestSlot == -1) return true
            if (candidateHealthy != bestHealthy) return candidateHealthy
            return if (candidateHealthy) {
                when {
                    candidateScore != bestScore -> candidateScore > bestScore
                    candidateRatio != bestDurabilityRatio -> candidateRatio > bestDurabilityRatio
                    else -> candidateRemaining > bestRemainingDurability
                }
            } else {
                when {
                    candidateRatio != bestDurabilityRatio -> candidateRatio > bestDurabilityRatio
                    candidateRemaining != bestRemainingDurability -> candidateRemaining > bestRemainingDurability
                    else -> candidateScore > bestScore
                }
            }
        }

        fun calculate() {
            runSafe {
                if (cannotSwap()) return
                val itemStack = player.armorItems[id]
                equippedStack = itemStack
                equippedEmpty = itemStack.isEmpty
                equippedLow = isLowArmorDurability(itemStack)

                getEnchantments(itemStack, enchantments)
                if (enchantments.containsKey(Enchantments.BINDING_CURSE)) {
                    score = Int.MAX_VALUE
                    return
                }
                score = getScore(itemStack)
                score = decreaseScoreByAvoidedEnchantments(score)
                score = applyAntiBreakScore(score, itemStack)
                if (!itemStack.isEmpty) {
                    durability = remainingDurability(itemStack)
                }
            }
        }

        val sortScore: Int
            get() = if (equippedLow || (antiBreak.value && durability <= 10)) -1 else bestScore

        fun apply() {
            runSafe {
                if (cannotSwap() || score == Int.MAX_VALUE) return

                fun takeAction() {
                    if (bestSlot != -1 && (equippedEmpty || equippedLow || bestScore > score)) {
                        swap(bestSlot, id)
                    } else if (antiBreak.value && durability <= 10) {
                        moveToEmpty(id)
                    }
                }

                if (id == 2 && ElytraFly.isEnabled && elytraCheck) {
                    if (player.getItemBySlot(EquipmentSlot.CHEST).item != Items.ELYTRA) {
                        var elytraSlot = -1
                        for (slot in 0 until player.inventory.nonEquipmentItems.size) {
                            val stack = player.inventory.getItem(slot)
                            if (stack.isEmpty || stack.item != Items.ELYTRA) continue
                            elytraSlot = slot
                            break
                        }
                        if (elytraSlot != -1) {
                            swap(elytraSlot, 2)
                            return
                        }
                    }
                    return
                }
                takeAction()
            }
        }


        private fun decreaseScoreByAvoidedEnchantments(score0: Int): Int {
            var score = score0
            for (enchantment in arrayOf(Enchantments.BINDING_CURSE, Enchantments.FROST_WALKER)) {
                score -= 2 * enchantments.getInt(enchantment)
            }
            return score
        }

        private fun applyAntiBreakScore(score: Int, itemStack: ItemStack): Int {
            return if (antiBreak.value && itemStack.isDamageableItem && itemStack.maxDamage - itemStack.damageValue <= 10) {
                -1
            } else score
        }
    }

}

internal fun isLowArmorDurability(stack: ItemStack): Boolean =
    !stack.isEmpty && stack.isDamageableItem && stack.maxDamage > 0 &&
        (stack.maxDamage - stack.damageValue) * 10 < stack.maxDamage

internal fun remainingDurability(stack: ItemStack): Int =
    if (stack.isEmpty || !stack.isDamageableItem || stack.maxDamage <= 0) Int.MAX_VALUE
    else (stack.maxDamage - stack.damageValue).coerceAtLeast(0)

internal fun armorDurabilityRatio(stack: ItemStack): Double =
    if (stack.isEmpty || !stack.isDamageableItem || stack.maxDamage <= 0) 1.0
    else (stack.maxDamage - stack.damageValue).coerceAtLeast(0).toDouble() / stack.maxDamage.toDouble()

internal fun hasHigherArmorDurability(candidate: ItemStack, equipped: ItemStack): Boolean {
    if (candidate.isEmpty) return false
    if (equipped.isEmpty) return true
    val candidateRatio = armorDurabilityRatio(candidate)
    val equippedRatio = armorDurabilityRatio(equipped)
    if (candidateRatio != equippedRatio) return candidateRatio > equippedRatio
    return remainingDurability(candidate) > remainingDurability(equipped)
}
