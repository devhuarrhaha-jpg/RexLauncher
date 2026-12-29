package dev.rex.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.ClientAsset;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerSkin;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Every cosmetic. All of them are built from boxes or painted in code, so there are no files to download. */
public final class Wear {
    static final String[] SLOTS = {"hat", "face", "back", "pet", "trail"}, NAMES = {"Hats", "Face", "Back", "Pets", "Trails"};

    interface Shape { void draw(Boxes b, float t, AvatarRenderState s); }
    interface Cloth { void paint(Canvas c, double t); }

    /** Exactly one of shape, cape and trail is set. */
    record Item(String id, String slot, String name, Shape shape, Cloth cape, ParticleOptions trail) { }

    static final Map<String, Item> ALL = new LinkedHashMap<>();

    private Wear() { }

    static List<Item> in(String slot) { return ALL.values().stream().filter(i -> i.slot.equals(slot)).toList(); }

    static Item get(Map<String, String> worn, String slot) {
        Item i = ALL.get(worn.getOrDefault(slot, ""));
        return i != null && i.slot.equals(slot) ? i : null; // a newer Rex may have ones we don't know
    }

    private static void shape(String slot, String id, String name, Shape s) { ALL.put(id, new Item(id, slot, name, s, null, null)); }
    private static void cape(String id, String name, Cloth c) { ALL.put(id, new Item(id, "back", name, null, c, null)); }
    private static void trail(String id, String name, ParticleOptions p) { ALL.put(id, new Item(id, "trail", name, null, null, p)); }

    /** Draws coloured boxes in model units: 16 to a block, y points down, the face looks along -z. */
    static final class Boxes {
        final PoseStack at = new PoseStack();
        private final VertexConsumer out;
        private int light;
        private final int lit;

        Boxes(PoseStack.Pose pose, VertexConsumer out, int light) {
            at.last().set(pose);
            at.scale(1 / 16f, 1 / 16f, 1 / 16f);
            this.out = out;
            this.light = lit = light;
        }

        Boxes glow(boolean on) {
            light = on ? 0xF000F0 : lit;
            return this;
        }

        void box(double x, double y, double z, double w, double h, double d, int c) {
            float a = (float) x, b = (float) y, e = (float) z, f = (float) (x + w), g = (float) (y + h), i = (float) (z + d);
            c |= 0xFF000000;
            quad(c, 0, -1, 0, a, b, i, f, b, i, f, b, e, a, b, e);
            quad(c, 0, 1, 0, a, g, e, f, g, e, f, g, i, a, g, i);
            quad(c, 0, 0, -1, a, b, e, f, b, e, f, g, e, a, g, e);
            quad(c, 0, 0, 1, f, b, i, a, b, i, a, g, i, f, g, i);
            quad(c, -1, 0, 0, a, b, i, a, b, e, a, g, e, a, g, i);
            quad(c, 1, 0, 0, f, b, e, f, b, i, f, g, i, f, g, e);
        }

        private void quad(int c, float nx, float ny, float nz, float... p) {
            var pose = at.last();
            for (int k = 3; k >= 0; k--) // this way round, or the shader lights the inside
                out.addVertex(pose, p[k * 3], p[k * 3 + 1], p[k * 3 + 2]).setColor(c).setUv(k == 0 || k == 3 ? 0 : 1, k < 2 ? 0 : 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        }

        void turn(Axis axis, double degrees, Runnable body) { turn(axis, degrees, 0, 0, 0, body); }

        /** Rotates whatever body draws around a point. */
        void turn(Axis axis, double degrees, double x, double y, double z, Runnable body) {
            at.pushPose();
            at.translate(x, y, z);
            at.mulPose(axis.rotationDegrees((float) degrees));
            at.translate(-x, -y, -z);
            body.run();
            at.popPose();
        }
    }

