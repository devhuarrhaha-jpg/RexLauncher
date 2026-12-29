package dev.rex.client;

import net.minecraft.client.input.KeyEvent;
import org.lwjgl.glfw.GLFW;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** The Rex menu: modules, waypoints, profiles and settings. */
public class MenuScreen extends RexScreen {
    private enum Page {
        MODULES("Modules", Icons.LAYOUT_GRID), WAYPOINTS("Waypoints", Icons.MAP_PIN),
        PROFILES("Profiles", Icons.SLIDERS_HORIZONTAL), SETTINGS("Settings", Icons.SETTINGS);

        final String label, icon;
        Page(String label, String icon) {
            this.label = label;
            this.icon = icon;
        }
    }

    private static final int SIDE = 128, PAD = 16;
    private static Page page = Page.MODULES;
    private static int filter; // 0 all, 1 on, then one per category
    private static Module open;
    private static float drawer;

    private final Field search = new Field("Search modules", 32), profileName = new Field("Name for a new profile", 24), wayName = new Field("Name", 32);
    private int renaming = -1;
    private float scroll, target;
    private int limit;
    private int x, y, w, h;
    private String error = "";

    public MenuScreen() {
        super("Rex Client");
        profileName.enter = this::saveProfile;
        wayName.enter = this::finishRename;
    }

    @Override
    protected void paint() {
        w = Math.min(680, ui.width - 24);
        h = Math.min(420, ui.height - 24);
        x = (ui.width - w) / 2;
        y = (ui.height - h) / 2 + Math.round(8 * (1 - opening()));
        ui.round(x - 1, y - 1, w + 2, h + 2, 11, 0xFF33363C);
        ui.round(x, y, w, h, 10, Ui.BG);
        ui.round(x, y, SIDE, h, 10, Ui.SIDE);
        ui.fill(x + SIDE - 10, y, 10, h, Ui.SIDE);
        sidebar();

        scroll += (target - scroll) * Math.min(1, 0.35f);
        if (Math.abs(target - scroll) < .5f) scroll = target;
        switch (page) {
            case MODULES -> modules();
            case WAYPOINTS -> waypoints();
            case PROFILES -> profiles();
            case SETTINGS -> settings();
        }
    }

    private void sidebar() {
        ui.wordmark(x + PAD, y + 17, 2, Theme.accent());
        ui.text("1.21.11", x + PAD + 42, y + 24, "small", Ui.DIM);
        int ny = y + 48;
        for (Page p : Page.values()) {
            boolean on = p == page;
            float t = Math.max(Ui.fade("nav" + p, hover(x + 8, ny, SIDE - 16, 22)) * .6f, on ? 1 : 0);
            ui.round(x + 8, ny, SIDE - 16, 22, 5, Ui.withAlpha(0xFF2A2D32, t));
            ui.icon(p.icon, x + 21, ny + 11, on ? Theme.accent() : Ui.DIM);
            ui.text(p.label, x + 34, ny + 11, "bold", Ui.mix(Ui.DIM, Ui.TEXT, t));
            area(x + 8, ny, SIDE - 16, 22, b -> show(p));
            ny += 25;
        }
        int by = y + h - 66;
        ui.text("Profile", x + PAD, by, "small", Ui.DIM);
        ui.text(ui.fit(ProfileManager.active(), SIDE - 2 * PAD - 8, "text") + (ProfileManager.modified() ? " *" : ""), x + PAD, by + 13, "text", Ui.TEXT);
        if (ProfileManager.modified()) tooltip(x + 8, by - 6, SIDE - 16, 26, "Changed since it was saved");
        area(x + 8, by - 6, SIDE - 16, 26, b -> show(Page.PROFILES));
        button(x + 10, y + h - 32, SIDE - 20, Icons.MOVE, "Move HUD", 0, () -> minecraft.setScreen(new HudEditor(this)));
    }

    private void show(Page p) {
        page = p;
        scroll = target = 0;
        renaming = -1;
        error = "";
        typing = null;
    }

