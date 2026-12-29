package dev.rex.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.sounds.SoundEvents;
import org.lwjgl.glfw.GLFW;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** A phone you can use while the game keeps running around you. */
public class Phone extends RexScreen {
    private enum App {
        TV("CreepTV", Icons.TV, 0xFFB3263A), MUSIC("Music", Icons.MUSIC, 0xFF2FA85A), AI("AI Chat", Icons.BOT, 0xFF7A5AE0),
        SCROLL("DoomScroll", Icons.INFINITY, 0xFF1F2430), SNAKE("Snake", Icons.WORM, 0xFF4E9A3A), GHAST("Ghast Hop", Icons.GHOST, 0xFF4C8FD6),
        STONKS("Stonks", Icons.TRENDING_UP, 0xFFD08A1E), EFFECTS("Effects", Icons.SPARKLES, 0xFFD0509A), GAGS("Chaos", Icons.BIRD, 0xFF2D8E95);

        final String label, icon;
        final int color;
        App(String label, String icon, int color) {
            this.label = label;
            this.icon = icon;
            this.color = color;
        }
    }

    private static final int W = 212, H = 400;
    private static final Random RND = new Random();
    private static App app;
    private static long appAt;
    private int x, y, sx, sy, sw, sh; // the body, then the screen inside it

    Phone() {
        super("Rex Phone");
        chat.enter = this::sendChat;
    }

