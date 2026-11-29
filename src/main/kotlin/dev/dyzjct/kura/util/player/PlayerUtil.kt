package dev.dyzjct.kura.util.player

import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.effect.MobEffects

fun LocalPlayer.isWeaknessActive(): Boolean {
    return this.getEffect(MobEffects.WEAKNESS) != null && this.getEffect(MobEffects.STRENGTH)
        ?.let {
            it.amplifier <= 0
        } ?: true
}