    private int left() { return x + SIDE + PAD; }
    private int room() { return w - SIDE - 2 * PAD; }

    private void closeX() { iconButton(x + w - 30, y + 10, Icons.X, "Close", Ui.DIM, this::onClose); }

    /** A scrolling region. body draws from the given y and returns the y where it ended. */
    private void scrolled(int top, java.util.function.IntUnaryOperator body) {
        int hh = y + h - top - 2;
        clipped(x + SIDE, top, w - SIDE, hh, () -> {
            int end = body.applyAsInt(top + 2 - Math.round(scroll));
            limit = Math.max(0, end + Math.round(scroll) + 12 - top - hh);
        });
        target = Math.clamp(target, 0, limit);
        if (limit > 0) {
            int track = hh - 8, thumb = Math.max(18, track * hh / (hh + limit));
            ui.round(x + w - 7, top + 2 + Math.round((track - thumb) * (scroll / limit)), 3, thumb, 1, 0xFF44484F);
        }
    }

    // Modules

    private List<Module> shown() {
        String q = search.value.trim().toLowerCase();
        return Arrays.stream(Module.values())
                .filter(m -> !q.isEmpty() || filter == 0 || filter == 1 && m.on || filter > 1 && m.cat.ordinal() == filter - 2)
                .filter(m -> q.isEmpty() || (m.label + " " + m.description() + " " + m.cat.label).toLowerCase().contains(q))
                .toList();
    }

    private void modules() {
        int lx = left(), ww = room();
        ui.text("Modules", lx, y + 20, "head", Ui.TEXT);
        long on = Arrays.stream(Module.values()).filter(m -> m.on).count();
        ui.text(on + " on", lx + ui.width("Modules", "head") + 8, y + 21, "small", Ui.DIM);
        field(search, lx + ww - 180, y + 10, 158, Icons.SEARCH);
        closeX();

        int cx = lx;
        String[] names = new String[Module.Cat.values().length + 2];
        names[0] = "All";
        names[1] = "On";
        for (Module.Cat c : Module.Cat.values()) names[c.ordinal() + 2] = c.label;
        for (int i = 0; i < names.length; i++) {
            int cw = ui.width(names[i], "text") + 16, n = i;
            boolean sel = i == filter && search.value.isBlank();
            float t = Ui.fade("chip" + i, hover(cx, y + 40, cw, 18));
            ui.round(cx, y + 40, cw, 18, 5, sel ? 0xFF35393F : Ui.mix(Ui.BG, 0xFF26292D, t));
            ui.text(names[i], cx + 8, y + 49, "text", sel ? Ui.TEXT : Ui.mix(Ui.DIM, Ui.TEXT, t));
            area(cx, y + 40, cw, 18, b -> {
                filter = n;
                search.set("");
                scroll = target = 0;
            });
            cx += cw + 3;
        }

        // Options slide in from the right and the grid makes room for them.
        float want = open == null ? 0 : 1;
        drawer += (want - drawer) * .3f;
        if (Math.abs(want - drawer) < .01f) drawer = want;
        int dw = Math.round(188 * drawer), gw = ww - dw;
        List<Module> list = shown();
        scrolled(y + 64, top -> {
            if (list.isEmpty()) {
                ui.centre(filter == 1 && search.value.isBlank() ? "Nothing is switched on" : "No module matches that", lx + gw / 2, top + 50, "text", Ui.DIM);
                return top + 80;
            }
            int cols = Math.max(1, (gw + 6) / 200), cell = (gw - 6 * (cols - 1)) / cols;
            for (int i = 0; i < list.size(); i++) card(list.get(i), lx + i % cols * (cell + 6), top + i / cols * 40, cell);
            return top + (list.size() + cols - 1) / cols * 40;
        });
        if (dw > 4) {
            int dx = x + w - PAD - dw + 10;
            Module m = open == null ? lastOpen : open;
            clipped(dx, y + 64, dw - 10, h - 78, () -> options(m, dx, y + 66, 178));
        }
    }

