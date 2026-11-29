package dev.dyzjct.kura.mixin.block;

import dev.dyzjct.kura.module.modules.render.ToolTips;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Consumer;

@Mixin(ItemStack.class)
public class MixinShulkerBoxBlock {
    @Inject(method = "addToTooltip(Lnet/minecraft/core/component/DataComponentType;Lnet/minecraft/world/item/Item$TooltipContext;Lnet/minecraft/world/item/component/TooltipDisplay;Ljava/util/function/Consumer;Lnet/minecraft/world/item/TooltipFlag;)V", at = @At("HEAD"), cancellable = true)
    private void onAppendTooltip(DataComponentType<?> type, Item.TooltipContext context, TooltipDisplay display,
                                 Consumer<Component> tooltip, TooltipFlag flags, CallbackInfo info) {
        ItemStack stack = (ItemStack) (Object) this;
        if (type == DataComponents.CONTAINER && stack.getItem() instanceof BlockItem item
            && item.getBlock() instanceof ShulkerBoxBlock && ToolTips.INSTANCE.isEnabled()
            && ToolTips.INSTANCE.getStorage().getValue() && ToolTips.INSTANCE.hasItems(stack)) info.cancel();
    }
}
