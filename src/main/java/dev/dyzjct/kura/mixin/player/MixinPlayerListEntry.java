package dev.dyzjct.kura.mixin.player;

import dev.dyzjct.kura.module.modules.client.Cape;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.core.ClientAsset;
import net.minecraft.world.entity.player.PlayerSkin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PlayerInfo.class)
public class MixinPlayerListEntry {
    @Inject(method = "getSkin", at = @At("RETURN"), cancellable = true)
    private void getCapeTexture(CallbackInfoReturnable<PlayerSkin> cir) {
        if (Cape.INSTANCE.isEnabled()) {
            PlayerSkin previous = cir.getReturnValue();
            var path = Cape.INSTANCE.getCape();
            var cape = new ClientAsset.ResourceTexture(path, path);
            cir.setReturnValue(new PlayerSkin(previous.body(), cape, cape, previous.model(), previous.secure()));
        }
    }
}