    private Module lastOpen;

    private void card(Module m, int cx, int cy, int cw) {
        if (cy > y + h || cy + 36 < y + 60) return; // off screen
        boolean over = hover(cx, cy, cw, 36);
        float t = Ui.fade("card" + m, over || open == m);
        ui.round(cx, cy, cw, 36, 6, Ui.mix(Ui.CARD, Ui.HOVER, t));
        ui.round(cx + 7, cy + 7, 22, 22, 5, m.on ? Ui.mix(Ui.CARD, Theme.accent(), .22f) : 0xFF2B2E33);
        ui.icon(m.icon(), cx + 18, cy + 18, m.on ? Theme.accent() : Ui.DIM);
        int tx = cx + 36, tw = cw - 36 - 38 - (t > 0 ? 18 : 0);
        ui.text(ui.fit(m.label, tw, "bold"), tx, cy + 12, "bold", m.on ? Ui.TEXT : 0xFFC6CACD);
        ui.text(ui.fit(m.description(), tw, "small"), tx, cy + 25, "small", Ui.DIM);
        area(cx, cy, cw, 36, b -> {
            if (b == 1) toggleOptions(m);
            else flip(m);
        });
        toggle(cx + cw - 32, cy + 11, m.name(), m.on, null);
        if (t > 0) {
            ui.alpha = t;
            iconButton(cx + cw - 55, cy + 8, Icons.SLIDERS_HORIZONTAL, "Options", open == m ? Theme.accent() : Ui.DIM, () -> toggleOptions(m));
            ui.alpha = opening();
        }
    }

    private void toggleOptions(Module m) {
        open = open == m ? null : m;
        lastOpen = m;
    }

    private void flip(Module m) {
        m.on = !m.on;
        if (m.profiled()) ProfileManager.markModified();
        Config.save();
    }

