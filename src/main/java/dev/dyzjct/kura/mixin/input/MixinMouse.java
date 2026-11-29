package dev.dyzjct.kura.mixin.input;

import dev.dyzjct.kura.Kura;
import dev.dyzjct.kura.event.events.input.MouseClickEvent;
import dev.dyzjct.kura.event.events.input.MouseScrollEvent;
import dev.dyzjct.kura.event.events.input.MouseUpdateEvent;
import dev.dyzjct.kura.module.ModuleManager;
import dev.dyzjct.kura.util.player.KeyboardUtils;
import dev.dyzjct.kura.util.screen.ScreenUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public class MixinMouse {
    @Inject(method = "onScroll", at = @At("RETURN"))
    private void kura$scroll(long window, double horizontal, double vertical, CallbackInfo info) {
        new MouseScrollEvent(vertical).post();
    }

    @Inject(method = "onButton", at = @At("HEAD"), cancellable = true)
    private void kura$mouseButton(long window, MouseButtonInfo input, int action, CallbackInfo info) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!Kura.Companion.getHasInit() || (window != 0 && window != minecraft.getWindow().handle())) return;
        int button = input.button();
        boolean allowed = !ScreenUtils.INSTANCE.safeReturn(minecraft.gui.screen());
        new MouseClickEvent(action, button).post();
        if (button >= 1 && button <= 8 && ModuleManager.INSTANCE.onBindInput(KeyboardUtils.mouseBind(button), action, allowed)) info.cancel();
    }

    @Inject(method = "handleAccumulatedMovement", at = @At("RETURN"))
    private void kura$updateMouse(CallbackInfo info) {
        new MouseUpdateEvent().post();
    }
}
