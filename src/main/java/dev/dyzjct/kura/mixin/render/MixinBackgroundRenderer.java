package dev.dyzjct.kura.mixin.render;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.dyzjct.kura.module.modules.render.Brightness;
import dev.dyzjct.kura.module.modules.render.NoRender;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.world.level.material.FogType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(FogRenderer.class)
public class MixinBackgroundRenderer {
    @ModifyExpressionValue(method = "computeFogColor", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/entity/LivingEntity;hasEffect(Lnet/minecraft/core/Holder;)Z", ordinal = 0))
    private boolean kura$hasNightVision(boolean original) {
        return original || Brightness.INSTANCE.isEnabled();
    }

    @Inject(method = "getFogType", at = @At("RETURN"), cancellable = true)
    private void kura$fluidFog(Camera camera, CallbackInfoReturnable<FogType> info) {
        if (!NoRender.INSTANCE.isEnabled() || !NoRender.INSTANCE.getBlockLayer().getValue()) return;
        FogType type = info.getReturnValue();
        if (type == FogType.LAVA || type == FogType.WATER) info.setReturnValue(FogType.ATMOSPHERIC);
    }

    @Inject(method = "setupFog", at = @At("RETURN"))
    private void kura$terrainFog(Camera camera, int renderDistance, DeltaTracker delta, float darkening, ClientLevel level,
                                 CallbackInfoReturnable<FogData> info) {
        if (!NoRender.INSTANCE.isEnabled() || !NoRender.INSTANCE.getFog().getValue()) return;
        FogData fog = info.getReturnValue();
        fog.environmentalStart = fog.renderDistanceStart = renderDistance * 64.0f;
        fog.environmentalEnd = fog.renderDistanceEnd = renderDistance * 68.0f;
    }
}
