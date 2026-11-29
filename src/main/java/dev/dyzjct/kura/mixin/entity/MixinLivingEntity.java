package dev.dyzjct.kura.mixin.entity;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.dyzjct.kura.module.modules.movement.ElytraFly;
import dev.dyzjct.kura.module.modules.render.HandView;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.component.SwingAnimation;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
public abstract class MixinLivingEntity {
    @ModifyExpressionValue(method = "updateFallFlyingMovement", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;getXRot()F"))
    private float elytraControlPitch(float original) {
        return (Object) this == Minecraft.getInstance().player && ElytraFly.INSTANCE.shouldControlFlight()
                ? ElytraFly.INSTANCE.controlPitch() : original;
    }

    @ModifyExpressionValue(method = "updateFallFlyingMovement", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;getLookAngle()Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 elytraControlVector(Vec3 original) {
        return (Object) this == Minecraft.getInstance().player && ElytraFly.INSTANCE.shouldControlFlight()
                ? ElytraFly.INSTANCE.controlVector() : original;
    }

    @ModifyExpressionValue(method = "getModifiedSwingDuration", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/component/SwingAnimation;duration()I"))
    private int kura$swingDuration(int original) {
        Minecraft minecraft = Minecraft.getInstance();
        if ((Object) this == minecraft.player && HandView.INSTANCE.isEnabled() && minecraft.options.getCameraType().isFirstPerson()) {
            return Math.max(1, HandView.INSTANCE.getSwingSpeed());
        }
        return original;
    }

    @Inject(method = "swing", at = @At("RETURN"))
    private void kura$resetSwing(InteractionHand hand, SwingAnimation animation, boolean broadcast, CallbackInfoReturnable<Boolean> info) {
        if (!info.getReturnValueZ() || (Object) this != Minecraft.getInstance().player) return;
        Integer tick = HandView.INSTANCE.swingResetTick();
        if (tick != null) ((LivingEntity) (Object) this).swingState.ticks = tick;
    }

}
