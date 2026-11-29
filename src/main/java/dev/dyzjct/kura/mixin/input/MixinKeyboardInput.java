package dev.dyzjct.kura.mixin.input;

import dev.dyzjct.kura.event.events.input.KeyboardInputEvent;
import net.minecraft.client.player.KeyboardInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardInput.class)
public class MixinKeyboardInput {

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void onSneak(CallbackInfo ci) {
        KeyboardInputEvent event = new KeyboardInputEvent();
        event.post();
        if (event.getCancelled()) ci.cancel();
    }
}
