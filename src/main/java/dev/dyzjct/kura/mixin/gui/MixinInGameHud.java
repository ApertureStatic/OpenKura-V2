package dev.dyzjct.kura.mixin.gui;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.dyzjct.kura.Kura;
import dev.dyzjct.kura.event.events.render.Render2DEvent;
import dev.dyzjct.kura.module.ModuleManager;
import dev.dyzjct.kura.module.modules.client.GameAnimation;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.InGameHud;
import net.minecraft.client.render.RenderTickCounter;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(InGameHud.class)
public abstract class MixinInGameHud {
    @Shadow
    @Final
    private MinecraftClient client;

    @Inject(method = "render", at = @At("TAIL"))
    private void onRender(DrawContext context, RenderTickCounter tickCounter, CallbackInfo ci) {
        if (client.options.hudHidden) return;
        context.draw();
        Kura.Companion.setOnDrawInGameHUD(true);
        client.getProfiler().push("KuraRender2D");
        context.getMatrices().push();
        try {
            Render2DEvent event = new Render2DEvent(context, context.getScaledWindowWidth(), context.getScaledWindowHeight(), tickCounter.getTickDelta(true));
            event.post();
            ModuleManager.INSTANCE.onRenderHUD(context);
            context.draw();
        } finally {
            context.getMatrices().pop();
            RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
            RenderSystem.defaultBlendFunc();
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
            client.getProfiler().pop();
            Kura.Companion.setOnDrawInGameHUD(false);
        }
    }

    @ModifyArg(method = "renderHotbar", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/DrawContext;drawGuiTexture(Lnet/minecraft/util/Identifier;IIII)V", ordinal = 1), index = 1)
    private int animateHotbarSelection(int x) {
        if (GameAnimation.INSTANCE.isEnabled() && GameAnimation.INSTANCE.getHotbar().getValue()) {
            return client.getWindow().getScaledWidth() / 2 - 92 + (int) GameAnimation.INSTANCE.updateHotbar();
        }
        return x;
    }
}