    private void options(Module m, int ox, int oy, int ow) {
        if (m == null) return;
        ui.round(ox, oy, ow, y + h - 14 - oy, 8, Ui.CARD);
        int ix = ox + 12, iw = ow - 24, cy = oy + 18;
        ui.icon(m.icon(), ix + 6, cy, Theme.accent());
        ui.text(ui.fit(m.label, iw - 40, "bold"), ix + 18, cy, "bold", Ui.TEXT);
        iconButton(ox + ow - 26, oy + 8, Icons.X, "Close options", Ui.DIM, () -> open = null);
        cy += 18;
        for (String s : ui.wrap(m.description(), iw, "small")) {
            ui.text(s, ix, cy, "small", Ui.DIM);
            cy += 11;
        }
        cy += 8;
        cy = flag(ix, cy, iw, "Enabled", "opt" + m, () -> m.on, () -> flip(m));
        switch (m) {
            case ZOOM -> cy = slide(ix, cy, iw, "Strength", String.format("%.1fx", RexSettings.zoomStrength), 1.5f, 8, .5f, RexSettings.zoomStrength, v -> RexSettings.zoomStrength = v);
            case LOWHP -> cy = slide(ix, cy, iw, "Warn below", String.format("%.0f HP", RexSettings.lowHealthThreshold), 1, 20, 1, RexSettings.lowHealthThreshold, v -> RexSettings.lowHealthThreshold = v);
            case BACKGROUND -> cy = slide(ix, cy, iw, "Darkness", Math.round(RexSettings.hudOpacity / 2.55f) + "%", 32, 224, 1, RexSettings.hudOpacity, v -> RexSettings.hudOpacity = (int) v);
            case CHROMA -> cy = slide(ix, cy, iw, "One cycle takes", String.format("%.0f s", RexSettings.chromaSeconds), 1, 12, 1, RexSettings.chromaSeconds, v -> RexSettings.chromaSeconds = v);
            case DOT -> cy = slide(ix, cy, iw, "Size", String.valueOf(RexSettings.dotSize), 1, 6, 1, RexSettings.dotSize, v -> RexSettings.dotSize = (int) v);
            case FAKEFPS -> cy = slide(ix, cy, iw, "Multiply by", RexSettings.fakeFps + "x", 2, 100, 1, RexSettings.fakeFps, v -> RexSettings.fakeFps = (int) v);
            case CHAOS -> cy = slide(ix, cy, iw, "New effect every", RexSettings.chaosSeconds + " s", 3, 60, 1, RexSettings.chaosSeconds, v -> RexSettings.chaosSeconds = (int) v);
            case BOOST -> {
                cy = slide(ix, cy, iw, "HUD refreshes", RexSettings.hudRate + " times/s", 20, 240, 10, RexSettings.hudRate, v -> RexSettings.hudRate = (int) v);
                cy = slide(ix, cy, iw, "Show small things", String.format("%.2gx as far", RexSettings.farScale), .25f, 4, .25f, RexSettings.farScale, v -> RexSettings.farScale = v);
                if (minecraft.level != null) {
                    button(ix, cy + 2, iw, Icons.GAUGE, "Test my FPS", 0, () -> {
                        minecraft.setScreen(null);
                        Boost.startTest();
                    });
                    cy += 30;
                    for (String s : ui.wrap(Boost.result.isEmpty() ? "Compares off and on for 18 seconds. Stand still." : "Last test: " + Boost.result, iw, "small")) {
                        ui.text(s, ix, cy, "small", Ui.DIM);
                        cy += 11;
                    }
                }
            }
            case PHONE -> {
                button(ix, cy + 2, iw, Icons.SMARTPHONE, "Open the phone", 0, () -> {
                    m.on = true;
                    minecraft.setScreen(new Phone());
                });
                cy += 30;
            }
            default -> { }
        }
        if (Effects.ALL.containsKey(m) || m == Module.CHAOS) {
            button(ix, cy + 2, iw, null, "Turn off all effects", 2, () -> {
                Effects.allOff();
                Config.save();
            });
            cy += 30;
        }
        String key = switch (m) {
            case ZOOM -> keyName(1);
            case SNEAK -> keyName(5);
            case STOPWATCH -> keyName(6);
            case PHONE -> keyName(7);
            default -> null;
        };
        if (key != null) {
            ui.text("Key", ix, cy + 7, "text", Ui.TEXT);
            keyCap(ix + iw, cy + 7, key);
            cy += 22;
        }
        HudItem item = HudItem.ALL.get(m);
        if (item != null) {
            cy = slide(ix, cy, iw, "Size on screen", Math.round(item.scale * 100) + "%", .5f, 3, .05f, item.scale, v -> item.scale = v);
            if (m != Module.KEYSTROKES) cy = flag(ix, cy, iw, "Background", "bg" + m, () -> item.background, () -> {
                item.background = !item.background;
                Config.save();
            });
            button(ix, cy + 2, iw, Icons.MOVE, "Move on screen", 1, () -> {
                m.on = true;
                minecraft.setScreen(new HudEditor(this, item));
            });
        }
    }

    private int flag(int fx, int fy, int fw, String name, String id, BooleanSupplier on, Runnable act) {
        ui.text(name, fx, fy + 7, "text", Ui.TEXT);
        toggle(fx + fw - 24, fy, id, on.getAsBoolean(), act);
        return fy + 22;
    }

    private interface Set { void to(float v); }

    private int slide(int sx, int sy, int sw, String name, String value, float lo, float hi, float step, float now, Set set) {
        ui.text(name, sx, sy + 7, "text", Ui.TEXT);
        ui.text(value, sx + sw - ui.width(value, "bold"), sy + 7, "bold", Theme.accent());
        slider(sx, sy + 15, sw, (now - lo) / (hi - lo), p -> set.to(Math.clamp(Math.round((lo + p * (hi - lo)) / step) * step, lo, hi)));
        return sy + 34;
    }

    private static String keyName(int i) { return RexClient.keys().get(i).getTranslatedKeyMessage().getString(); }

