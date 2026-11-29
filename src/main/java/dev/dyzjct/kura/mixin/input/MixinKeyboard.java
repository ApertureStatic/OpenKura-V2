package dev.dyzjct.kura.mixin.input;

import dev.dyzjct.kura.Kura;
import dev.dyzjct.kura.event.events.chat.CharTypedEvent;
import dev.dyzjct.kura.event.events.input.BindEvent;
import dev.dyzjct.kura.module.ModuleManager;
import dev.dyzjct.kura.util.screen.ScreenUtils;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardHandler.class)
public class MixinKeyboard {
    @Shadow @Final private Minecraft minecraft;

    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void kura$keyPress(long window, int action, KeyEvent key, CallbackInfo info) {
        if (!Kura.Companion.getHasInit() || (window != 0 && window != minecraft.getWindow().handle())) return;
        boolean allowed = !ScreenUtils.INSTANCE.safeReturn(minecraft.gui.screen());
        boolean cancelled = false;
        if (allowed) {
            BindEvent event = new BindEvent(key.key(), key.keycode(), action);
            event.post();
            cancelled = event.getCancelled();
        }
        if (ModuleManager.INSTANCE.onBindInput(key.key(), action, allowed && !cancelled) || cancelled) info.cancel();
    }

    @Inject(method = "charTyped", at = @At("HEAD"), cancellable = true)
    private void kura$charTyped(long window, CharacterEvent input, CallbackInfo info) {
        if (window != minecraft.getWindow().handle()) return;
        boolean consumed = false;
        for (char character : Character.toChars(input.codepoint())) {
            CharTypedEvent event = new CharTypedEvent(character);
            event.post();
            consumed |= event.getCancelled();
        }
        if (consumed) info.cancel();
    }
}
