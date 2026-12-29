package dev.rex.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.exceptions.MinecraftClientHttpException;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.yggdrasil.YggdrasilAuthenticationService;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Crypt;
import net.minecraft.world.entity.player.ProfileKeyPair;
import net.minecraft.world.entity.player.ProfilePublicKey;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Friends, messages and cosmetics as the game sees them. Everything here runs on the game thread. */
final class Social {
    static final String SERVER = System.getProperty("rex.hub", "https://rex-hub.devhuarrhaha.workers.dev");

    static final class Friend {
        UUID id;
        String name, where = "";
        boolean on;
        long seen;
        int unread;
    }

    record Person(UUID id, String name) { }
    record Msg(boolean mine, String text, long at) { }
    record Report(int n, UUID id, String name, String by, String reason, List<String> log) { }
    private record Note(String icon, String title, String text, double born) { }

    static HubClient.Status status = HubClient.Status.OFF;
    static String why = "", line = "";
    static boolean lineBad, admin;
    private static double lineAt;
    static final List<Friend> FRIENDS = new ArrayList<>();
    static final List<Person> IN = new ArrayList<>(), OUT = new ArrayList<>(), BLOCKED = new ArrayList<>();
    static final Map<UUID, List<Msg>> CHATS = new HashMap<>();
    static final List<Report> REPORTS = new ArrayList<>();
    /** Whose chat is on screen, so its messages count as read. */
    static UUID reading;

    private static final Map<UUID, Map<String, String>> WORN = new HashMap<>();
    private static final Set<UUID> ASKED = new HashSet<>();
    static final Map<String, String> MINE = new HashMap<>(); // slot -> cosmetic
    static boolean mineChanged; // while offline, so ours wins over the server's copy
    private static final List<Note> NOTES = new ArrayList<>();
    private static HubClient hub;
    private static String sentWhere = "";
    private static int ticks;
    private static UUID myId;

    private Social() { }

    static double now() { return System.nanoTime() / 1e9; }
    static boolean online() { return status == HubClient.Status.ONLINE; }

    // Turning it on and off

    static void tick(Minecraft mc) {
        if (RexSettings.social && hub == null) {
            hub = new HubClient(SERVER, Social::pass, o -> mc.execute(() -> take(o)), (s, w) -> mc.execute(() -> changed(s, w)));
            hub.start();
        }
        if (!online() || ++ticks % 40 != 0) return;
        String where = where(mc);
        if (!where.equals(sentWhere)) {
            sentWhere = where;
            send("where", "where", where);
        }
        if (mc.level == null) return;
        JsonArray ids = new JsonArray();
        for (var p : mc.level.players()) if (p.getUUID().version() == 4 && !p.getUUID().equals(myId) && ASKED.add(p.getUUID())) ids.add(plain(p.getUUID()));
        if (!ids.isEmpty()) {
            JsonObject o = new JsonObject();
            o.addProperty("t", "look");
            o.add("ids", ids);
            hub.send(o);
        }
    }

    static void enable(boolean on) {
        RexSettings.social = on;
        Config.save();
        if (on && hub != null) hub.start();
        if (!on && hub != null) hub.stop();
        if (!on) forget();
    }

    static void retry() { if (hub != null) hub.start(); }

    private static void forget() {
        FRIENDS.clear();
        IN.clear();
        OUT.clear();
        BLOCKED.clear();
        CHATS.clear();
        WORN.clear();
        ASKED.clear();
        REPORTS.clear();
        admin = false;
    }

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("Rex Friends");

    /** Runs on the hub's thread, because it may wait for Mojang. */
    private static HubClient.Pass pass() throws Exception {
        Minecraft mc = Minecraft.getInstance();
        ProfileKeyPair pair = mc.getProfileKeyPairManager().prepareKeyPair().get(20, TimeUnit.SECONDS).orElse(null);
        if (pair == null) pair = certificate(mc);
        Property skin = signed(mc.getGameProfile());
        if (skin == null) {
            var again = mc.services().sessionService().fetchProfile(mc.getUser().getProfileId(), true);
            if (again != null) skin = signed(again.profile());
        }
        if (pair == null || skin == null) {
            LOG.warn("Can't sign in: Mojang gave no {}", pair == null ? "certificate" : "signed profile");
            return null;
        }
        var key = pair.publicKey().data();
        return new HubClient.Pass(mc.getUser().getProfileId(), pair.privateKey(), key.key().getEncoded(), key.expiresAt().toEpochMilli(), key.keySignature(), skin.value(), skin.signature());
    }

