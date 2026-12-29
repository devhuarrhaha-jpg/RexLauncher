package dev.rex.client;

import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Everything on the HUD that has no reason to exist. */
public final class Fun {
    private static final Random RND = new Random();
    private static long last;

    private Fun() { }

    static void init() {
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (level.isClientSide() && Module.MONTAGE.on && entity instanceof LivingEntity l) hit(l);
            return InteractionResult.PASS;
        });
    }

    static void play(SoundEvent s, float pitch, float volume) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(s, pitch, volume));
    }

    private static double now() { return System.nanoTime() / 1e9; }
    private static <T> T any(T[] a) { return a[RND.nextInt(a.length)]; }

    /** The frame rate everyone else gets to see. */
    public static int fps(Minecraft mc) {
        int real = mc.getFps();
        if (!Module.FAKEFPS.on) return real;
        return Math.max(1, real * RexSettings.fakeFps + (int) (Math.sin(now() * 1.7) * RexSettings.fakeFps * 3) + (int) (now() * 3) % 7);
    }

    static void render(Ui ui, Minecraft mc) {
        long n = System.nanoTime();
        float dt = Math.min(.1f, (n - last) / 1e9f);
        last = n;
        if (mc.isPaused()) dt = 0;
        if (Module.BRAINROT.on) brainrot(ui);
        if (Phone.pinned != null && !(mc.screen instanceof Phone)) Phone.pip(ui);
        if (Module.BOUNCER.on) bouncer(ui, dt);
        if (Module.POPUPS.on) popups(ui); else POPUPS.clear();
        if (Module.DUCK.on) duck(ui, dt);
        if (Module.VILLAGER.on) villager(ui, dt);
        if (Module.MONTAGE.on) montage(ui, mc, dt); else tags.clear();
        Module c = Effects.chaos();
        if (c != null) {
            int w = Math.max(90, ui.font.width("Chaos: " + c.label) + 16), x = (ui.width - w) / 2;
            ui.round(x, 6, w, 17, 4, 0xC00B0C0E);
            HudItem.line(ui, "Chaos: " + c.label, x + 8, 9, java.awt.Color.HSBtoRGB((float) (now() * .4 % 1), .6f, 1));
            ui.fill(x + 3, 21, Math.round((w - 6) * Math.clamp(Effects.chaosLeft(), 0f, 1f)), 1, 0xFFFFFFFF);
        }
    }

    // Bouncing logo

    private static float bx = 40, by = 30, vx = 38, vy = 31;
    private static int corners, bounceColor = 1;
    private static double wallX, wallY, party;

    private static void bouncer(Ui ui, float dt) {
        int w = 51, h = 21;
        bx += vx * dt;
        by += vy * dt;
        boolean hit = false;
        if (bx < 0 || bx > ui.width - w) {
            vx = bx < 0 ? Math.abs(vx) : -Math.abs(vx);
            wallX = now();
            hit = true;
        }
        if (by < 0 || by > ui.height - h) {
            vy = by < 0 ? Math.abs(vy) : -Math.abs(vy);
            wallY = now();
            hit = true;
        }
        bx = Math.clamp(bx, 0, Math.max(0, ui.width - w));
        by = Math.clamp(by, 0, Math.max(0, ui.height - h));
        if (hit) {
            bounceColor++;
            if (Math.abs(wallX - wallY) < .12 && now() - party > 1) {
                corners++;
                party = now();
                play(SoundEvents.PLAYER_LEVELUP, 1.2f, .5f);
            }
        }
        ui.wordmark((int) bx, (int) by, 3, java.awt.Color.HSBtoRGB(bounceColor * .17f, .6f, 1));
        if (now() - party < 4) Hud.pill(ui, "CORNER! That's " + corners, ui.height / 3, 0xFFFFD23F);
    }

    // Popup ads

    private record Popup(String title, String text, String button, int color, float px, float py, double born, double life) { }

    private static final List<Popup> POPUPS = new ArrayList<>();
    private static double nextPopup;
    private static final String[][] ADS = {
            {"Congratulations!!!", "You are the 1,000,000th player to mine this block. Claim 1 (one) dirt.", "CLAIM DIRT"},
            {"Hot creepers near you", "14 lonely creepers within 5 blocks want to meet you.", "Hug"},
            {"Download more RAM", "Your RAM is only full of Minecraft. Get 512 GB more, free, trust us.", "RAM ME"},
            {"Steve hates this trick", "Local miner finds diamonds with one weird pickaxe.", "Tell me more"},
            {"Your bed has expired", "Renew your Sleep+ plan to skip more nights.", "Stay awake"},
            {"Emerald loan approved", "Borrow 1 emerald today. Pay back 400 tomorrow. Villager approved.", "Hmm"},
            {"System32 found in chest", "A strange item was found in your chest. Eat it?", "Eat"},
            {"We've been trying to reach you", "It's about your minecart's extended warranty.", "Hang up"},
            {"Cookie notice", "This cave uses cookies. 8 wheat and 1 cocoa bean each.", "Accept all"},
            {"Rate your last death", "How was falling into lava? Your feedback is important.", "5 stars"},
            {"Free V-Blocks", "Enter your cow's name and birthday to continue.", "Moo"},
            {"FPS booster 9000", "Made from 100% organic frames. Side effects include duck.", "Boost"}};

    private static void popups(Ui ui) {
        double t = now();
        if (t > nextPopup) {
            nextPopup = t + 4 + RND.nextDouble() * 6;
            if (POPUPS.size() < 6) {
                String[] a = any(ADS);
                POPUPS.add(new Popup(a[0], a[1], a[2], java.awt.Color.HSBtoRGB(RND.nextFloat(), .65f, .75f), RND.nextFloat(), RND.nextFloat(), t, 7 + RND.nextDouble() * 5));
                play(SoundEvents.UI_TOAST_IN, 1.6f, .5f);
            }
        }
        POPUPS.removeIf(p -> t - p.born > p.life);
        for (Popup p : POPUPS) {
            float in = (float) Math.min(1, Math.min((t - p.born) * 6, (p.life - (t - p.born)) * 6));
            int w = 150, h = 74, x = Math.round(p.px * (ui.width - w)), y = Math.round(p.py * (ui.height - h - 60));
            ui.g.pose().pushMatrix();
            ui.g.pose().translate(x + w / 2f, y + h / 2f);
            ui.g.pose().scale(in, in);
            ui.g.pose().translate(-w / 2f, -h / 2f);
            ui.fill(2, 2, w, h, 0x60000000);
            ui.fill(0, 0, w, h, 0xFFF4F4F6);
            ui.fill(0, 0, w, 13, p.color);
            ui.text(ui.fit(p.title, w - 24, "bold"), 5, 7, "bold", 0xFFFFFFFF);
            ui.fill(w - 13, 2, 10, 9, 0xFFE0453A);
            ui.icon(Icons.X, w - 8, 6, 0xFFFFFFFF);
            int ty = 22;
            for (String s : ui.wrap(p.text, w - 14, "text")) {
                ui.text(s, 7, ty, "text", 0xFF24262B);
                ty += 10;
            }
            int bw = ui.width(p.button, "bold") + 18;
            float wob = (float) Math.sin(t * 9) * 1.2f;
            ui.round((w - bw) / 2 + Math.round(wob), h - 18, bw, 14, 4, 0xFF2FA84F);
            ui.centre(p.button, w / 2 + Math.round(wob), h - 11, "bold", 0xFFFFFFFF);
            ui.g.pose().popMatrix();
        }
    }

    // Desk duck

    private static float dx = 60, dy = 120, goalX = 200, goalY = 150;
    private static double duckUntil, sayUntil;
    private static String say = "";
    private static final List<float[]> STEPS = new ArrayList<>();
    private static final String[] QUACKS = {"quack", "QUACK", "I live here now", "nice FPS. shame if someone sat on it", "bread?", "I ate your hotbar",
            "this HUD is mine", "you missed a diamond back there", "am duck", "stop digging down", "quack (threatening)", "I have seen your chests", "I'm in your walls", "bread. now."};
    private static final String[] DUCK_A = {"   ggg   ", "  gggkg  ", "  ggggyyy", "   www   ", "bbbbwbb  ", "bbllbbbb ", " blllbb  ", "  bbbb   ", "  o  o   "};

    private static void duck(Ui ui, float dt) {
        double t = now();
        float ox = goalX - dx, oy = goalY - dy, far = (float) Math.hypot(ox, oy);
        boolean walking = t > duckUntil && far > 3;
        if (walking) {
            float v = Math.min(far, 46 * dt);
            dx += ox / far * v;
            dy += oy / far * v;
            if (STEPS.isEmpty() || Math.hypot(STEPS.getLast()[0] - dx, STEPS.getLast()[1] - dy) > 9) STEPS.add(new float[]{dx, dy, (float) (t % 1e5)});
        } else if (t > duckUntil) {
            goalX = 10 + RND.nextFloat() * Math.max(20, ui.width - 40);
            goalY = 20 + RND.nextFloat() * Math.max(20, ui.height - 60);
            duckUntil = t + 1 + RND.nextDouble() * 3;
            if (RND.nextFloat() < .6f) {
                say = any(QUACKS);
                sayUntil = t + 3;
                play(SoundEvents.CHICKEN_AMBIENT, .7f + RND.nextFloat() * .2f, .4f);
            }
        }
        STEPS.removeIf(s -> t % 1e5 - s[2] > 6);
        int side = 0;
        for (float[] s : STEPS) {
            int a = Math.round(120 * (1 - (float) (t % 1e5 - s[2]) / 6));
            int sx = (int) s[0] + 8 + (side++ % 2) * 5, sy = (int) s[1] + 16;
            ui.fill(sx, sy, 3, 1, a << 24 | 0x3A2A1A);
            ui.fill(sx + 1, sy - 1, 1, 3, a << 24 | 0x3A2A1A);
        }
        int bob = walking ? (int) (t * 8) % 2 : 0;
        String key = "gkywblo";
        int[] col = {0xFF1F7A45, 0xFF111111, 0xFFF2B233, 0xFFF4F4F4, 0xFF9A7B5C, 0xFF6F563F, 0xFFE8862E};
        boolean flip = goalX < dx;
        for (int j = 0; j < DUCK_A.length; j++) {
            String r = DUCK_A[j];
            for (int i = 0; i < r.length(); i++) {
                int k = key.indexOf(r.charAt(flip ? r.length() - 1 - i : i));
                if (k >= 0) ui.fill((int) dx + i * 2, (int) dy + j * 2 - (j < 8 ? bob : 0), 2, 2, col[k]);
            }
        }
        if (t < sayUntil) {
            int w = ui.width(say, "bold") + 12, x = Math.clamp((int) dx + 9 - w / 2, 2, Math.max(2, ui.width - w - 2)), y = Math.max(2, (int) dy - 20);
            ui.round(x, y, w, 15, 5, 0xFFF7F7F5);
            ui.fill((int) dx + 8, y + 15, 3, 2, 0xFFF7F7F5);
            ui.text(say, x + 6, y + 7, "bold", 0xFF1B1D21);
        }
    }

    // Surprise villager

    private static final Identifier FACE = Identifier.withDefaultNamespace("textures/entity/villager/villager.png");
    private static double nextVisit, visitAt = -10;
    private static int fromSide;

    private static void villager(Ui ui, float dt) {
        double t = now();
        if (nextVisit == 0) nextVisit = t + 5;
        if (t > nextVisit) {
            nextVisit = t + 15 + RND.nextDouble() * 60;
            visitAt = t;
            fromSide = RND.nextInt(3);
            play(SoundEvents.VILLAGER_AMBIENT, .8f + RND.nextFloat() * .3f, .8f);
        }
        double k = t - visitAt;
        if (k > 2.4) return;
        float in = (float) Math.clamp(Math.min(k * 5, (2.4 - k) * 5), 0, 1);
        int s = Math.max(6, ui.height / 26), w = 8 * s, h = 10 * s;
        int x = fromSide == 0 ? Math.round(-w + w * in * .9f) : fromSide == 1 ? Math.round(ui.width - w * in * .9f) : (ui.width - w) / 2;
        int y = fromSide == 2 ? Math.round(ui.height - h * in * .85f) : ui.height / 2 - h / 2;
        ui.g.blit(RenderPipelines.GUI_TEXTURED, FACE, x, y, 8, 8, w, h, 8, 10, 64, 64, 0xFFFFFFFF);
        ui.g.blit(RenderPipelines.GUI_TEXTURED, FACE, x + 3 * s, y + 7 * s, 26, 2, 2 * s, 4 * s, 2, 4, 64, 64, 0xFFFFFFFF);
        if (k > .4) ui.centre("Hmm.", x + w / 2, Math.max(10, y - 10), "head", 0xFFFFFFFF);
    }

    // Montage mode

    private static final class Tag {
        String text;
        float x, y, vx, vy, turn;
        double born;
        int color;
    }

    private static final List<Tag> tags = new ArrayList<>();
    private static double hitAt = -10, comboAt, bigAt = -10;
    private static int combo;
    private static LivingEntity victim;
    private static final String[] WORDS = {"+100", "360!", "NO SCOPE", "BOOM", "SKILL", "OH BABY", "WOMBO", "EZ", "+1 AURA", "CALCULATED", "GET BLOCKED", "CRITICAL", "TOO CLEAN", "HE'S CRACKED"};

    private static void hit(LivingEntity e) {
        double t = now();
        combo = t - comboAt < 2.5 ? combo + 1 : 1;
        comboAt = hitAt = t;
        victim = e;
        play(SoundEvents.ARROW_HIT_PLAYER, Math.min(2, .8f + combo * .08f), .6f);
        for (int i = 0; i < Math.min(3, 1 + combo / 3); i++) {
            Tag g = new Tag();
            g.text = any(WORDS);
            g.vx = (RND.nextFloat() - .5f) * 190;
            g.vy = -60 - RND.nextFloat() * 90;
            g.turn = (RND.nextFloat() - .5f) * .7f;
            g.color = java.awt.Color.HSBtoRGB(RND.nextFloat(), .6f, 1);
            g.born = t;
            tags.add(g);
        }
        if (combo % 5 == 0) play(SoundEvents.GOAT_HORN_SOUND_VARIANTS.get(RND.nextInt(4)).value(), 1.8f, .5f);
    }

    private static void montage(Ui ui, Minecraft mc, float dt) {
        double t = now();
        if (victim != null && (victim.isDeadOrDying() || victim.isRemoved())) {
            if (t - hitAt < 1.5) {
                bigAt = t;
                play(SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, 1, .8f);
            }
            victim = null;
        }
        float cx = ui.width / 2f, cy = ui.height / 2f;
        float mark = (float) Math.clamp(1 - (t - hitAt) * 4, 0, 1);
        if (mark > 0) {
            for (int i = 0; i < 4; i++) {
                ui.g.pose().pushMatrix();
                ui.g.pose().translate(cx, cy);
                ui.g.pose().rotate((float) (Math.PI / 4 + i * Math.PI / 2));
                ui.fill(5 + Math.round(4 * mark), -1, 8, 2, Ui.withAlpha(0xFFFFFFFF, mark));
                ui.g.pose().popMatrix();
            }
        }
        tags.removeIf(g -> t - g.born > 1.3);
        for (Tag g : tags) {
            g.x += g.vx * dt;
            g.y += g.vy * dt;
            g.vy += 170 * dt;
            float a = (float) Math.clamp((1.3 - (t - g.born)) * 3, 0, 1), s = (float) Math.min(1.5, (t - g.born) * 10);
            ui.g.pose().pushMatrix();
            ui.g.pose().translate(cx + g.x, cy + g.y);
            ui.g.pose().rotate(g.turn);
            ui.g.pose().scale(s, s);
            ui.centre(g.text, 1, 1, "head", Ui.withAlpha(0xFF000000, a));
            ui.centre(g.text, 0, 0, "head", Ui.withAlpha(g.color, a));
            ui.g.pose().popMatrix();
        }
        if (combo > 1 && t - comboAt < 2.5) {
            ui.g.pose().pushMatrix();
            ui.g.pose().translate(cx + 70, cy - 40);
            ui.g.pose().rotate(-.12f);
            float s = 1.4f + .5f * mark;
            ui.g.pose().scale(s, s);
            ui.centre(combo + "x COMBO", 0, 0, "head", java.awt.Color.HSBtoRGB((float) (t % 1), .7f, 1));
            ui.g.pose().popMatrix();
        }
        double big = t - bigAt;
        if (big < 2.4) {
            float k = (float) Math.clamp(Math.min(big * 5, (2.4 - big) * 4), 0, 1);
            int bar = Math.round(ui.height * .12f * k);
            ui.fill(0, 0, ui.width, bar, 0xFF000000);
            ui.fill(0, ui.height - bar, ui.width, bar, 0xFF000000);
            ui.g.pose().pushMatrix();
            ui.g.pose().translate(cx, cy - 20);
            float s = (float) (3 + big * .25);
            ui.g.pose().scale(s, s);
            ui.centre("DELETED", 1, 1, "head", Ui.withAlpha(0xFF000000, k));
            ui.centre("DELETED", 0, 0, "head", Ui.withAlpha(0xFFFF4D5E, k));
            ui.g.pose().popMatrix();
        }
    }

    // Brainrot mode

    private static final String[] STORY = ("so I was mining at bedrock right and my villager looks at me and goes hmm and I said excuse me and he said hmm again so I "
            + "called his manager who was ALSO a villager and he goes HMM and long story short I now own 38 lecterns a boat and half a llama anyway my grandma "
            + "says creepers are just shy cats and honestly she has 400 hours in this game so who am I to argue wait is that a diamond no it's lapis it's always lapis").split(" ");

    private static void brainrot(Ui ui) {
        double t = now();
        int h = ui.height * 6 / 10, w = h * 9 / 16, x = ui.width - w - 6, y = 6 + (ui.height - h) / 6;
        Canvas a = Canvas.get("brainrot", 72, 96), b = Canvas.get("brainrot2", 72, 32);
        Scenes.runner(a, t);
        Scenes.slime(b, t);
        ui.fill(x - 2, y - 2, w + 4, h + 4, 0xFF0B0C0E);
        a.draw(ui, x, y, w, h * 3 / 4);
        b.draw(ui, x, y + h * 3 / 4, w, h - h * 3 / 4);
        int i = (int) (t * 3.2) % STORY.length, from = i / 3 * 3;
        ui.g.pose().pushMatrix();
        ui.g.pose().translate(x + w / 2f, y + h * .44f);
        int total = 0;
        for (int k = from; k < Math.min(STORY.length, from + 3); k++) total += ui.width(STORY[k].toUpperCase(), "head") + 5;
        float s = Math.min(1.1f, (w - 6f) / total);
        ui.g.pose().scale(s, s);
        int tx = -total / 2;
        for (int k = from; k < Math.min(STORY.length, from + 3); k++) {
            String word = STORY[k].toUpperCase();
            for (int o = 0; o < 4; o++) ui.text(word, tx + (o % 2 * 2 - 1), o / 2 * 2 - 1, "head", 0xFF000000);
            ui.text(word, tx, 0, "head", k == i ? 0xFFFFE23F : 0xFFFFFFFF);
            tx += ui.width(word, "head") + 5;
        }
        ui.g.pose().popMatrix();
    }
}