    private static double now() { return System.nanoTime() / 1e9; }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float delta) { // the game stays visible
        if (minecraft.level == null) renderPanorama(g, delta);
    }

    @Override
    protected void paint() {
        int h = Math.min(H, ui.height - 12);
        x = Math.min(ui.width - W - 40, ui.width * 62 / 100);
        y = (ui.height - h) / 2 + Math.round((1 - opening()) * 60);
        ui.round(x - 1, y - 1, W + 2, h + 2, 23, 0xFF4A4E57);
        ui.round(x, y, W, h, 22, 0xFF0A0B0D);
        sx = x + 7;
        sy = y + 7;
        sw = W - 14;
        sh = h - 14;
        ui.round(sx, sy, sw, sh, 16, app == null ? 0xFF1A2233 : 0xFF111316);
        clipped(sx, sy, sw, sh, () -> {
            if (app == null) home();
            else switch (app) {
                case TV -> tv();
                case MUSIC -> music();
                case AI -> ai();
                case SCROLL -> scroll();
                case SNAKE -> snake();
                case GHAST -> ghast();
                case STONKS -> stonks();
                case EFFECTS -> switches(Effects.ALL.keySet().stream().toList(), "Effects stack. Turn on five.");
                case GAGS -> switches(List.of(Module.CHAOS, Module.BRAINROT, Module.MONTAGE, Module.POPUPS, Module.DUCK, Module.BOUNCER, Module.VILLAGER, Module.FAKEFPS), "None of this helps you win.");
            }
        });
        // Round off the corners of apps that fill the whole screen.
        for (int j = 0; j < 14; j++) {
            int cut = 14 - (int) Math.round(Math.sqrt(14 * 14 - (13.5 - j) * (13.5 - j)));
            for (int side = 0; side < 2; side++) {
                int row = side == 0 ? sy + j : sy + sh - 1 - j;
                ui.fill(sx, row, cut, 1, 0xFF0A0B0D);
                ui.fill(sx + sw - cut, row, cut, 1, 0xFF0A0B0D);
            }
        }
        // Status bar and home bar sit on top of every app.
        boolean light = app == App.SCROLL || app == null;
        ui.text(java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")), sx + 12, sy + 10, "small", Ui.TEXT);
        String fps = Fun.fps(minecraft) + " FPS";
        ui.text(fps, sx + sw - 12 - ui.width(fps, "small"), sy + 10, "small", light ? Ui.TEXT : Ui.DIM);
        ui.round(x + W / 2 - 22, sy + 5, 44, 10, 5, 0xFF000000);
        boolean over = hover(x + W / 2 - 40, sy + sh - 12, 80, 12);
        ui.round(x + W / 2 - 28, sy + sh - 6, 56, 3, 1, over ? 0xFFFFFFFF : 0xB0FFFFFF);
        area(x + W / 2 - 40, sy + sh - 12, 80, 12, b -> go(null));
    }

    private void go(App a) {
        app = a;
        appAt = System.currentTimeMillis();
        typing = null;
        if (a == App.SNAKE) newSnake();
        if (a == App.GHAST) newGhast();
    }

    private int top() { return sy + 22; }
    private int bottom() { return sy + sh - 14; }

    private void bar(String name) {
        iconButton(sx + 6, top(), Icons.CHEVRON_LEFT, "Home", Ui.DIM, () -> go(null));
        ui.centre(name, sx + sw / 2, top() + 10, "bold", Ui.TEXT);
    }

    private void home() {
        double t = now();
        Canvas c = Canvas.get("wallpaper", 53, 100);
        c.sky(0, 100, 0x243B66, 0x0E1220);
        for (int i = 0; i < 3; i++) for (int k = 0; k < 53; k++) {
            double hh = 18 + i * 9 + Math.sin(k * .13 + t * (.12 + i * .05) + i * 2) * 5 + Math.sin(k * .31 + i) * 2;
            c.fill(k, 100 - 52 + i * 14 - hh * .4, 1, 100, new int[]{0x25406B, 0x1C3150, 0x142238}[i]);
        }
        c.draw(ui, sx, sy, sw, sh);
        String clock = java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"));
        ui.g.pose().pushMatrix();
        ui.g.pose().translate(sx + sw / 2f, sy + 58);
        ui.g.pose().scale(2, 2);
        ui.centre(clock, 0, 0, "head", 0xFFFFFFFF);
        ui.g.pose().popMatrix();
        ui.centre(minecraft.level == null ? "" : "Day " + minecraft.level.getDayTime() / 24000 + " of not touching grass", sx + sw / 2, sy + 84, "small", 0xFFC9D2E4);
        int cell = sw / 3, cy = sy + 112;
        App[] all = App.values();
        for (int i = 0; i < all.length; i++) {
            App a = all[i];
            int ix = sx + i % 3 * cell + cell / 2, iy = cy + i / 3 * 66;
            boolean over = hover(ix - 22, iy, 44, 56);
            float f = Ui.fade("app" + a, over);
            int s = 38 + Math.round(4 * f);
            ui.round(ix - s / 2, iy + 19 - s / 2, s, s, 10, a.color);
            ui.g.pose().pushMatrix();
            ui.g.pose().translate(ix, iy + 19);
            ui.g.pose().scale(1.7f, 1.7f);
            ui.icon(a.icon, 0, 0, 0xFFFFFFFF);
            ui.g.pose().popMatrix();
            ui.centre(a.label, ix, iy + 48, "small", 0xFFFFFFFF);
            area(ix - 22, iy, 44, 56, b -> go(a));
        }
    }

    // CreepTV

    private static Scenes.Show show;
    private static int episode;
    private static double playedAt, pausedAt = -1, asked;
    static Scenes.Show pinned;

    private static double clock() { return (pausedAt >= 0 ? pausedAt : now()) - playedAt; }

    private void watch(Scenes.Show s, int ep) {
        show = s;
        episode = ep;
        playedAt = now();
        asked = now();
        pausedAt = -1;
    }

    private void tv() {
        if (show == null) {
            bar("CreepTV");
            int cy = top() + 26;
            Scenes.Show hero = Scenes.SHOWS[(int) (System.currentTimeMillis() / 86400000L % Scenes.SHOWS.length)];
            Canvas big = Canvas.get("tvhero", 96, 54);
            hero.scene().paint(big, now() + 3);
            big.draw(ui, sx, cy, sw, sw * 54 / 96);
            int hy = cy + sw * 54 / 96;
            for (int i = 0; i < 24; i++) ui.fill(sx, hy - 48 + i * 2, sw, 2, (i * 10) << 24 | 0x111316);
            ui.text(hero.name(), sx + 10, hy - 18, "head", 0xFFFFFFFF);
            ui.text(hero.about(), sx + 10, hy - 3, "small", 0xFFD0D3D8);
            button(sx + 10, hy + 8, 70, Icons.PLAY, "Play", 0, () -> watch(hero, 0));
            int gy = hy + 38, gw = (sw - 28) / 2, n = 0;
            for (Scenes.Show s : Scenes.SHOWS) {
                if (s == hero) continue;
                int px = sx + 10 + n % 2 * (gw + 8), py = gy + n / 2 * (gw * 9 / 16 + 18);
                if (py + gw * 9 / 16 > bottom()) break;
                Canvas c = Canvas.get("poster" + s.name().hashCode(), 64, 36);
                boolean over = hover(px, py, gw, gw * 9 / 16 + 14);
                s.scene().paint(c, over ? now() : 4.4);
                c.draw(ui, px, py, gw, gw * 9 / 16);
                ui.text(ui.fit(s.name(), gw, "small"), px, py + gw * 9 / 16 + 7, "small", over ? 0xFFFFFFFF : Ui.DIM);
                area(px, py, gw, gw * 9 / 16 + 14, b -> watch(s, 0));
                n++;
            }
            return;
        }
        iconButton(sx + 6, top(), Icons.CHEVRON_LEFT, "All shows", Ui.DIM, () -> show = null);
        ui.centre(show.name(), sx + sw / 2, top() + 10, "bold", Ui.TEXT);
        int vy = top() + 28, vh = sw * 54 / 96;
        double t = clock();
        boolean still = now() - asked > 75;
        if (still && pausedAt < 0) pausedAt = now();
        Canvas c = Canvas.get("tv", 96, 54);
        show.scene().paint(c, t);
        c.draw(ui, sx, vy, sw, vh);
        subtitle(show, t, sx + sw / 2, vy + vh - 12, sw - 16);
        double part = t % 240 / 240;
        ui.fill(sx, vy + vh, sw, 2, 0xFF3A3E45);
        ui.fill(sx, vy + vh, (int) (sw * part), 2, 0xFFE0384C);
        if (still) {
            ui.fill(sx, vy, sw, vh, 0xC8000000);
            ui.centre("Are you still mining?", sx + sw / 2, vy + 34, "head", 0xFFFFFFFF);
            button(sx + 20, vy + 58, 70, null, "Yes", 0, () -> resume());
            button(sx + sw - 96, vy + 58, 76, null, "I live here", 1, () -> resume());
        }
        int cy = vy + vh + 14;
        ui.text("Episode " + (episode + 1) + ": " + show.episodes()[episode], sx + 10, cy, "bold", Ui.TEXT);
        ui.text(show.about(), sx + 10, cy + 13, "small", Ui.DIM);
        button(sx + 10, cy + 26, 62, pausedAt >= 0 ? Icons.PLAY : Icons.PAUSE, pausedAt >= 0 ? "Play" : "Pause", 0, () -> {
            if (pausedAt >= 0) resume();
            else pausedAt = now();
        });
        button(sx + 78, cy + 26, 108, Icons.PIN, pinned == show ? "Unpin" : "Watch while playing", 1, () -> pinned = pinned == show ? null : show);
        for (int i = 0; i < show.episodes().length; i++) {
            int ey = cy + 58 + i * 26, n = i;
            if (ey + 22 > bottom()) break;
            ui.round(sx + 8, ey, sw - 16, 22, 5, i == episode ? 0xFF2B2E34 : hover(sx + 8, ey, sw - 16, 22) ? 0xFF22252A : 0xFF191B1F);
            ui.text((i + 1) + ".  " + show.episodes()[i], sx + 16, ey + 11, "text", i == episode ? Ui.TEXT : Ui.DIM);
            area(sx + 8, ey, sw - 16, 22, b -> watch(show, n));
        }
    }

    private void resume() {
        if (pausedAt >= 0) playedAt += now() - pausedAt;
        pausedAt = -1;
        asked = now();
    }

    private static void subtitle(Scenes.Show s, double t, int cx, int cy, int wide) {
        String line = s.lines()[(int) (t / 4 + episode * 2) % s.lines().length];
        if (t % 4 > 3.2 || current == null) return;
        int w = current.width(line, "small");
        if (w > wide) line = current.fit(line, wide, "small");
        w = current.width(line, "small");
        current.fill(cx - w / 2 - 4, cy - 6, w + 8, 12, 0xA0000000);
        current.centre(line, cx, cy, "small", 0xFFFFFFFF);
    }

    private static Ui current; // what subtitle draws on

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        current = Ui.menu(g);
        super.render(g, mx, my, delta);
    }

    /** The pinned show, in a corner of the HUD. */
    static void pip(Ui ui) {
        int w = Math.min(160, ui.width / 3), h = w * 54 / 96, px = 6, py = ui.height - h - 54;
        Canvas c = Canvas.get("tv", 96, 54);
        double t = show == pinned ? clock() : now();
        pinned.scene().paint(c, t);
        ui.fill(px - 1, py - 1, w + 2, h + 2, 0xFF0B0C0E);
        c.draw(ui, px, py, w, h);
        current = ui;
        subtitle(pinned, t, px + w / 2, py + h - 9, w - 8);
    }

    // Music

    private void music() {
        bar("Music");
        Tunes.poll();
        double t = now();
        int size = 140, ax = sx + (sw - size) / 2, ay = top() + 30;
        String name = Tunes.playing ? Tunes.song : Tunes.spotify ? "Paused" : "Nothing playing";
        int hash = (Tunes.artist + Tunes.song).hashCode();
        Canvas c = Canvas.get("album", 35, 35);
        double k = Tunes.playing ? t : 0;
        for (int j = 0; j < 35; j++) for (int i = 0; i < 35; i++) {
            double v = Math.sin(i * .21 + k * .8 + hash % 7) + Math.sin(j * .17 - k * .6 + hash % 5) + Math.sin((i + j) * .12 + k * .4);
            c.fill(i, j, 1, 1, java.awt.Color.HSBtoRGB((float) ((hash & 255) / 255.0 + v * .06), .62f, (float) (.45 + .16 * v)));
        }
        c.draw(ui, ax, ay, size, size);
        ui.centre(ui.fit(name, sw - 24, "head"), sx + sw / 2, ay + size + 20, "head", Ui.TEXT);
        ui.centre(ui.fit(Tunes.playing ? Tunes.artist : Tunes.spotify ? "Press play" : "Works with Spotify and most other players", sw - 20, "small"), sx + sw / 2, ay + size + 37, "small", Ui.DIM);
        for (int i = 0; i < 28; i++) {
            double v = Tunes.playing ? Math.abs(Math.sin(t * (3 + i % 5) + i * 1.7) * Math.sin(t * 1.3 + i)) : .05;
            int bh = 2 + (int) (v * 20);
            ui.fill(sx + 22 + i * (sw - 44) / 28, ay + size + 70 - bh, 3, bh, Theme.accent());
        }
        int by = ay + size + 82, mid = sx + sw / 2;
        round(mid - 62, by + 6, 30, Icons.SKIP_BACK, false, () -> Tunes.key(0xB1));
        round(mid - 21, by, 42, Tunes.playing ? Icons.PAUSE : Icons.PLAY, true, () -> Tunes.key(0xB3));
        round(mid + 32, by + 6, 30, Icons.SKIP_FORWARD, false, () -> Tunes.key(0xB0));
        if (!Tunes.spotify && Tunes.WINDOWS && by + 76 < bottom())
            button(mid - 56, by + 54, 112, Icons.MUSIC, "Open Spotify", 1, () -> net.minecraft.util.Util.getPlatform().openUri(java.net.URI.create("spotify:")));
    }

    private void round(int bx, int by, int s, String icon, boolean main, Runnable act) {
        boolean over = hover(bx, by, s, s);
        ui.round(bx, by, s, s, s / 2, main ? Ui.mix(Theme.accent(), 0xFFFFFFFF, over ? .2f : 0) : over ? 0xFF3A3E45 : 0xFF26292E);
        ui.icon(icon, bx + s / 2, by + s / 2, main ? Ui.on(Theme.accent()) : Ui.TEXT);
        area(bx, by, s, s, b -> act.run());
    }

    // AI chat

    private final Field chat = new Field("Message", 240);
    private float chatScroll;

    private void sendChat() {
        if (Ai.waiting) return;
        Ai.send(chat.value);
        chat.set("");
        chatScroll = 0;
    }

    private void ai() {
        bar("AI Chat");
        iconButton(sx + sw - 26, top(), Icons.TRASH_2, "Clear chat", Ui.DIM, Ai::clear);
        int cy = top() + 26, cx = sx + 8;
        for (Ai.Who w : Ai.Who.values()) {
            int cw = ui.width(w.label, "small") + 14;
            ui.round(cx, cy, cw, 16, 5, Ai.who == w ? 0xFF3A3E45 : 0xFF1B1D21);
            ui.text(w.label, cx + 7, cy + 8, "small", Ai.who == w ? Ui.TEXT : Ui.DIM);
            area(cx, cy, cw, 16, b -> {
                Ai.who = w;
                Ai.offline = false;
            });
            cx += cw + 4;
        }
        int mw = ui.width(Ai.mood.label, "small") + 14;
        ui.round(sx + sw - 8 - mw, cy, mw, 16, 5, 0xFF2A2440);
        ui.text(Ai.mood.label, sx + sw - 1 - mw, cy + 8, "small", 0xFFC9B8FF);
        tooltip(sx + sw - 8 - mw, cy, mw, 16, "Click to change personality");
        area(sx + sw - 8 - mw, cy, mw, 16, b -> Ai.mood = Ai.Mood.values()[(Ai.mood.ordinal() + 1) % Ai.Mood.values().length]);
        int from = cy + 22, to = bottom() - 28;
        if (!Ai.ready()) {
            ui.icon(Icons.KEY_ROUND, sx + sw / 2, from + 60, Ui.DIM);
            ui.centre(Ai.who.label + " needs your API key", sx + sw / 2, from + 80, "bold", Ui.TEXT);
            int ty = from + 96;
            for (String s : ui.wrap("It's separate from a normal subscription and is billed by use. The Local one is free.", sw - 36, "small")) {
                ui.centre(s, sx + sw / 2, ty, "small", Ui.DIM);
                ty += 11;
            }
            button(sx + sw / 2 - 45, ty + 8, 90, null, "Add my key", 0, Ai::openKeys);
            return;
        }
        clipped(sx, from, sw, to - from, () -> {
            int total = 0;
            List<List<String>> wrapped = new ArrayList<>();
            for (Ai.Line l : Ai.LINES) {
                List<String> w = new ArrayList<>();
                for (String s : l.text().split("\n")) if (!s.isBlank()) w.addAll(ui.wrap(s, sw - 58, "text"));
                wrapped.add(w);
                total += w.size() * 11 + 14;
            }
            if (Ai.waiting) total += 22;
            chatScroll = Math.clamp(chatScroll, 0, Math.max(0, total - (to - from)));
            int ly = to - total + Math.round(chatScroll);
            if (total < to - from) ly = from + 4;
            for (int i = 0; i < wrapped.size(); i++) {
                List<String> w = wrapped.get(i);
                boolean mine = Ai.LINES.get(i).mine();
                int bw = 0, bh = w.size() * 11 + 8;
                for (String s : w) bw = Math.max(bw, ui.width(s, "text"));
                int bx = mine ? sx + sw - 8 - bw - 14 : sx + 8;
                if (ly + bh > from && ly < to) {
                    ui.round(bx, ly, bw + 14, bh, 7, mine ? Theme.accent() : 0xFF26292E);
                    for (int k = 0; k < w.size(); k++) ui.text(w.get(k), bx + 7, ly + 10 + k * 11, "text", mine ? Ui.on(Theme.accent()) : Ui.TEXT);
                }
                ly += bh + 6;
            }
            if (Ai.waiting) {
                ui.round(sx + 8, ly, 34, 16, 7, 0xFF26292E);
                for (int i = 0; i < 3; i++) ui.round(sx + 16 + i * 7, ly + 6 + (int) (Math.sin(now() * 7 - i) * 2), 4, 4, 2, Ui.DIM);
            }
            if (Ai.LINES.isEmpty()) {
                ui.icon(Icons.BOT, sx + sw / 2, from + 60, Ui.DIM);
                ui.centre("Ask anything", sx + sw / 2, from + 80, "bold", Ui.TEXT);
                ui.centre(Ai.who == Ai.Who.LOCAL ? "Runs on your own PC with Ollama" : "Uses your API key", sx + sw / 2, from + 94, "small", Ui.DIM);
            }
        });
        if (Ai.offline) button(sx + sw / 2 - 48, to - 26, 96, Icons.POWER, "Start Ollama", 1, Ai::startOllama);
        field(chat, sx + 8, bottom() - 22, sw - 40, null);
        iconButton(sx + sw - 28, bottom() - 22, Icons.SEND, "Send", Theme.accent(), this::sendChat);
    }

    // DoomScroll

    private static int video = RND.nextInt(1000), liked = -1;
    private static float slide;
    private static double metres;

    private void next(int by) {
        if (video + by < 0 || Math.abs(slide) > .5f) return;
        video += by;
        slide = by;
        metres += .15;
    }

    private void scroll() {
        slide += (0 - slide) * .22f;
        if (Math.abs(slide) < .01f) slide = 0;
        int off = Math.round(slide * sh);
        if (off != 0) video(video - (slide > 0 ? 1 : -1), off - (slide > 0 ? sh : -sh), "scrollB");
        video(video, off, "scrollA");
        for (int i = 0; i < 25; i++) ui.fill(sx, sy + i * 2, sw, 2, (150 - i * 6) << 24);
        iconButton(sx + 6, top(), Icons.CHEVRON_LEFT, "Home", 0xFFFFFFFF, () -> go(null));
        ui.centre(String.format("Scrolled %.1f m today", metres), sx + sw / 2, top() + 10, "small", 0xFFE8E8E8);
        area(sx, sy + 60, sw - 40, sh - 90, b -> next(1));
    }

    private void video(int n, int off, String name) {
        Random r = new Random(n * 7919L);
        Canvas c = Canvas.get(name, 54, 104);
        Scenes.SCROLL[(n * 3 + n / 10) % Scenes.SCROLL.length].paint(c, now() + r.nextInt(50));
        c.draw(ui, sx, sy + off, sw, sh);
        for (int i = 0; i < 40; i++) ui.fill(sx, sy + off + sh - 80 + i * 2, sw, 2, (i * 4) << 24);
        String[] who = {"steve_official", "creeper.kisses", "llama_dad", "obsidian.aesthetic", "villager_no_9", "xX_Enderman_Xx", "cow.mp4", "redstone.crimes"};
        ui.text("@" + who[r.nextInt(who.length)], sx + 10, sy + off + sh - 52, "bold", 0xFFFFFFFF);
        int ty = sy + off + sh - 38;
        for (String s : ui.wrap(Scenes.CAPTIONS[n * 7 % Scenes.CAPTIONS.length], sw - 56, "small")) {
            ui.text(s, sx + 10, ty, "small", 0xFFF0F0F0);
            ty += 10;
        }
        int likes = 1000 + r.nextInt(900000), ry = sy + off + sh - 150;
        String[] icons = {Icons.HEART, Icons.MESSAGE_CIRCLE, Icons.SEND};
        String[] counts = {short1(likes + (liked == n ? 1 : 0)), short1(likes / 40), short1(likes / 90)};
        for (int i = 0; i < 3; i++) {
            ui.g.pose().pushMatrix();
            ui.g.pose().translate(sx + sw - 20, ry + i * 32);
            ui.g.pose().scale(1.4f, 1.4f);
            ui.icon(icons[i], 0, 0, i == 0 && liked == n ? 0xFFFF4D6A : 0xFFFFFFFF);
            ui.g.pose().popMatrix();
            ui.centre(counts[i], sx + sw - 20, ry + 14 + i * 32, "small", 0xFFFFFFFF);
        }
        if (n == video) area(sx + sw - 38, ry - 12, 36, 30, b -> {
            liked = liked == n ? -1 : n;
            Fun.play(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.4f, .4f);
        });
    }

    private static String short1(int n) { return n >= 1000 ? n / 1000 + "k" : String.valueOf(n); }

    // Snake

    private static final int GRID = 16;
    private final ArrayDeque<int[]> snake = new ArrayDeque<>();
    private int dirX = 1, dirY, turnX = 1, turnY, foodX, foodY, best;
    private double moveAt;
    private boolean lost;

    private void newSnake() {
        snake.clear();
        for (int i = 0; i < 3; i++) snake.addFirst(new int[]{4 + i, 8});
        dirX = turnX = 1;
        dirY = turnY = 0;
        lost = false;
        food();
    }

    private void food() {
        do {
            foodX = RND.nextInt(GRID);
            foodY = RND.nextInt(GRID);
        } while (snake.stream().anyMatch(s -> s[0] == foodX && s[1] == foodY));
    }

    private void snake() {
        if (snake.isEmpty()) newSnake();
        bar("Snake");
        int cell = (sw - 20) / GRID, gx = sx + (sw - cell * GRID) / 2, gy = top() + 48;
        if (!lost && now() > moveAt) {
            moveAt = now() + Math.max(.06, .15 - snake.size() * .002);
            dirX = turnX;
            dirY = turnY;
            int nx = snake.getFirst()[0] + dirX, ny = snake.getFirst()[1] + dirY;
            if (nx < 0 || ny < 0 || nx >= GRID || ny >= GRID || snake.stream().anyMatch(s -> s[0] == nx && s[1] == ny)) {
                lost = true;
                best = Math.max(best, snake.size() - 3);
                Fun.play(SoundEvents.NOTE_BLOCK_DIDGERIDOO.value(), .6f, .6f);
            } else {
                snake.addFirst(new int[]{nx, ny});
                if (nx == foodX && ny == foodY) {
                    Fun.play(SoundEvents.EXPERIENCE_ORB_PICKUP, 1 + snake.size() * .02f, .4f);
                    food();
                } else snake.removeLast();
            }
        }
        ui.centre("Score " + (snake.size() - 3) + "    Best " + Math.max(best, snake.size() - 3), sx + sw / 2, gy - 12, "text", Ui.DIM);
        ui.fill(gx - 1, gy - 1, cell * GRID + 2, cell * GRID + 2, 0xFF2E3A26);
        for (int j = 0; j < GRID; j++) for (int i = j % 2; i < GRID; i += 2) ui.fill(gx + i * cell, gy + j * cell, cell, cell, 0xFF35432C);
        ui.round(gx + foodX * cell + 1, gy + foodY * cell + 1, cell - 2, cell - 2, 3, 0xFFE0453A);
        int n = 0;
        for (int[] s : snake) ui.fill(gx + s[0] * cell, gy + s[1] * cell, cell - 1, cell - 1, Ui.mix(0xFF8FE05A, 0xFF3F8F34, Math.min(1, n++ / 20f)));
        int by = gy + cell * GRID + 14;
        if (lost) button(sx + sw / 2 - 40, by, 80, null, "Again", 0, this::newSnake);
        else ui.centre("Arrow keys or WASD", sx + sw / 2, by + 6, "small", Ui.DIM);
    }

    // Ghast Hop

    private double ghY, ghV, ghT, ghAt;
    private int ghScore, ghBest;
    private boolean ghDead, ghStarted;
    private static final int GAP = 86;

    private void newGhast() {
        ghY = 120;
        ghV = ghT = 0;
        ghScore = 0;
        ghDead = ghStarted = false;
    }

    private void hop() {
        if (ghDead) {
            if (now() - ghAt > .5) newGhast();
            return;
        }
        ghStarted = true;
        ghV = -150;
        Fun.play(SoundEvents.SLIME_SQUISH_SMALL, 1.5f, .4f);
    }

    private double ghLast;

    private void ghast() {
        int gy = top() + 24, gh = bottom() - gy;
        double t = now(), dt = Math.min(.04, t - ghLast);
        ghLast = t;
        if (ghStarted && !ghDead) {
            ghV += 460 * dt;
            ghY += ghV * dt;
            ghT += dt * 78;
        } else if (!ghStarted) ghY = 120 + Math.sin(t * 3) * 6;
        clipped(sx, gy, sw, gh, () -> {
            for (int i = 0; i < gh; i += 4) ui.fill(sx, gy + i, sw, 4, Ui.mix(0xFF4C8FD6, 0xFFC5E6F7, i / (float) gh));
            for (int i = 0; i < 5; i++) ui.fill(sx + sw - (int) ((ghT * .3 + i * 53) % (sw + 50)), gy + 20 + i * 37 % 120, 40, 8, 0x70FFFFFF);
            for (int i = 0; i < 400; i++) {
                int px = sx + sw + 40 + i * 104 - (int) ghT;
                if (px > sx + sw) break;
                if (px < sx - 30) continue;
                int hole = 40 + new Random(i * 31L + 5).nextInt(Math.max(1, gh - GAP - 90));
                for (int s = 0; s < 2; s++) {
                    int py = s == 0 ? gy : gy + hole + GAP, ph = s == 0 ? hole : gh - hole - GAP;
                    ui.fill(px, py, 28, ph, 0xFF6B4A33);
                    ui.fill(px, py, 4, ph, 0xFF80593E);
                    ui.fill(px - 2, s == 0 ? py + ph - 8 : py, 32, 8, 0xFF5FB03F);
                }
                double gx = sx + 44;
                if (ghStarted && !ghDead && gx + 20 > px && gx < px + 28 && (ghY < hole - 2 || ghY + 18 > hole + GAP + 2)) die();
                if (ghStarted && !ghDead && px + 28 < gx && ghScore <= i) {
                    ghScore = i + 1;
                    Fun.play(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.3f, .4f);
                }
            }
            if (ghStarted && !ghDead && (ghY > gh - 18 || ghY < -30)) die();
            int hx = sx + 44, hy = gy + (int) ghY;
            ui.fill(hx, hy, 20, 16, 0xFFF4F4F6);
            ui.fill(hx + 4, hy + 5, 4, 2, ghDead ? 0xFFD03A3A : 0xFF55585F);
            ui.fill(hx + 12, hy + 5, 4, 2, ghDead ? 0xFFD03A3A : 0xFF55585F);
            ui.fill(hx + 8, hy + 10, 4, ghV < 0 ? 3 : 2, 0xFF55585F);
            for (int i = 0; i < 5; i++) ui.fill(hx + 1 + i * 4, hy + 16, 2, 4 + (int) (Math.sin(t * 9 + i) * 2), 0xFFE3E4E9);
            ui.g.pose().pushMatrix();
            ui.g.pose().translate(sx + sw / 2f, gy + 24);
            ui.g.pose().scale(1.8f, 1.8f);
            ui.centre(String.valueOf(ghScore), 0, 0, "head", 0xFFFFFFFF);
            ui.g.pose().popMatrix();
            if (!ghStarted) ui.centre("Click or press Space", sx + sw / 2, gy + gh / 2 + 30, "bold", 0xFF15324F);
            if (ghDead) ui.centre("Ouch. Best: " + ghBest, sx + sw / 2, gy + gh / 2, "bold", 0xFF15324F);
        });
        area(sx, gy, sw, gh, b -> hop());
        bar("Ghast Hop");
    }

    private void die() {
        ghDead = true;
        ghAt = now();
        ghBest = Math.max(ghBest, ghScore);
        Fun.play(SoundEvents.GHAST_AMBIENT, 1.4f, .5f);
    }

    // Stonks

    private static double cash = 100, coins;
    private static double price = 12, trend;
    private static final List<Double> CHART = new ArrayList<>();
    private static double stepAt;
    private static String news = "Welcome to the emerald market";
    private static final String[] GOOD = {"Villager CEO says 'Hmm' with confidence", "Steve buys the dip", "Beacon base announced", "Endermen adopt emeralds"};
    private static final String[] BAD = {"Creeper found in reserves", "CEO turned into a zombie", "Someone mined the server room", "Llama spits on investors"};

    private static void market() {
        if (CHART.isEmpty()) for (int i = 0; i < 59; i++) step(); // open with some history
        if (now() < stepAt) return;
        stepAt = now() + .35;
        step();
    }

    private static void step() {
        if (RND.nextFloat() < .04f) {
            boolean up = RND.nextBoolean();
            trend = up ? .05 : -.05;
            news = (up ? GOOD : BAD)[RND.nextInt(4)];
        }
        trend *= .93;
        price = Math.clamp(price * (1 + trend + RND.nextGaussian() * .022), .5, 9999);
        CHART.add(price);
        if (CHART.size() > 60) CHART.removeFirst();
    }

    private void stonks() {
        market();
        bar("Stonks");
        int gy = top() + 74, gh = 130, gx = sx + 10, gw = sw - 20;
        double first = CHART.isEmpty() ? price : CHART.getFirst(), lo = price, hi = price;
        for (double d : CHART) {
            lo = Math.min(lo, d);
            hi = Math.max(hi, d);
        }
        boolean up = price >= first;
        int c = up ? Ui.GREEN : Ui.RED;
        ui.text(String.format("%.2f", price), gx, top() + 38, "head", Ui.TEXT);
        ui.text(String.format("%s %.1f%%", up ? "up" : "down", Math.abs(price / first - 1) * 100), gx, top() + 56, "bold", c);
        ui.round(gx, gy, gw, gh, 6, 0xFF191B1F);
        for (int i = 1; i < CHART.size(); i++) {
            int x0 = gx + 4 + (i - 1) * (gw - 8) / 59, x1 = gx + 4 + i * (gw - 8) / 59;
            int y1 = gy + gh - 8 - (int) ((CHART.get(i) - lo) / Math.max(.01, hi - lo) * (gh - 20)), y0 = gy + gh - 8 - (int) ((CHART.get(i - 1) - lo) / Math.max(.01, hi - lo) * (gh - 20));
            ui.fill(x0, y1, x1 - x0 + 1, gy + gh - y1, Ui.withAlpha(c, .14f));
            ui.fill(x0, Math.min(y0, y1), x1 - x0 + 1, Math.abs(y1 - y0) + 2, c);
        }
        ui.text(ui.fit(news, gw, "small"), gx, gy + gh + 12, "small", Ui.DIM);
        int by = gy + gh + 26;
        ui.text(String.format("Emeralds %.0f", cash), gx, by + 6, "bold", Ui.TEXT);
        String own = String.format("Coins %.2f", coins);
        ui.text(own, gx + gw - ui.width(own, "bold"), by + 6, "bold", Ui.TEXT);
        button(gx, by + 20, gw / 2 - 4, null, "Buy all in", 0, () -> {
            coins += cash / price;
            cash = 0;
        });
        button(gx + gw / 2 + 4, by + 20, gw / 2 - 4, null, "Sell", 2, () -> {
            cash += coins * price;
            coins = 0;
        });
        if (cash + coins * price < 5) button(gx, by + 46, gw, null, "Beg a villager for 100", 1, () -> {
            cash = 100;
            coins = 0;
            Fun.play(SoundEvents.VILLAGER_AMBIENT, .8f, .7f);
        });
        ui.centre("Pretend money. Nothing here is real.", sx + sw / 2, bottom() - 6, "small", 0xFF6B7076);
    }

    // Switches for effects and gags

    private float listAt;

    private void switches(List<Module> all, String sub) {
        bar(app.label);
        ui.centre(sub, sx + sw / 2, top() + 27, "small", Ui.DIM);
        int from = top() + 38, to = bottom() - 24, rowH = 24;
        listAt = Math.clamp(listAt, 0, Math.max(0, all.size() * rowH - (to - from)));
        clipped(sx, from, sw, to - from, () -> {
            int ly = from - Math.round(listAt);
            for (Module m : all) {
                if (ly + rowH > from && ly < to) {
                    if (hover(sx + 6, ly, sw - 12, rowH - 2)) ui.round(sx + 6, ly, sw - 12, rowH - 2, 5, 0xFF22252A);
                    ui.icon(m.icon(), sx + 20, ly + 11, m.on ? Theme.accent() : Ui.DIM);
                    ui.text(m.label, sx + 33, ly + 11, "bold", m.on ? Ui.TEXT : 0xFFC6CACD);
                    area(sx + 6, ly, sw - 12, rowH - 2, b -> {
                        m.on = !m.on;
                        Config.save();
                    });
                    toggle(sx + sw - 38, ly + 4, "ph" + m, m.on, null);
                }
                ly += rowH;
            }
        });
        button(sx + 10, bottom() - 21, sw - 20, null, "Everything off", 2, () -> {
            for (Module m : all) m.on = false;
            Config.save();
        });
    }

    @Override
    public boolean mouseScrolled(double px, double py, double sideways, double amount) {
        if (app == App.SCROLL) next(amount < 0 ? 1 : -1);
        else if (app == App.AI) chatScroll += (float) amount * 24;
        else listAt -= (float) amount * 28;
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        if (typing == null) {
            int k = e.key();
            int kx = k == GLFW.GLFW_KEY_LEFT || k == GLFW.GLFW_KEY_A ? -1 : k == GLFW.GLFW_KEY_RIGHT || k == GLFW.GLFW_KEY_D ? 1 : 0;
            int ky = k == GLFW.GLFW_KEY_UP || k == GLFW.GLFW_KEY_W ? -1 : k == GLFW.GLFW_KEY_DOWN || k == GLFW.GLFW_KEY_S ? 1 : 0;
            if (app == App.SNAKE && (kx != 0 || ky != 0)) {
                if (kx != -dirX || ky != -dirY) {
                    turnX = kx;
                    turnY = kx != 0 ? 0 : ky;
                }
                return true;
            }
            if (app == App.SNAKE && lost && k == GLFW.GLFW_KEY_SPACE) {
                newSnake();
                return true;
            }
            if (app == App.GHAST && (k == GLFW.GLFW_KEY_SPACE || ky < 0)) {
                hop();
                return true;
            }
            if (app == App.SCROLL && (ky != 0 || k == GLFW.GLFW_KEY_SPACE)) {
                next(ky < 0 ? -1 : 1);
                return true;
            }
            if (k == GLFW.GLFW_KEY_ESCAPE && app != null) {
                go(null);
                return true;
            }
            if (RexClient.isPhoneKey(e)) {
                onClose();
                return true;
            }
        }
        return super.keyPressed(e);
    }

    /** Opens straight to an app, for tests. */
    static void jump(String name) { app = name == null ? null : App.valueOf(name); }
    static void jumpShow(int i) {
        show = i < 0 ? null : Scenes.SHOWS[i];
        playedAt = now();
        asked = now();
        pausedAt = -1;
    }
}
