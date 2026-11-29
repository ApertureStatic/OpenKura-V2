package dev.dyzjct.kura.mixin.render;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.dyzjct.kura.module.modules.client.LoadingMenu;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.LoadingOverlay;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LoadingOverlay.class)
public class MixinSplashOverlay {
    @Unique private static final Identifier KURA_GENSHIN = Identifier.fromNamespaceAndPath("kura", "textures/genshin.png");
    @Unique private static final Identifier KURA_DEFAULT = Identifier.fromNamespaceAndPath("kura", "textures/kura.png");
    @Unique private static final Identifier KURA_NULLPOINT = Identifier.fromNamespaceAndPath("kura", "textures/nullpoint.png");

    @WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blit(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIFFIIIIIII)V"))
    private void kura$replaceLogo(GuiGraphicsExtractor context, RenderPipeline pipeline, Identifier texture,
                                 int x, int y, float u, float v, int width, int height, int regionWidth, int regionHeight,
                                 int textureWidth, int textureHeight, int tint, Operation<Void> original) {
        if (!LoadingMenu.INSTANCE.isEnabled()) {
            original.call(context, pipeline, texture, x, y, u, v, width, height, regionWidth, regionHeight, textureWidth, textureHeight, tint);
            return;
        }
        if (v != 0f) return;
        Identifier background = switch ((LoadingMenu.LoadingMenuMode) LoadingMenu.INSTANCE.getMode().getValue()) {
            case Kura -> KURA_DEFAULT;
            case Nullpoint -> KURA_NULLPOINT;
            case GENSHIN_IMPACT -> KURA_GENSHIN;
        };
        int guiWidth = context.guiWidth();
        int guiHeight = context.guiHeight();
        context.blit(RenderPipelines.GUI_TEXTURED, background, 0, 0, 0f, 0f, guiWidth, guiHeight, guiWidth, guiHeight, tint);
    }
}