    private void keyCap(int rx, int cy, String s) {
        int kw = ui.width(s, "bold") + 12;
        ui.framed(rx - kw, cy - 8, kw, 16, 4, Ui.WELL, 0xFF3A3E45);
        ui.text(s, rx - kw + 6, cy, "bold", Ui.TEXT);
    }

    // Waypoints

    private void waypoints() {
        int lx = left(), ww = room();
        ui.text("Waypoints", lx, y + 20, "head", Ui.TEXT);
        closeX();
        List<WaypointManager.Waypoint> all = WaypointManager.entries();
        int bw = buttonWidth(Icons.PLUS, "Save this spot");
        if (minecraft.player != null) button(lx + ww - bw - 22, y + 10, bw, Icons.PLUS, "Save this spot", 0, () -> {
            renaming = WaypointManager.addCurrent(minecraft);
            startRename();
        });
        scrolled(y + 44, top -> {
            if (all.isEmpty()) {
                ui.icon(Icons.MAP_PIN, lx + ww / 2, top + 60, Ui.DIM);
                ui.centre("No waypoints yet", lx + ww / 2, top + 80, "bold", Ui.TEXT);
                ui.centre("Save where you stand, or press " + keyName(2) + " while playing.", lx + ww / 2, top + 94, "small", Ui.DIM);
                return top + 110;
            }
            int cy = top;
            for (int i = 0; i < all.size(); i++) {
                way(all.get(i), i, lx, cy, ww);
                cy += 40;
            }
            return cy;
        });
    }

    private void way(WaypointManager.Waypoint p, int i, int lx, int cy, int ww) {
        boolean on = WaypointManager.activeIndex() == i, here = WaypointManager.sameDimension(minecraft, p);
        ui.round(lx, cy, ww, 36, 6, Ui.CARD);
        ui.icon(Icons.MAP_PIN, lx + 18, cy + 18, on ? Theme.accent() : Ui.DIM);
        String place = p.dimension().contains("nether") ? "Nether" : p.dimension().contains("end") ? "The End" : p.dimension().contains("overworld") ? "Overworld" : p.dimension();
        String far = here ? (int) WaypointManager.distance(minecraft, p) + " m away" : place;
        if (renaming == i) {
            field(wayName, lx + 34, cy + 8, 180, null);
            iconButton(lx + 218, cy + 8, Icons.CHECK, "Save name", Theme.accent(), this::finishRename);
        } else {
            ui.text(ui.fit(p.name(), ww - 200, "bold"), lx + 36, cy + 12, "bold", Ui.TEXT);
            ui.text(p.x() + "  " + p.y() + "  " + p.z() + "     " + far, lx + 36, cy + 25, "small", Ui.DIM);
        }
        iconButton(lx + ww - 26, cy + 8, Icons.TRASH_2, "Delete", Ui.DIM, () -> {
            renaming = -1;
            WaypointManager.remove(i);
        });
        iconButton(lx + ww - 48, cy + 8, Icons.PENCIL, "Rename", Ui.DIM, () -> {
            renaming = i;
            startRename();
        });
        button(lx + ww - 118, cy + 8, 64, null, on ? "Stop" : "Guide me", on ? 1 : 0, () -> WaypointManager.setActive(on ? -1 : i));
    }

    private void startRename() {
        if (renaming < 0 || renaming >= WaypointManager.entries().size()) return;
        wayName.set(WaypointManager.entries().get(renaming).name());
        typing = wayName;
    }

    private void finishRename() {
        WaypointManager.rename(renaming, wayName.value);
        renaming = -1;
        typing = null;
    }

    // Profiles

