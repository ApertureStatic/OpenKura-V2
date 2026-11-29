package dev.dyzjct.kura.mixin.player;

import dev.dyzjct.kura.event.events.player.PlayerTravelEvent;
import dev.dyzjct.kura.module.modules.movement.ElytraFly;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Player.class)
public abstract class MixinPlayerEntity {
    @Inject(method = "travel", at = @At("HEAD"), cancellable = true)
    public void onTravel(Vec3 movementInput, CallbackInfo ci) {
        if ((Object) this != Minecraft.getInstance().player) return;
        PlayerTravelEvent event = new PlayerTravelEvent(movementInput);
        event.post();
        if (event.getCancelled()) {
            // Control freezes travel without consuming the stored gliding velocity.
            Player player = (Player) (Object) this;
            if (!ElytraFly.INSTANCE.shouldFreezeControl()) player.move(MoverType.SELF, player.getDeltaMovement());
            ci.cancel();
        }
    }
}
