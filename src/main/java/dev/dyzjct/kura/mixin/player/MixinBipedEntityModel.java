package dev.dyzjct.kura.mixin.player;

import dev.dyzjct.kura.module.modules.render.AnimationRemover;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(HumanoidModel.class)
public class MixinBipedEntityModel {
    @Shadow @Final public ModelPart head;
    @Shadow @Final public ModelPart hat;
    @Shadow @Final public ModelPart body;
    @Shadow @Final public ModelPart leftArm;
    @Shadow @Final public ModelPart rightArm;
    @Shadow @Final public ModelPart leftLeg;
    @Shadow @Final public ModelPart rightLeg;

    @Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/HumanoidRenderState;)V", at = @At("TAIL"))
    private void kura$applyAvatarAnimation(HumanoidRenderState state, CallbackInfo info) {
        Integer flags = state.getData(AnimationRemover.poseKey);
        if (flags == null) return;
        if ((flags & 1) != 0) {
            head.y = 4.2f;
            hat.y = 4.2f;
            body.y = 3.2f;
            body.xRot = 0.5f;
            leftArm.x = 5f;
            leftArm.y = rightArm.y = 5.2f;
            leftLeg.x = 1.9f;
            leftLeg.y = rightLeg.y = 12.2f;
            leftLeg.z = 4f;
            leftLeg.yRot = rightLeg.yRot = -0.005f;
        }
        if ((flags & 2) != 0) leftArm.xRot = rightArm.xRot = 0f;
        if ((flags & 4) != 0) leftLeg.xRot = rightLeg.xRot = 0f;
    }
}
