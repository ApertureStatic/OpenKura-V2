package dev.dyzjct.kura.mixin.render;

import dev.dyzjct.kura.event.events.render.ItemRenderEvent;
import dev.dyzjct.kura.module.modules.render.HandView;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.entity.HumanoidArm;
import org.joml.Quaternionf;
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FirstPersonHandsAndItemsRenderer.class)
public class MixinHeldItemRenderer {
    @Inject(method = "submitArmWithItem", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/item/ItemStackRenderState;submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;III)V"))
    private void kura$beforeItemSubmit(PlayerRenderState player, FirstPersonHandsAndItemsRenderState hands, float partialTick, float pitch,
                                        InteractionHand hand, float swing, ItemStack item, float height, PoseStack pose,
                                        SubmitNodeCollector collector, int light, CallbackInfo info) {
        new ItemRenderEvent(pose, hand).post();
    }

    @WrapOperation(method = "swingArm", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(FFF)V"))
    private void kura$scaleSwingTranslation(PoseStack pose, float x, float y, float z, Operation<Void> original) {
        float scale = !HandView.INSTANCE.isEnabled() ? 1.0f : HandView.INSTANCE.getRotateOnly() ? 0.0f : HandView.INSTANCE.getSwingTranslate();
        original.call(pose, x * scale, y * scale, z * scale);
    }

    @WrapOperation(method = "submitArmWithItem", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/FirstPersonHandsAndItemsRenderer;applyEatTransform(Lcom/mojang/blaze3d/vertex/PoseStack;FLnet/minecraft/world/entity/HumanoidArm;FI)V"))
    private void kura$scaleEatTranslation(FirstPersonHandsAndItemsRenderer renderer, PoseStack pose, float partialTick,
                                          HumanoidArm arm, float remaining, int duration, Operation<Void> original,
                                          @Local(argsOnly = true, ordinal = 3) float equipHeight) {
        float scale = !HandView.INSTANCE.isEnabled() ? 1.0f : HandView.INSTANCE.getRotateOnly() ? 0.0f : HandView.INSTANCE.getEatTranslate();
        if (scale == 1.0f) {
            original.call(renderer, pose, partialTick, arm, remaining, duration);
            return;
        }
        // Scale displacement from the equipped pose, not just the translations before the eat rotation.
        float x = arm == HumanoidArm.RIGHT ? 0.56f : -0.56f;
        float y = -0.52f - 0.6f * equipHeight;
        float z = -0.72f;
        PoseStack animation = new PoseStack();
        original.call(renderer, animation, partialTick, arm, remaining, duration);
        animation.translate(x, y, z);
        var matrix = animation.last().pose();
        pose.translate(x + (matrix.m30() - x) * scale, y + (matrix.m31() - y) * scale, z + (matrix.m32() - z) * scale);
        pose.rotate(matrix.getNormalizedRotation(new Quaternionf()));
        pose.translate(-x, -y, -z); // Vanilla applies this equip offset immediately after our call.
    }
}
