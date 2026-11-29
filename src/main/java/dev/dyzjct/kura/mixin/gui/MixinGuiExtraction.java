package dev.dyzjct.kura.mixin.gui;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.dyzjct.kura.event.events.screen.GuiScreenEvent;
import dev.dyzjct.kura.gui.clickgui.GuiScreen;
import dev.dyzjct.kura.gui.screen.MainMenuScreen;
import dev.dyzjct.kura.gui.screen.NewMainMenuScreen;
import dev.dyzjct.kura.module.AbstractModule;
import dev.dyzjct.kura.module.hud.CommandHUD;
import dev.dyzjct.kura.module.modules.client.MainMenu;
import dev.dyzjct.kura.module.modules.combat.AntiRegear;
import dev.dyzjct.kura.module.modules.player.AutoSupply;
import dev.dyzjct.kura.system.render.graphic.Render2DEngine;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Overlay;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Gui.class)
public abstract class MixinGuiExtraction {
    @Shadow
    public abstract Screen screen();

    @Shadow
    public abstract Overlay overlay();

    @Shadow
    public abstract void setScreen(Screen screen);

    @Inject(method = "setScreen", at = @At("HEAD"), cancellable = true)
    private void filterContainerScreen(Screen next, CallbackInfo ci) {
        if (AntiRegear.INSTANCE.onContainerScreen(next) || AutoSupply.INSTANCE.onContainerScreen(next)) {
            ci.cancel();
        }
    }

    @WrapOperation(method = "setScreen", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/Screen;removed()V"))
    private void closeOldScreen(Screen previous, Operation<Void> original) {
        new GuiScreenEvent.Close(previous).post();
        original.call(previous);
    }

    @WrapOperation(method = "setScreen", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/Screen;added()V"))
    private void displayScreen(Screen next, Operation<Void> original) {
        if (!(next instanceof ChatScreen)) CommandHUD.INSTANCE.clearPreservedState();
        new GuiScreenEvent.Display(next).post();
        original.call(next);
    }

    @Inject(method = "setScreen", at = @At("RETURN"))
    private void finishSetScreen(Screen requested, CallbackInfo ci) {
        Screen current = screen();
        if (current == null) CommandHUD.INSTANCE.clearPreservedState();
        else new GuiScreenEvent.Displayed(current).post();
        AbstractModule.Companion.setLaoded(true);

        if (current instanceof TitleScreen && MainMenu.INSTANCE.isEnabled() && screen() == current) {
            setScreen(MainMenu.INSTANCE.getMode() == MainMenu.MainMenuMode.Kura ? new NewMainMenuScreen() : new MainMenuScreen());
        }
    }

    @WrapOperation(
        method = "extractRenderState",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screens/Screen;extractRenderStateWithTooltipAndSubtitles(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V"
        )
    )
    private void extractKuraScreen(Screen screen, GuiGraphicsExtractor context, int mouseX, int mouseY, float delta, Operation<Void> original) {
        Render2DEngine.INSTANCE.extract(context, () -> original.call(screen, context, mouseX, mouseY, delta));
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void extractClosingKuraScreen(DeltaTracker delta, boolean renderHud, boolean updateCursor, CallbackInfo ci,
                                          @Local GuiGraphicsExtractor context) {
        GuiScreen.extractClosing(context, screen() == null && overlay() == null);
    }
}
