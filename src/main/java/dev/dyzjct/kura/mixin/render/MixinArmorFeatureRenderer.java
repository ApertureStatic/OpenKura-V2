package dev.dyzjct.kura.mixin.render;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.dyzjct.kura.module.modules.render.NoRender;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(HumanoidArmorLayer.class)
public class MixinArmorFeatureRenderer {
    @Inject(method = "submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/HumanoidRenderState;FF)V", at = @At("HEAD"), cancellable = true)
    private void kura$filterArmor(PoseStack pose, SubmitNodeCollector collector, int light, HumanoidRenderState state,
                                 float headYaw, float headPitch, CallbackInfo info) {
        if (state instanceof AvatarRenderState && NoRender.INSTANCE.isEnabled() && NoRender.INSTANCE.getNoArmor().getValue()) info.cancel();
    }
}