    private static Property signed(GameProfile p) { return p.properties().get("textures").stream().filter(Property::hasSignature).findFirst().orElse(null); }

    private static ProfileKeyPair own;

    /**
     * Mods like No Chat Reports keep the game from loading its certificate so that chat stays unsigned. Rex asks Mojang
     * for it directly, uses it for this sign-in only, and never hands it to the game, so chat is still unsigned.
     */
    private static ProfileKeyPair certificate(Minecraft mc) throws Exception {
        if (own != null && !own.dueRefresh()) return own;
        try {
            var r = new YggdrasilAuthenticationService(mc.getProxy()).createUserApiService(mc.getUser().getAccessToken()).getKeyPair();
            if (r == null || r.keyPair() == null || r.publicKeySignature() == null) return null;
            byte[] signature = new byte[r.publicKeySignature().remaining()];
            r.publicKeySignature().duplicate().get(signature);
            return own = new ProfileKeyPair(Crypt.stringToPemRsaPrivateKey(r.keyPair().privateKey()),
                    new ProfilePublicKey(new ProfilePublicKey.Data(Instant.parse(r.expiresAt()), Crypt.stringToRsaPublicKey(r.keyPair().publicKey()), signature)), Instant.parse(r.refreshedAfter()));
        } catch (MinecraftClientHttpException e) {
            LOG.warn("Mojang refused the certificate with code {}", e.getStatus());
            if (e.getStatus() == 401 || e.getStatus() == 403) return null; // not signed in
            throw e; // busy or down, so try again later
        }
    }

    private static void changed(HubClient.Status s, String w) {
        status = s;
        why = w;
        sentWhere = "";
        if (s != HubClient.Status.ONLINE) for (Friend f : FRIENDS) f.on = false;
        else ASKED.clear(); // cosmetics may have changed while we were away
        if (s == HubClient.Status.STOPPED) forget();
    }

    private static String where(Minecraft mc) {
        if (mc.level == null) return "menu";
        if (mc.hasSingleplayerServer()) return "single";
        ServerData d = mc.getCurrentServer();
        return !RexSettings.shareServer || d == null || d.isRealm() || d.isLan() ? "multi" : d.ip;
    }

    /** What a friend is doing, in words. */
    static String doing(Friend f) {
        if (!f.on) return f.seen == 0 ? "Offline" : "Offline, " + ago(f.seen);
        return switch (f.where) {
            case "" -> "Online";
            case "menu" -> "In the menus";
            case "single" -> "Playing alone";
            case "multi" -> "On a server";
            default -> "On " + f.where;
        };
    }

    static boolean joinable(Friend f) { return f.on && f.where.contains(".") && ServerAddress.isValidAddress(f.where); }

    static void join(Friend f) {
        Minecraft mc = Minecraft.getInstance();
        if (!joinable(f)) return;
        if (mc.level != null) mc.disconnectFromWorld(ClientLevel.DEFAULT_QUIT_MESSAGE);
        ConnectScreen.startConnecting(new TitleScreen(), mc, ServerAddress.parseString(f.where), new ServerData(f.name, f.where, ServerData.Type.OTHER), false, null);
    }

    private static String ago(long at) {
        long m = Math.max(0, System.currentTimeMillis() - at) / 60000;
        return m < 1 ? "just now" : m < 60 ? m + " min ago" : m < 1440 ? m / 60 + " h ago" : m / 1440 + " d ago";
    }

    // Sending

