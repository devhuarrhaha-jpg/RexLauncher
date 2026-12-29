package dev.rex.client;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

public final class Logo {
    public static boolean on() { return Module.LOGO.on; }

    public static Component prefix(Component name) {
        return Component.empty()
                .append(Component.literal("\uE0FF ").withStyle(ChatFormatting.WHITE))
                .append(name);
    }
}
