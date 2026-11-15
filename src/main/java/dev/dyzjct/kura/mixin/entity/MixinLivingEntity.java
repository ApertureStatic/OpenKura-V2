package dev.dyzjct.kura.mixin.entity;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.dyzjct.kura.module.modules.movement.ElytraFly;
import dev.dyzjct.kura.module.modules.render.HandView;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

@Mixin(LivingEntity.class)
public abstract class MixinLivingEntity extends MixinEntity {
    @Shadow
    protected void jump() {
    }

    @Shadow
    public abstract boolean isFallFlying();

    @ModifyExpressionValue(method = "travel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/entity/LivingEntity;getPitch()F"))
    private float elytraControlPitch(float original) {
        return (Object) this == MinecraftClient.getInstance().player && ElytraFly.INSTANCE.shouldControlFlight()
                ? ElytraFly.INSTANCE.controlPitch() : original;
    }

    @ModifyExpressionValue(method = "travel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/entity/LivingEntity;getRotationVector()Lnet/minecraft/util/math/Vec3d;"))
    private Vec3d elytraControlVector(Vec3d original) {
        return (Object) this == MinecraftClient.getInstance().player && ElytraFly.INSTANCE.shouldControlFlight()
                ? ElytraFly.INSTANCE.controlVector() : original;
    }

    @ModifyConstant(method = "getHandSwingDuration", constant = @Constant(intValue = 6))
    private int getHandSwingDuration(int constant) {
        if ((Object) this != MinecraftClient.getInstance().player) return constant;
        return HandView.INSTANCE.isEnabled() && MinecraftClient.getInstance().options.getPerspective().isFirstPerson() ? HandView.INSTANCE.getSwingSpeed() : constant;
    }

}