    static void send(String type, String... pairs) {
        if (hub == null) return;
        JsonObject o = new JsonObject();
        o.addProperty("t", type);
        for (int i = 0; i + 1 < pairs.length; i += 2) o.addProperty(pairs[i], pairs[i + 1]);
        hub.send(o);
    }

    static void about(String type, UUID id) { send(type, "id", plain(id)); }

    static void open(UUID id) {
        reading = id;
        about("history", id);
        for (Friend f : FRIENDS) if (f.id.equals(id)) f.unread = 0;
    }

    static int unread() { return IN.size() + FRIENDS.stream().mapToInt(f -> f.unread).sum(); }
    static Friend friend(UUID id) { return FRIENDS.stream().filter(f -> f.id.equals(id)).findFirst().orElse(null); }

    // Receiving

    static void take(JsonObject o) {
        switch (o.get("t").getAsString()) {
            case "state" -> state(o);
            case "on" -> {
                Friend f = friend(id(o));
                if (f == null) return;
                boolean came = !f.on && o.get("on").getAsBoolean();
                f.on = o.get("on").getAsBoolean();
                f.where = o.get("where").getAsString();
                if (!f.on) f.seen = System.currentTimeMillis();
                else if (came) note(Icons.USERS, f.name + " is online", "", .9f);
                sort();
            }
            case "asked" -> note(Icons.USER_PLUS, o.get("name").getAsString() + " wants to be friends", "Open Friends on your phone", 1.2f);
            case "joined" -> note(Icons.USERS, o.get("name").getAsString() + " accepted", "You're friends now", 1.2f);
            case "msg" -> {
                UUID with = id(o, "with");
                boolean mine = id(o, "src").equals(myId);
                List<Msg> chat = CHATS.computeIfAbsent(with, k -> new ArrayList<>());
                chat.add(new Msg(mine, o.get("text").getAsString(), o.get("at").getAsLong()));
                if (chat.size() > 200) chat.removeFirst();
                Friend f = friend(with);
                if (mine || f == null) return;
                if (with.equals(reading)) about("read", with);
                else {
                    f.unread++;
                    note(Icons.MESSAGE_CIRCLE, f.name, o.get("text").getAsString(), 1.5f);
                }
            }
            case "history" -> {
                List<Msg> chat = new ArrayList<>();
                for (JsonElement e : o.getAsJsonArray("list")) {
                    JsonObject m = e.getAsJsonObject();
                    chat.add(new Msg(id(m, "src").equals(myId), m.get("text").getAsString(), m.get("at").getAsLong()));
                }
                CHATS.put(id(o), chat);
            }
            case "worn" -> {
                for (var e : o.getAsJsonObject("worn").entrySet()) {
                    UUID who = uuid(e.getKey());
                    if (!who.equals(myId)) WORN.put(who, wear(e.getValue().getAsJsonObject()));
                }
            }
            case "reports" -> {
                REPORTS.clear();
                for (JsonElement e : o.getAsJsonArray("list")) {
                    JsonObject r = e.getAsJsonObject();
                    List<String> log = new ArrayList<>();
                    for (JsonElement l : r.getAsJsonArray("log")) log.add(l.getAsString());
                    REPORTS.add(new Report(r.get("n").getAsInt(), id(r), r.get("name").getAsString(), r.get("by").getAsString(), r.get("reason").getAsString(), log));
                }
            }
            case "ok" -> say(o.get("text").getAsString(), false);
            case "error" -> say(o.get("text").getAsString(), true);
            case "wiped" -> {
                RexSettings.social = false;
                Config.save();
            }
            default -> { }
        }
    }

