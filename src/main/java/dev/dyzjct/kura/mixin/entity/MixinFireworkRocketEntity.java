package dev.dyzjct.kura.mixin.entity;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.dyzjct.kura.module.modules.movement.ElytraFly;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.projectile.FireworkRocketEntity;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(FireworkRocketEntity.class)
public class MixinFireworkRocketEntity {
    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/entity/LivingEntity;getRotationVector()Lnet/minecraft/util/math/Vec3d;"))
    private Vec3d elytraControlVector(LivingEntity entity, Operation<Vec3d> original) {
        if (entity == MinecraftClient.getInstance().player && ElytraFly.INSTANCE.shouldControlFlight()) {
            return ElytraFly.INSTANCE.controlVector();
        }
        return original.call(entity);
    }
}
