package dev.dyzjct.kura.mixin.render;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.dyzjct.kura.module.modules.render.NoRender;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ScreenEffectRenderer.class)
public class MixinInGameOverlayRenderer {
    @Inject(method = "submitBlockSprite", at = @At("HEAD"), cancellable = true)
    private static void kura$hideBlockOverlay(Identifier atlas, float minU, float minV, float maxU, float maxV,
                                              PoseStack pose, SubmitNodeCollector collector, int color, CallbackInfo info) {
        if (NoRender.INSTANCE.isEnabled()) info.cancel();
    }

    @Inject(method = "submitWater", at = @At("HEAD"), cancellable = true)
    private static void kura$hideWaterOverlay(PlayerRenderState.WaterOverlay overlay, PoseStack pose,
                                              SubmitNodeCollector collector, CallbackInfo info) {
        if (NoRender.INSTANCE.isEnabled()) info.cancel();
    }

    @Inject(method = "submitFire", at = @At("HEAD"), cancellable = true)
    private static void kura$hideFireOverlay(PoseStack pose, SubmitNodeCollector collector,
                                             TextureAtlasSprite sprite, CallbackInfo info) {
        if (NoRender.INSTANCE.isEnabled()) info.cancel();
    }
}