    private void profiles() {
        int lx = left(), ww = room();
        ui.text("Profiles", lx, y + 20, "head", Ui.TEXT);
        closeX();
        scrolled(y + 44, top -> {
            int cy = top, cell = (ww - 8) / 2, i = 0;
            for (String name : ProfileManager.names()) {
                int cx = lx + i % 2 * (cell + 8), py = cy + i / 2 * 52;
                boolean on = name.equals(ProfileManager.active());
                float t = Ui.fade("pro" + name, hover(cx, py, cell, 46));
                ui.framed(cx, py, cell, 46, 6, Ui.mix(Ui.CARD, Ui.HOVER, t), on ? Theme.accent() : Ui.CARD);
                ui.text(ui.fit(name, cell - 60, "bold"), cx + 12, py + 16, "bold", Ui.TEXT);
                ui.text(ui.fit(ProfileManager.about(name), cell - 24, "small"), cx + 12, py + 31, "small", Ui.DIM);
                area(cx, py, cell, 46, b -> ProfileManager.apply(name));
                if (on) ui.icon(Icons.CHECK, cx + cell - 16, py + 16, Theme.accent());
                if (ProfileManager.isCustom(name)) iconButton(cx + cell - (on ? 44 : 26), py + 6, Icons.TRASH_2, "Delete", Ui.DIM, () -> ProfileManager.delete(name));
                i++;
            }
            cy += (i + 1) / 2 * 52 + 12;
            ui.text("Save what's on now", lx, cy, "bold", Ui.TEXT);
            field(profileName, lx, cy + 12, 200, null);
            button(lx + 206, cy + 12, 54, null, "Save", 0, this::saveProfile);
            boolean mine = ProfileManager.isCustom(ProfileManager.active());
            if (ProfileManager.modified()) {
                int bx = lx + 268;
                if (mine) {
                    button(bx, cy + 12, 62, null, "Update", 1, () -> ProfileManager.saveCurrent(ProfileManager.active()));
                    bx += 68;
                }
                button(bx, cy + 12, 60, null, "Revert", 1, ProfileManager::revert);
            }
            if (!error.isEmpty()) ui.text(error, lx, cy + 42, "small", Ui.RED);
            return cy + 50;
        });
    }

    private void saveProfile() {
        if (ProfileManager.saveCurrent(profileName.value)) {
            profileName.set("");
            error = "";
            typing = null;
        } else error = "Pick another name. Letters, numbers, spaces and dashes work, and built-in names are taken.";
    }

    // Settings

    private void settings() {
        int lx = left(), ww = room();
        ui.text("Settings", lx, y + 20, "head", Ui.TEXT);
        closeX();
        scrolled(y + 44, top -> {
            int cy = top;
            ui.round(lx, cy, ww, 54, 6, Ui.CARD);
            ui.text("Color", lx + 12, cy + 15, "bold", Ui.TEXT);
            ui.text(Theme.NAMES[Math.floorMod(Theme.accent, Theme.NAMES.length)], lx + 12, cy + 33, "small", Ui.DIM);
            for (int i = 0; i < Theme.ACCENTS.length; i++) {
                int n = i, sx = lx + ww - 12 - (Theme.ACCENTS.length - i) * 26 + 6;
                boolean on = Math.floorMod(Theme.accent, Theme.ACCENTS.length) == i;
                if (on) {
                    ui.round(sx - 3, cy + 14, 26, 26, 13, Theme.ACCENTS[i]);
                    ui.round(sx - 1, cy + 16, 22, 22, 11, Ui.CARD);
                }
                ui.round(sx + 1, cy + 18, 18, 18, 9, Theme.ACCENTS[i]);
                tooltip(sx, cy + 17, 20, 20, Theme.NAMES[i]);
                area(sx - 2, cy + 15, 24, 24, b -> Theme.accent = n);
            }
            cy += 60;

            cy = group(lx, cy, ww, new Row("Menu size", "Automatic picks a size from your screen.", null, () -> new String[]{"Small", "Auto", "Large"}, RexSettings.menuSize + 1, i -> RexSettings.menuSize = i - 1),
                    new Row("HUD text", "Minecraft's own font, or the smooth one used here.", null, () -> new String[]{"Minecraft", "Smooth"}, RexSettings.smoothHud ? 1 : 0, i -> RexSettings.smoothHud = i == 1),
                    new Row("Blur the game", "Behind this menu.", () -> RexSettings.blur, null, 0, i -> RexSettings.blur = !RexSettings.blur),
                    new Row("Click sounds", "In this menu.", () -> RexSettings.clicks, null, 0, i -> RexSettings.clicks = !RexSettings.clicks));

            ui.text("Keys", lx, cy + 8, "bold", Ui.TEXT);
            ui.text("Change them in Minecraft's Controls screen.", lx + 34, cy + 8, "small", Ui.DIM);
            cy += 20;
            var keys = RexClient.keys();
            String[] names = {"Open this menu", "Zoom", "Save spot, or stop guiding", "Copy coordinates", "Send coordinates to chat", "Toggle sneak", "Start or stop stopwatch", "Open the phone"};
            ui.round(lx, cy, ww, names.length * 20 + 10, 6, Ui.CARD);
            for (int i = 0; i < names.length; i++) {
                ui.text(names[i], lx + 12, cy + 15 + i * 20, "text", Ui.TEXT);
                keyCap(lx + ww - 12, cy + 15 + i * 20, keys.get(i).getTranslatedKeyMessage().getString());
            }
            cy += names.length * 20 + 18;
            button(lx, cy, 104, Icons.ROTATE_CCW, "Reset settings", 1, RexSettings::reset);
            return cy + 24;
        });
    }