    static {
        // Hats sit on top of the head: y -8 is the crown, and x and z run from -4 to 4.
        shape("hat", "crown", "Crown", (b, t, s) -> {
            b.box(-4.5, -11, -4.5, 9, 3, .8, 0xF2C230);
            b.box(-4.5, -11, 3.7, 9, 3, .8, 0xD9A51E);
            b.box(-4.5, -11, -3.7, .8, 3, 7.4, 0xE4B328);
            b.box(3.7, -11, -3.7, .8, 3, 7.4, 0xE4B328);
            for (int i = -1; i <= 1; i++) for (int k = -1; k <= 1; k += 2) {
                b.box(i * 3.6 - .7, -13, k * 4.1 - .4, 1.4, 2, .8, 0xF7D257);
                b.box(k * 4.1 - .4, -13, i * 3.6 - .7, .8, 2, 1.4, 0xF7D257);
            }
            b.box(-.8, -10.2, -4.8, 1.6, 1.6, .5, 0xE0384C);
            b.box(-3.4, -10, -4.7, 1.1, 1.1, .4, 0x3D8BE0);
            b.box(2.3, -10, -4.7, 1.1, 1.1, .4, 0x3D8BE0);
        });
        shape("hat", "tophat", "Top hat", (b, t, s) -> {
            b.box(-6, -9, -6, 12, 1, 12, 0x17181C);
            b.box(-4, -16, -4, 8, 7, 8, 0x1E2026);
            b.box(-4.1, -11, -4.1, 8.2, 2, 8.2, 0xB3263A);
        });
        shape("hat", "cone", "Traffic cone", (b, t, s) -> {
            b.box(-5, -9, -5, 10, 1, 10, 0xE8601C);
            for (int i = 0; i < 6; i++) {
                double r = 3.6 - i * .55;
                b.box(-r, -11 - i * 2, -r, r * 2, 2, r * 2, i == 1 || i == 3 ? 0xF4F4F4 : 0xF47A2A);
            }
        });
        shape("hat", "propeller", "Propeller cap", (b, t, s) -> {
            int[] c = {0xE0453A, 0xF2C230, 0x3D8BE0, 0x4FB85A};
            for (int i = 0; i < 4; i++) b.box(i % 2 * 4.2 - 4.2, -10, i / 2 * 4.2 - 4.2, 4.2, 2.2, 4.2, c[i]);
            b.box(-3, -11, -3, 6, 1, 6, 0xF2C230);
            b.box(-3.5, -8.6, -7.2, 7, .7, 3, 0xE0453A);
            b.box(-.4, -13, -.4, .8, 2, .8, 0x5A5E66);
            b.turn(Axis.YP, t * (18 + Math.min(40, s.walkAnimationSpeed * 40)), () -> {
                b.box(-5, -13.4, -.8, 4.6, .5, 1.6, 0xE0453A);
                b.box(.4, -13.4, -.8, 4.6, .5, 1.6, 0x3D8BE0);
            });
        });
        shape("hat", "halo", "Halo", (b, t, s) -> {
            double y = -12.5 + Math.sin(t * .1) * .5;
            b.glow(true);
            for (int i = 0; i < 12; i++) b.turn(Axis.YP, i * 30, () -> b.box(-1.25, y, -4.7, 2.5, .8, .8, 0xFFE58A));
            b.glow(false);
        });
        shape("hat", "party", "Party hat", (b, t, s) -> {
            int[] c = {0xD0509A, 0xF2C230, 0x4C8FD6, 0x4FB85A};
            for (int i = 0; i < 6; i++) {
                double r = 3.2 - i * .5;
                b.box(-r, -9.5 - i * 1.5, -r, r * 2, 1.5, r * 2, c[i % 4]);
            }
            b.box(-1, -19, -1, 2, 2, 2, 0xF4F4F4);
        });
        shape("hat", "fish", "Fish", (b, t, s) -> {
            double flop = Math.sin(t * .35) * (Math.sin(t * .05) > .2 ? 16 : 3);
            b.turn(Axis.YP, 20, () -> {
                b.box(-3, -11.5, -1.4, 6, 3.5, 2.8, 0xF07A2A);
                b.box(-1.5, -11.6, -1.5, 1.3, 3.7, 3, 0xFFFFFF);
                b.box(-4.4, -10.8, -1.1, 1.5, 2.4, 2.2, 0xF07A2A);
                b.box(-3.6, -10.9, -1.5, .9, .9, 3, 0x101010);
                b.box(-.5, -12.6, -.4, 2.5, 1.2, .8, 0xC4551A);
                b.turn(Axis.YP, flop, 3, -10, 0, () -> b.box(3, -11.8, -.4, 2.6, 4, .8, 0xC4551A));
            });
        });
        // Faces sit in front of z -4.
        shape("face", "shades", "Shades", (b, t, s) -> {
            b.box(-4.2, -5, -4.7, 8.4, .8, .5, 0x111215);
            b.box(-3.8, -4.6, -4.8, 3.2, 1.9, .6, 0x1B1D24);
            b.box(.6, -4.6, -4.8, 3.2, 1.9, .6, 0x1B1D24);
            b.box(-3.4, -4.4, -4.9, .9, .5, .2, 0x8FA0C0);
            b.box(1, -4.4, -4.9, .9, .5, .2, 0x8FA0C0);
            for (int k = -1; k <= 1; k += 2) b.box(k * 4.3 - .2, -4.9, -4.6, .4, .6, 5, 0x111215);
        });
        shape("face", "monocle", "Monocle", (b, t, s) -> {
            b.box(.7, -5.1, -4.7, 2.8, .4, .5, 0xF2C230);
            b.box(.7, -2.7, -4.7, 2.8, .4, .5, 0xF2C230);
            b.box(.5, -4.9, -4.7, .4, 2.4, .5, 0xF2C230);
            b.box(3.3, -4.9, -4.7, .4, 2.4, .5, 0xF2C230);
            for (int i = 0; i < 6; i++) b.box(3.6 + Math.sin(i * .9) * .4, -2.5 + i, -4.5, .3, .8, .3, 0xD9A51E);
        });
        shape("face", "clown", "Clown nose", (b, t, s) -> {
            b.box(-1, -3.2, -5.6, 2, 2, 1.7, 0xE0302E);
            b.box(-.7, -3, -5.8, .7, .6, .3, 0xFF8A80);
        });
        shape("face", "moustache", "Moustache", (b, t, s) -> {
            b.box(-2.4, -2.3, -4.7, 4.8, .9, .6, 0x3A2416);
            b.box(-3.6, -2.9, -4.7, 1.3, .9, .6, 0x3A2416);
            b.box(2.3, -2.9, -4.7, 1.3, .9, .6, 0x3A2416);
        });
        // Backs hang behind z 2, and y 0 is the shoulders.
        cape("cape_rex", "Rex cape", (c, t) -> {
            c.sky(0, c.h, 0x2C5A2E, 0x122414);
            both(c, (x, y) -> {
                c.fill(x, y, 40, 3, 0x7CC650);
                word(c, x + 5, y + 18, 2, 0x7CC650);
                c.fill(x + 5, y + 36, 30, 1, 0x4A7F35);
                c.fill(x, y + 61, 40, 3, 0x7CC650);
            });
        });
        cape("cape_sunset", "Sunset cape", (c, t) -> {
            c.sky(0, c.h, 0x3B2A6B, 0xFF9A5A);
            both(c, (x, y) -> {
                for (int j = 0; j < 64; j++) c.fill(x, y + j, 40, 1, Ui.mix(0xFF35276A, 0xFFFF8F56, j / 44f > 1 ? 1 : j / 44f));
                c.disc(x + 20, y + 34, 11, 0xFFE08A);
                for (int k = 0; k < 4; k++) c.fill(x + 6, y + 36 + k * 3, 28, 1, 0xF58A5A);
                c.fill(x, y + 46, 40, 18, 0x2A2350);
                for (int k = 0; k < 5; k++) c.fill(x + 20 - 5 + k, y + 48 + k * 3, 10 - 2 * k, 1, 0xFFB070);
            });
        });
        cape("cape_lava", "Lava cape", (c, t) -> {
            for (int j = 0; j < c.h; j += 4) for (int i = 0; i < c.w; i += 4) {
                double v = Math.sin(i * .13 + t * .9) + Math.sin(j * .17 - t * 1.3) + Math.sin((i + j) * .09 + t * .6);
                c.fill(i, j, 4, 4, v > 1.2 ? 0xFFE27A : v > .3 ? 0xFF9A2E : v > -.8 ? 0xD9481C : 0x6B1E14);
            }
        });
        cape("cape_galaxy", "Galaxy cape", (c, t) -> {
            c.sky(0, c.h, 0x120B2E, 0x3A1A5E);
            for (int i = 0; i < 150; i++) {
                double x = Math.abs(Math.sin(i * 127.1) * 43758.5) % 1 * c.w, y = Math.abs(Math.sin(i * 311.7) * 23421.3) % 1 * c.h;
                float glow = (float) (.5 + .5 * Math.sin(t * 1.5 + i));
                c.fill(x, y, i % 9 == 0 ? 2 : 1, i % 9 == 0 ? 2 : 1, Ui.mix(0xFF4A3A80, i % 4 == 0 ? 0xFFFFC8F0 : 0xFFFFFFFF, glow));
            }
        });
        cape("cape_racer", "Racing cape", (c, t) -> {
            c.clear(0x17181C);
            both(c, (x, y) -> {
                for (int j = 0; j < 3; j++) for (int i = 0; i < 10; i++) c.fill(x + i * 4, y + 52 + j * 4, 4, 4, (i + j) % 2 == 0 ? 0xF4F4F4 : 0x17181C);
                c.fill(x + 15, y, 4, 50, 0xE0302E);
                c.fill(x + 21, y, 4, 50, 0xE0302E);
            });
        });
        shape("back", "angel", "Angel wings", (b, t, s) -> wings(b, t, s, false));
        shape("back", "bat", "Bat wings", (b, t, s) -> wings(b, t, s, true));
        shape("back", "jetpack", "Jetpack", (b, t, s) -> {
            boolean on = !grounded(s);
            for (int k = -1; k <= 1; k += 2) {
                double x = k * 2.2;
                b.box(x - 1.6, 1, 2.2, 3.2, 8, 3.2, 0x8E949C);
                b.box(x - 1.1, .2, 2.7, 2.2, .8, 2.2, 0xE0453A);
                b.box(x - 1.1, 9, 2.7, 2.2, 1, 2.2, 0x44484F);
                double f = (on ? 5 : 1.2) + Math.sin(t * 1.7 + k) * (on ? 1.4 : .4);
                b.glow(true);
                b.box(x - .8, 10, 3, 1.6, f, 1.6, 0xFF9A2E);
                b.box(x - .4, 10, 3.4, .8, f * 1.4, .8, 0xFFE27A);
                b.glow(false);
            }
        });
        // Pets ride the shoulder: y 0 is where they stand, x 6 is its middle.
        shape("pet", "duck", "Duck", (b, t, s) -> pet(b, t, () -> {
            b.box(-1.5, -3, -1.6, 3, 2.2, 4, 0x9A7B5C);
            b.box(-1.6, -2.8, -.6, 3.2, 1.4, 2.4, 0x6F563F);
            b.box(-1, -4, -1.8, 2, 1.2, 1.6, 0xF4F4F4);
            b.box(-1.2, -6, -2.4, 2.4, 2.2, 2.4, 0x1F7A45);
            b.box(-.8, -4.9, -3.8, 1.6, .7, 1.5, 0xF2B233);
            b.box(-1.3, -5.4, -1.9, 2.6, .5, .5, 0x111111);
            b.box(-1, -.8, -.4, .6, .8, .8, 0xE8862E);
            b.box(.4, -.8, -.4, .6, .8, .8, 0xE8862E);
        }));
        shape("pet", "cat", "Black cat", (b, t, s) -> pet(b, t, () -> {
            b.box(-1.3, -2.8, -1.4, 2.6, 2.2, 4.2, 0x1B1C20);
            b.box(-1.5, -5, -3, 3, 2.5, 2.4, 0x202227);
            b.box(-1.5, -5.9, -2.4, .9, .9, .8, 0x202227);
            b.box(.6, -5.9, -2.4, .9, .9, .8, 0x202227);
            boolean blink = t % 90 < 4;
            for (int k = -1; k <= 1; k += 2) b.box(k * .8 - .35, blink ? -4 : -4.3, -3.1, .7, blink ? .2 : .7, .2, 0x9BE04A);
            b.box(-.25, -3.4, -3.1, .5, .3, .2, 0xE58A9A);
            for (int k = -1; k <= 1; k += 2) b.box(k * .8 - .4, -.8, -1.2, .8, .8, .8, 0x1B1C20);
            b.turn(Axis.YP, Math.sin(t * .12) * 25, 0, -2, 2.6, () -> {
                b.box(-.3, -2.6, 2.6, .6, .6, 2.4, 0x1B1C20);
                b.box(-.3, -4.4, 4.4, .6, 2, .6, 0x1B1C20);
            });
        }));
        shape("pet", "ghost", "Little ghost", (b, t, s) -> pet(b, t, () -> {
            double y = -2 + Math.sin(t * .12) * .8;
            b.glow(true);
            b.box(-1.7, y - 4, -1.7, 3.4, 4, 3.4, 0xF1F4FA);
            for (int k = 0; k < 3; k++) b.box(-1.7 + k * 1.3, y, -1.2 + k % 2, .8, .8 + Math.sin(t * .3 + k) * .4, 1.2, 0xDDE4F0);
            b.box(-1.1, y - 2.8, -1.9, .7, 1, .3, 0x20242E);
            b.box(.4, y - 2.8, -1.9, .7, 1, .3, 0x20242E);
            b.box(-.3, y - 1.5, -1.9, .6, .6, .3, 0x20242E);
            b.glow(false);
        }));
        shape("pet", "robot", "Robot", (b, t, s) -> pet(b, t, () -> {
            b.box(-1.4, -3, -1, 2.8, 2.4, 2, 0x9BA3AF);
            b.box(-1.7, -5.4, -1.4, 3.4, 2.2, 2.8, 0xC3C9D2);
            b.glow(true);
            b.box(-1.1, -4.8, -1.6, .8, .8, .3, 0x54D6FF);
            b.box(.3, -4.8, -1.6, .8, .8, .3, 0x54D6FF);
            b.box(-.4, -7, -.4, .8, .8, .8, t % 20 < 10 ? 0xFF5A4F : 0x7A2A28);
            b.glow(false);
            b.box(-.15, -6.4, -.15, .3, 1, .3, 0x6D7480);
            b.box(-1.2, -.6, -.6, .9, .6, 1.2, 0x5A5E66);
            b.box(.3, -.6, -.6, .9, .6, 1.2, 0x5A5E66);
            b.turn(Axis.XP, Math.sin(t * .1) * 30 - 20, 0, -2.6, 0, () -> b.box(1.4, -2.8, -.4, .6, 2, .8, 0x9BA3AF));
        }));
        trail("hearts", "Hearts", ParticleTypes.HEART);
        trail("flames", "Flames", ParticleTypes.FLAME);
        trail("soul", "Blue flames", ParticleTypes.SOUL_FIRE_FLAME);
        trail("stars", "Sparkles", ParticleTypes.END_ROD);
        trail("notes", "Music", ParticleTypes.NOTE);
        trail("snow", "Snow", ParticleTypes.SNOWFLAKE);
        trail("petals", "Petals", ParticleTypes.CHERRY_LEAVES);
        trail("clouds", "Clouds", ParticleTypes.CLOUD);
    }

