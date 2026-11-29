package dev.dyzjct.kura.mixin.render;

import dev.dyzjct.kura.manager.EventAccessManager;
import dev.dyzjct.kura.module.modules.render.AnimationRemover;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AvatarRenderer.class)
public class MixinCapeFeatureRenderer {
    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V", at = @At("TAIL"))
    private void kura$extractAnimation(Avatar avatar, AvatarRenderState state, float partialTick, CallbackInfo info) {
        AnimationRemover animation = AnimationRemover.INSTANCE;
        var rotation = EventAccessManager.INSTANCE.getData();
        boolean local = avatar == Minecraft.getInstance().player;
        if (local && rotation != null) state.xRot = rotation.getPitch();
        int flags = 0;
        if (avatar instanceof Player && animation.isEnabled() && rotation != null && (!local || animation.getRemoveSelf())) {
            if (animation.getFakeSneak()) flags |= 1;
            if (animation.getArm()) flags |= 2;
            if (animation.getLeg()) flags |= 4;
        }
        state.setData(AnimationRemover.poseKey, flags == 0 ? null : flags);
    }

    @Inject(method = "extractCapeState", at = @At("RETURN"))
    private void kura$fakeSneakCape(Avatar avatar, AvatarRenderState state, float partialTick, CallbackInfo info) {
        if (AnimationRemover.INSTANCE.isEnabled() && AnimationRemover.INSTANCE.getFakeSneak() && !avatar.isCrouching()) {
            state.capeFlap += 25.0f;
        }
    }
}
