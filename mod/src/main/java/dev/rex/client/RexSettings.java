package dev.rex.client;

/** Client-wide settings. */
final class RexSettings {
    static float zoomStrength = 4.0f;
    static float lowHealthThreshold = 6.0f;
    static int hudOpacity = 128;
    static float chromaSeconds = 4.0f;
    static int dotSize = 2;
    static int menuSize = 0;          // -1 smaller, 0 automatic, 1 bigger
    static boolean smoothHud = false; // Rex font on the HUD instead of Minecraft's
    static boolean blur = true;
    static boolean clicks = true;

    static int hudRate = 60;          // how often Ultra Boost rebuilds the HUD
    static float farScale = 1;        // how far away small things stay visible with Ultra Boost
    static int fakeFps = 10;          // Fake FPS multiplier
    static int chaosSeconds = 12;

    static boolean social = false;    // Rex Friends is off until the player turns it on
    static boolean shareServer = true, socialNotes = true, seeCosmetics = true;

    private RexSettings() { }

    static void reset() {
        zoomStrength = 4.0f;
        lowHealthThreshold = 6.0f;
        hudOpacity = 128;
        chromaSeconds = 4.0f;
        dotSize = 2;
        menuSize = 0;
        smoothHud = false;
        blur = clicks = true;
        hudRate = 60;
        farScale = 1;
        fakeFps = 10;
        chaosSeconds = 12;
        Theme.accent = 5;
        Config.save();
    }
}