    private static void state(JsonObject o) {
        myId = id(o);
        FRIENDS.clear();
        for (JsonElement e : o.getAsJsonArray("friends")) {
            JsonObject j = e.getAsJsonObject();
            Friend f = new Friend();
            f.id = id(j);
            f.name = j.get("name").getAsString();
            f.on = j.get("on").getAsBoolean();
            f.where = j.get("where").getAsString();
            f.seen = j.get("seen").getAsLong();
            f.unread = f.id.equals(reading) ? 0 : j.get("unread").getAsInt();
            FRIENDS.add(f);
        }
        sort();
        people(IN, o.getAsJsonArray("in"));
        people(OUT, o.getAsJsonArray("out"));
        people(BLOCKED, o.getAsJsonArray("blocked"));
        admin = o.get("admin").getAsBoolean();
        Map<String, String> theirs = wear(o.getAsJsonObject("wear"));
        if (mineChanged) sendWear();
        else if (!theirs.equals(MINE)) {
            MINE.clear();
            MINE.putAll(theirs);
            Config.save();
        }
    }

    private static void sort() { FRIENDS.sort(Comparator.comparing((Friend f) -> !f.on).thenComparing(f -> f.name.toLowerCase())); }

    private static void people(List<Person> to, JsonArray from) {
        to.clear();
        for (JsonElement e : from) to.add(new Person(id(e.getAsJsonObject()), e.getAsJsonObject().get("name").getAsString()));
    }

    static void say(String s, boolean bad) {
        line = s;
        lineBad = bad;
        lineAt = now();
    }

    static String line() { return now() - lineAt < 5 ? line : ""; }

    private static String plain(UUID id) { return id.toString().replace("-", ""); }
    private static UUID id(JsonObject o) { return id(o, "id"); }
    private static UUID id(JsonObject o, String key) { return uuid(o.get(key).getAsString()); }
    private static UUID uuid(String s) { return new UUID(Long.parseUnsignedLong(s.substring(0, 16), 16), Long.parseUnsignedLong(s.substring(16), 16)); }

    // Cosmetics

    private static Map<String, String> wear(JsonObject o) {
        Map<String, String> m = new HashMap<>();
        for (var e : o.entrySet()) m.put(e.getKey(), e.getValue().getAsString());
        return m;
    }

    /** What someone wears, or an empty map. */
    static Map<String, String> worn(UUID id) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && id.equals(mc.player.getUUID())) return MINE;
        return RexSettings.seeCosmetics ? WORN.getOrDefault(id, Map.of()) : Map.of();
    }

    static void putOn(String slot, String id) {
        if (id == null) MINE.remove(slot);
        else MINE.put(slot, id);
        mineChanged = true;
        if (online()) sendWear();
        Config.save();
    }

    private static void sendWear() {
        JsonObject w = new JsonObject();
        MINE.forEach(w::addProperty);
        JsonObject o = new JsonObject();
        o.addProperty("t", "wear");
        o.add("wear", w);
        hub.send(o);
        mineChanged = false;
        Config.save();
    }

    // Little notes at the top of the screen

    static void note(String icon, String title, String text, float pitch) {
        if (!RexSettings.socialNotes) return;
        NOTES.add(new Note(icon, title, text, now()));
        if (NOTES.size() > 4) NOTES.removeFirst();
        Fun.play(SoundEvents.EXPERIENCE_ORB_PICKUP, pitch, .35f);
    }

    static void drawNotes(Ui ui) {
        double t = now();
        NOTES.removeIf(n -> t - n.born > 5);
        int y = 6;
        for (Note n : NOTES) {
            double age = t - n.born;
            float in = (float) Math.clamp(Math.min(age * 5, (5 - age) * 4), 0, 1);
            int w = Math.min(ui.width - 20, Math.max(ui.width(n.title, "bold"), Math.min(170, ui.width(n.text, "small"))) + 42), h = n.text.isEmpty() ? 22 : 30;
            int x = (ui.width - w) / 2, at = Math.round(y - (1 - in) * (h + 8));
            ui.round(x, at, w, h, 8, 0xF0141517);
            ui.icon(n.icon, x + 16, at + h / 2, Theme.accent());
            ui.text(ui.fit(n.title, w - 38, "bold"), x + 29, at + 11, "bold", Ui.TEXT);
            if (!n.text.isEmpty()) ui.text(ui.fit(n.text, w - 38, "small"), x + 29, at + 21, "small", Ui.DIM);
            y += Math.round((h + 4) * in);
        }
    }
}
