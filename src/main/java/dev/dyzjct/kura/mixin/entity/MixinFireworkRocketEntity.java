package dev.dyzjct.kura.mixin.entity;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.dyzjct.kura.module.modules.movement.ElytraFly;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(FireworkRocketEntity.class)
public class MixinFireworkRocketEntity {
    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;getLookAngle()Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 elytraControlVector(LivingEntity entity, Operation<Vec3> original) {
        if (entity == Minecraft.getInstance().player && ElytraFly.INSTANCE.shouldControlFlight()) {
            return ElytraFly.INSTANCE.controlVector();
        }
        return original.call(entity);
    }
}
