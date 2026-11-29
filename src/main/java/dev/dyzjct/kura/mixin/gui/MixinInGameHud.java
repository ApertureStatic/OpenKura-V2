package dev.dyzjct.kura.mixin.gui;

import dev.dyzjct.kura.Kura;
import dev.dyzjct.kura.event.events.render.Render2DEvent;
import dev.dyzjct.kura.module.ModuleManager;
import dev.dyzjct.kura.module.modules.client.GameAnimation;
import dev.dyzjct.kura.system.render.graphic.Render2DEngine;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Hud.class)
public abstract class MixinInGameHud {
    @Shadow
    @Final
    private Minecraft minecraft;

    @Shadow
    public abstract boolean isHidden();

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void onExtractRenderState(GuiGraphicsExtractor context, DeltaTracker deltaTracker, CallbackInfo ci) {
        if (isHidden()) return;
        Kura.Companion.setOnDrawInGameHUD(true);
        context.pose().pushMatrix();
        try {
            Render2DEvent event = new Render2DEvent(
                context,
                context.guiWidth(),
                context.guiHeight(),
                deltaTracker.getGameTimeDeltaPartialTick(true)
            );
            Render2DEngine.INSTANCE.extract(context, () -> {
                event.post();
                ModuleManager.INSTANCE.onRenderHUD(context);
            });
        } finally {
            context.pose().popMatrix();
            Kura.Companion.setOnDrawInGameHUD(false);
        }
    }

    @ModifyArg(
        method = "extractItemHotbar",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blitSprite(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIII)V",
            ordinal = 1
        ),
        index = 2
    )
    private int animateHotbarSelection(int x) {
        if (GameAnimation.INSTANCE.isEnabled() && GameAnimation.INSTANCE.getHotbar().getValue()) {
            return minecraft.getWindow().getGuiScaledWidth() / 2 - 92 + (int) GameAnimation.INSTANCE.updateHotbar();
        }
        return x;
    }
}
