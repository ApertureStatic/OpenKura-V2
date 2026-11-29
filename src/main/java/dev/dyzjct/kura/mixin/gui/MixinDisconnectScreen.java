package dev.dyzjct.kura.mixin.gui;

import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.components.MultiLineTextWidget;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(DisconnectedScreen.class)
public abstract class MixinDisconnectScreen extends Screen {
    @Shadow
    @Final
    private Screen parent;

    protected MixinDisconnectScreen(Component title) {
        super(title);
    }

    @Inject(method = "shouldCloseOnEsc", at = @At("HEAD"), cancellable = true)
    private void onShouldCloseOnEsc(CallbackInfoReturnable<Boolean> cir) {
        cir.setReturnValue(true);
    }

    @Override
    public void onClose() {
        this.minecraft.gui.setScreen(this.minecraft.allowsMultiplayer() ? this.parent : new TitleScreen());
    }

    @Redirect(
        method = "init",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/gui/components/MultiLineTextWidget;setCentered(Z)Lnet/minecraft/client/gui/components/MultiLineTextWidget;"
        )
    )
    private MultiLineTextWidget clampDisconnectReasonRows(MultiLineTextWidget instance, boolean centered) {
        int lineHeight = Math.max(1, this.font.lineHeight);
        int maxRows = Math.max(4, (this.height - 120) / lineHeight);
        return instance.setMaxRows(maxRows).setCentered(centered);
    }
}