    private static boolean grounded(AvatarRenderState s) {
        var level = Minecraft.getInstance().level;
        var e = level == null ? null : level.getEntity(s.id);
        return e == null || e.onGround() || e.isInWater();
    }

    private static void pet(Boxes b, float t, Runnable body) {
        b.at.pushPose();
        b.at.translate(6, 0, 0);
        body.run();
        b.at.popPose();
    }

    private static void wings(Boxes b, float t, AvatarRenderState s, boolean bat) {
        double flap = Math.sin(t * (grounded(s) ? .08 : .5)) * (grounded(s) ? 6 : 22);
        for (int k = -1; k <= 1; k += 2) {
            int side = k;
            b.turn(Axis.YP, side * (-28 - flap), side, 1, 2.4, () -> {
                if (bat) {
                    box(b, side, 1, 0, 11, 1, 0x2A2230);
                    for (int i = 0; i < 5; i++) {
                        box(b, side, 1 + i * 2.1, 1, 2.1, 10 - Math.abs(i - 1) * 1.7, i % 2 == 0 ? 0x5A2A48 : 0x6B3355);
                        box(b, side, 1 + i * 2.1, 1, .4, 10.6 - Math.abs(i - 1) * 1.7, 0x2A2230);
                    }
                } else for (int i = 0; i < 6; i++) {
                    box(b, side, 1 + i * 1.7, -1 + Math.abs(i - 2) * .5, 1.7, 11 - i * 1.3, i % 2 == 0 ? 0xFFFFFF : 0xE6EAF2);
                    box(b, side, 1 + i * 1.7, 10 - i * .9, 1.7, 1.2, 0xCDD5E4);
                }
            });
        }
    }

