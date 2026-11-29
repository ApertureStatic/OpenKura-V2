package dev.dyzjct.kura.mixin.screen;

import com.mojang.blaze3d.platform.InputConstants;
import dev.dyzjct.kura.gui.screen.PeekScreen;
import dev.dyzjct.kura.module.modules.render.ToolTips;
import dev.dyzjct.kura.system.render.graphic.Render2DEngine;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.MapRenderState;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.LinkedHashMap;
import java.util.Map;

@Mixin(AbstractContainerScreen.class)
public abstract class MixinHandledScreen<T extends AbstractContainerMenu> extends Screen implements MenuAccess<T> {
    @Unique private static final Identifier CONTAINER_BACKGROUND = Identifier.fromNamespaceAndPath("kura", "textures/container.png");
    @Unique private static final Identifier MAP_BACKGROUND = Identifier.fromNamespaceAndPath("kura", "textures/map_background.png");
    @Unique private final Map<Render2DEngine.Rectangle, Integer> kura$clickableSlots = new LinkedHashMap<>();
    @Shadow protected Slot hoveredSlot;

    protected MixinHandledScreen(Component title) {
        super(title);
    }

    @Unique
    private void kura$extractStoragePreviews(GuiGraphicsExtractor context, int mouseX, int mouseY) {
        kura$clickableSlots.clear();
        if (!ToolTips.INSTANCE.isEnabled() || minecraft.player == null) return;
        context.nextStratum();
        if (ToolTips.INSTANCE.getShulkerRegear().getValue() && minecraft.player.containerMenu == getMenu()) {
            int column = 0;
            int top = 20;
            int bottom = context.guiHeight();
            int width = context.guiWidth();
            int[] columns = {8, width - 176, 178, width - 352};
            for (Slot slot : getMenu().slots) {
                ItemStack stack = slot.getItem();
                if (!(stack.getItem() instanceof BlockItem block) || !(block.getBlock() instanceof ShulkerBoxBlock)) continue;
                if (top + 67 > bottom) {
                    if (++column >= columns.length) break;
                    top = 20;
                }
                int left = columns[column];
                kura$extractStorage(context, stack, left, top);
                kura$clickableSlots.put(new Render2DEngine.Rectangle(left, top, left + 176, top + 67), slot.index);
                top += 67;
            }
        }
        if (hoveredSlot != null && getMenu().getCarried().isEmpty()
                && ToolTips.INSTANCE.getStorage().getValue() && ToolTips.INSTANCE.hasItems(hoveredSlot.getItem())) {
            int left = Math.clamp(mouseX + 8, 0, Math.max(0, context.guiWidth() - 176));
            int top = Math.max(0, mouseY - 82);
            kura$extractStorage(context, hoveredSlot.getItem(), left, top);
        }
    }

    @Unique
    private void kura$extractStorage(GuiGraphicsExtractor context, ItemStack stack, int left, int top) {
        int tint = 0xFFFFFFFF;
        if (stack.getItem() instanceof BlockItem block && block.getBlock() instanceof ShulkerBoxBlock shulker && shulker.getColor() != null) {
            tint = 0xFF000000 | shulker.getColor().getTextureDiffuseColor();
        }
        context.blit(RenderPipelines.GUI_TEXTURED, CONTAINER_BACKGROUND, left, top, 0, 0, 176, 67, 176, 67, tint);
        var items = ToolTips.INSTANCE.previewItems(stack, minecraft.level);
        for (int index = 0; index < items.size(); index++) {
            ItemStack item = items.get(index);
            if (item.isEmpty()) continue;
            int x = left + 8 + index % 9 * 18;
            int y = top + 7 + index / 9 * 18;
            context.item(item, x, y);
            context.itemDecorations(font, item, x, y);
        }
    }

    @Inject(method = "extractTooltip", at = @At("HEAD"), cancellable = true)
    private void kura$extractMapPreview(GuiGraphicsExtractor context, int mouseX, int mouseY, CallbackInfo info) {
        kura$extractStoragePreviews(context, mouseX, mouseY);
        if (!ToolTips.INSTANCE.isEnabled() || !ToolTips.INSTANCE.getMaps().getValue() || hoveredSlot == null
                || !getMenu().getCarried().isEmpty() || minecraft.level == null) return;
        ItemStack stack = hoveredSlot.getItem();
        if (!stack.is(Items.FILLED_MAP)) return;
        var id = stack.get(DataComponents.MAP_ID);
        if (id == null) return;
        var data = MapItem.getSavedData(id, minecraft.level);
        if (data == null) return;
        int left = Math.clamp(mouseX + 8, 0, Math.max(0, context.guiWidth() - 100));
        int top = Math.clamp(mouseY - 12, 0, Math.max(0, context.guiHeight() - 100));
        context.nextStratum();
        context.blit(RenderPipelines.GUI_TEXTURED, MAP_BACKGROUND, left, top, 0, 0, 100, 100, 100, 100);
        MapRenderState state = new MapRenderState();
        minecraft.getMapRenderer().extractRenderState(id, data, state);
        context.pose().pushMatrix();
        try {
            context.pose().translate(left + 8, top + 8).scale(84f / 128f);
            context.map(state);
        } finally {
            context.pose().popMatrix();
        }
        info.cancel();
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void kura$clickPreview(MouseButtonEvent event, boolean doubleClick, CallbackInfoReturnable<Boolean> info) {
        if (!ToolTips.INSTANCE.isEnabled() || minecraft.player == null) return;
        if (event.button() == InputConstants.MOUSE_BUTTON_MIDDLE && hoveredSlot != null && getMenu().getCarried().isEmpty()
                && ToolTips.INSTANCE.getMiddleClickOpen().getValue()) {
            ItemStack stack = hoveredSlot.getItem();
            if (stack.getItem() instanceof BlockItem block && ToolTips.INSTANCE.hasItems(stack)) {
                ItemStack[] items = ToolTips.INSTANCE.previewItems(stack, minecraft.level).toArray(ItemStack[]::new);
                var inventory = minecraft.player.getInventory();
                minecraft.gui.setScreen(new PeekScreen(new ShulkerBoxMenu(0, inventory, new SimpleContainer(items)), inventory, stack.getHoverName(), block.getBlock()));
                info.setReturnValue(true);
                return;
            }
        }
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT || !ToolTips.INSTANCE.getShulkerRegear().getValue()
                || minecraft.gameMode == null || minecraft.player.containerMenu != getMenu()) return;
        for (var entry : kura$clickableSlots.entrySet()) {
            if (!entry.getKey().contains(event.x(), event.y())) continue;
            minecraft.gameMode.handleContainerInput(getMenu().containerId, entry.getValue(), 0, ContainerInput.PICKUP, minecraft.player);
            info.setReturnValue(true);
            return;
        }
    }
}
