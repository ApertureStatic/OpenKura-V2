package dev.dyzjct.kura.mixin.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.GpuTexture;
import dev.dyzjct.kura.module.modules.render.Brightness;
import net.minecraft.client.renderer.Lightmap;
import net.minecraft.client.renderer.state.LightmapRenderState;
import org.joml.Vector4f;
import org.joml.Vector4fc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Lightmap.class)
public class MixinLightmapTextureManager {
    @Shadow
    @Final
    private GpuTexture texture;

    @Shadow
    @Final
    private static Vector4fc CLEAR_COLOR;

    @Unique
    private boolean kura$wasFullBright;

    @Unique
    private float kura$lastStrength = Float.NaN;

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void kura$fullBright(LightmapRenderState state, CallbackInfo ci) {
        if (!Brightness.INSTANCE.isEnabled()) {
            kura$wasFullBright = false;
            return;
        }
        float strength = Brightness.INSTANCE.getStrength();
        if (!kura$wasFullBright || kura$lastStrength != strength) {
            Vector4fc color = strength >= 1.0f ? CLEAR_COLOR : new Vector4f(strength, strength, strength, 1.0f);
            RenderSystem.getDevice().createCommandEncoder().clearColorTexture(this.texture, color);
            kura$wasFullBright = true;
            kura$lastStrength = strength;
        }
        ci.cancel();
    }
}