    private static void box(Boxes b, int side, double x, double y, double w, double h, int c) { b.box(side > 0 ? x : -x - w, y, 2.2, w, h, .5, c); }

    // Capes: a picture of 40 by 64 on both sides of the cloth, plus the matching elytra from the background

    private interface Art { void at(int x, int y); }

    private static void both(Canvas c, Art a) {
        a.at(4, 4);
        a.at(48, 4);
    }

    private static void word(Canvas c, int x, int y, int u, int color) {
        int[][] letters = {{0x7F, 0x09, 0x19, 0x29, 0x46}, {0x7F, 0x49, 0x49, 0x49, 0x41}, {0x63, 0x14, 0x08, 0x14, 0x63}};
        for (int n = 0; n < 3; n++) for (int col = 0; col < 5; col++) for (int row = 0; row < 7; row++)
            if ((letters[n][col] >> row & 1) == 1) c.fill(x + (n * 5.4 + col) * u, y + row * u, u, u, color);
    }

    private static final Map<String, Double> PAINTED = new java.util.HashMap<>();

    /** The player's skin with a Rex cape, or untouched. Called while Minecraft collects what to draw. */
    public static void dress(AvatarRenderState s, java.util.UUID id) {
        Item i = get(Social.worn(id), "back");
        if (i == null) return;
        if (i.cape == null) { // wings and jetpacks take the cape's place
            s.showCape = false;
            return;
        }
        Canvas c = Canvas.get(i.id, 256, 128);
        double t = Social.now();
        if (t - PAINTED.getOrDefault(i.id, -9.0) > .08) {
            PAINTED.put(i.id, t);
            i.cape.paint(c, t);
            c.upload();
        }
        Identifier tex = c.id();
        ClientAsset.Texture cloth = new ClientAsset.ResourceTexture(tex, tex);
        s.skin = new PlayerSkin(s.skin.body(), cloth, cloth, s.skin.model(), s.skin.secure());
        s.showCape = true;
    }

    // Trails

    static int spawned; // for tests

    static void tick(Minecraft mc) {
        if (mc.level == null || mc.isPaused()) return;
        for (AbstractClientPlayer p : mc.level.players()) {
            if (p.isInvisible() || p.isSpectator() || p.isCrouching()) continue;
            Item i = get(Social.worn(p.getUUID()), "trail");
            if (i == null) continue;
            double dx = p.getX() - p.xo, dz = p.getZ() - p.zo;
            if (dx * dx + dz * dz < .004 || mc.gameRenderer.getMainCamera().position().distanceToSqr(p.position()) > 1600) continue;
            if (p == mc.player && mc.options.getCameraType().isFirstPerson() && p.getXRot() < 30) continue; // don't sneeze in your own face
            var r = mc.level.random;
            // "true" shows it even when the particles option is set to minimal
            double k = r.nextDouble(); // anywhere along the last step, so fast players don't leave gaps
            mc.level.addParticle(i.trail, true, false, p.getX() - dx * (1 + k) + (r.nextDouble() - .5) * .6, p.getY() + .2 + r.nextDouble() * .7, p.getZ() - dz * (1 + k) + (r.nextDouble() - .5) * .6, 0, .02, 0);
            spawned++;
        }
    }
}
