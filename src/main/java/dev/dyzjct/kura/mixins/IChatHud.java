package dev.dyzjct.kura.mixins;

import net.minecraft.network.chat.Component;

public interface IChatHud {
    void kuraAddMessage(Component message, int id);
}