    private record Row(String name, String about, BooleanSupplier on, Supplier<String[]> choices, int active, java.util.function.IntConsumer pick) { }

    private int group(int lx, int cy, int ww, Row... rows) {
        ui.round(lx, cy, ww, rows.length * 32 + 4, 6, Ui.CARD);
        int ry = cy + 2;
        for (Row r : rows) {
            ui.text(r.name, lx + 12, ry + 11, "bold", Ui.TEXT);
            ui.text(r.about, lx + 12, ry + 23, "small", Ui.DIM);
            if (r.on != null) toggle(lx + ww - 36, ry + 9, r.name, r.on.getAsBoolean(), () -> r.pick.accept(0));
            else {
                String[] c = r.choices.get();
                int total = 4;
                for (String s : c) total += ui.width(s, "text") + 16;
                int sx = lx + ww - 12 - total;
                ui.round(sx, ry + 6, total, 20, 5, Ui.WELL);
                sx += 2;
                for (int i = 0; i < c.length; i++) {
                    int cw = ui.width(c[i], "text") + 16, n = i;
                    if (i == r.active) ui.round(sx, ry + 8, cw, 16, 4, 0xFF3A3E45);
                    ui.text(c[i], sx + 8, ry + 16, "text", i == r.active ? Ui.TEXT : Ui.DIM);
                    area(sx, ry + 6, cw, 20, b -> r.pick.accept(n));
                    sx += cw;
                }
            }
            ry += 32;
        }
        return cy + rows.length * 32 + 12;
    }

    @Override
    public boolean mouseScrolled(double sx, double sy, double sideways, double amount) {
        target = Math.clamp(target - (float) amount * 40, 0, limit);
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        boolean ctrl = (e.modifiers() & GLFW.GLFW_MOD_CONTROL) != 0;
        if (ctrl && e.key() == GLFW.GLFW_KEY_F && page == Page.MODULES) {
            typing = search;
            return true;
        }
        if (typing == search && search.value.isEmpty() && e.key() == GLFW.GLFW_KEY_ESCAPE) typing = null;
        else if (typing == null && e.key() == GLFW.GLFW_KEY_ESCAPE && page == Page.MODULES && open != null) {
            open = null;
            return true;
        }
        return super.keyPressed(e);
    }

    @Override
    public boolean charTyped(net.minecraft.client.input.CharacterEvent e) {
        // Start typing anywhere on the module page to search.
        if (typing == null && page == Page.MODULES && e.isAllowedChatCharacter() && e.codepoint() > ' ') typing = search;
        boolean used = super.charTyped(e);
        if (typing == search) scroll = target = 0;
        return used;
    }
}
