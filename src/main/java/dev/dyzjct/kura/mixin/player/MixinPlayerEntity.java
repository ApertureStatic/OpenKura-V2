package dev.dyzjct.kura.mixin.player;

import dev.dyzjct.kura.mixin.entity.MixinLivingEntity;
import dev.dyzjct.kura.event.events.player.PlayerTravelEvent;
import dev.dyzjct.kura.module.modules.movement.ElytraFly;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.MovementType;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerEntity.class)
public abstract class MixinPlayerEntity extends MixinLivingEntity {
    @Inject(method = "travel", at = @At("HEAD"), cancellable = true)
    public void onTravel(Vec3d movementInput, CallbackInfo ci) {
        if ((Object) this != MinecraftClient.getInstance().player) return;
        PlayerTravelEvent event = new PlayerTravelEvent(movementInput);
        event.post();
        if (event.getCancelled()) {
            // Control freezes travel without consuming the stored gliding velocity.
            if (!ElytraFly.INSTANCE.shouldFreezeControl()) move(MovementType.PLAYER, getVelocity());
            ci.cancel();
        }
    }
}
