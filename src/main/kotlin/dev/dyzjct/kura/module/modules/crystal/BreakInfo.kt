package dev.dyzjct.kura.module.modules.crystal

import net.minecraft.world.entity.boss.enderdragon.EndCrystal

open class BreakInfo(
    open val crystal: EndCrystal?,
    open val selfDamage: Float,
    open val targetDamage: Double
) {
    class Mutable : BreakInfo(null, Float.MAX_VALUE, -1.0) {
        override var crystal = super.crystal; private set
        override var selfDamage = super.selfDamage; private set
        override var targetDamage = super.targetDamage; private set

        fun update(
            target: EndCrystal,
            selfDamage: Float,
            targetDamage: Double
        ) {
            this.crystal = target
            this.selfDamage = selfDamage
            this.targetDamage = targetDamage
        }

        fun clear() {
            crystal = null
            selfDamage = Float.MAX_VALUE
            targetDamage = -1.0
        }
    }

    fun takeValid(): BreakInfo? {
        return this.takeIf {
            crystal != null
                    && selfDamage != Float.MAX_VALUE
                    && targetDamage >= 0.0
        }
    }

}
