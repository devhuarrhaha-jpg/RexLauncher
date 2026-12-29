package dev.rex.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;

/** The highlight colour shared by the menu and the HUD. */
final class Theme {
    static final int[] ACCENTS = {0xFFFFB224, 0xFF46C8EF, 0xFF5FD39A, 0xFFC99BFF, 0xFFFF7088, 0xFF7CC653, 0xFFFF7A45, 0xFFF0F1EF};
    static final String[] NAMES = {"Amber", "Sky", "Mint", "Violet", "Rose", "Grass", "Ember", "Snow"};
    static int accent = 5;

    private Theme() { }

    static int accent() { return ACCENTS[Math.floorMod(accent, ACCENTS.length)]; }

    static void click() {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.4f, 0.12f));
    }
}
