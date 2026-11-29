package dev.dyzjct.kura.mixin.render;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.dyzjct.kura.Kura;
import dev.dyzjct.kura.module.modules.player.Timer;
import net.minecraft.client.DeltaTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(DeltaTracker.Timer.class)
public class MixinRenderTickCounter {
    @Shadow private long lastMs;
    @Shadow private float deltaTickResidual;

    @ModifyExpressionValue(method = "advanceGameTime", at = @At(value = "INVOKE", target = "Lit/unimi/dsi/fastutil/floats/FloatUnaryOperator;apply(F)F"))
    private float kura$scaleGameTime(float msPerTick, long now) {
        float multiplier = Kura.Companion.getTICK_TIMER();
        if (Kura.Companion.getHasInit()) {
            float frameTicks = (now - lastMs) / msPerTick;
            multiplier = Timer.INSTANCE.limitTickMultiplier(multiplier, frameTicks, deltaTickResidual);
        }
        return msPerTick / multiplier;
    }
}
