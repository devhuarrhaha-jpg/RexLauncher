package dev.rex.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.nio.charset.StandardCharsets;
import java.security.PrivateKey;
import java.security.Signature;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.Deque;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Keeps one connection to the Rex server and signs in with the certificate Mojang gave this game for chat.
 * Knows nothing about Minecraft, and calls back from its own thread.
 */
final class HubClient {
    enum Status { OFF, CONNECTING, ONLINE, WAITING, STOPPED }

    /** What Mojang signed for this account. All of it is public except the key, which never leaves this PC. */
    record Pass(UUID id, PrivateKey mine, byte[] publicKey, long expires, byte[] keySignature, String profile, String profileSignature) { }

    interface PassSource { Pass get() throws Exception; }

    private static final class Refused extends Exception {
        Refused(String why) { super(why); }
    }

    private final URI base;
    private final PassSource source;
    private final Consumer<JsonObject> incoming;
    private final java.util.function.BiConsumer<Status, String> changed;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ScheduledExecutorService thread = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "Rex Friends");
        t.setDaemon(true);
        return t;
    });

    // Only touched on the thread above.
    private boolean wanted;
    private WebSocket socket;
    private String token;
    private int failures;
    private long heardAt;
    private final Deque<String> outbox = new ArrayDeque<>();
    private boolean sending;

    HubClient(String base, PassSource source, Consumer<JsonObject> incoming, java.util.function.BiConsumer<Status, String> changed) {
        this.base = URI.create(base);
        this.source = source;
        this.incoming = incoming;
        this.changed = changed;
        thread.scheduleWithFixedDelay(this::beat, 40, 40, TimeUnit.SECONDS);
    }

    void start() {
        thread.execute(() -> {
            if (wanted) return;
            wanted = true;
            failures = 0;
            connect();
        });
    }

    void stop() {
        thread.execute(() -> {
            wanted = false;
            token = null;
            drop();
            changed.accept(Status.OFF, "");
        });
    }

    void send(JsonObject o) {
        String s = o.toString();
        thread.execute(() -> {
            if (socket == null || outbox.size() > 200) return;
            outbox.add(s);
            flush();
        });
    }

    /** One message at a time, because the socket refuses a second send while one is running. */
    private void flush() {
        if (sending || outbox.isEmpty() || socket == null) return;
        sending = true;
        WebSocket ws = socket;
        ws.sendText(outbox.poll(), true).whenCompleteAsync((ok, error) -> {
            if (ws != socket) return;
            sending = false;
            if (error != null) lost("Connection lost");
            else flush();
        }, thread);
    }

    private void drop() {
        WebSocket old = socket;
        socket = null;
        sending = false;
        outbox.clear();
        if (old != null) old.sendClose(WebSocket.NORMAL_CLOSURE, "").whenComplete((a, b) -> old.abort());
    }

    private void connect() {
        if (!wanted || socket != null) return;
        changed.accept(Status.CONNECTING, "");
        try {
            if (token == null) token = signIn();
            String at = base.toString().replaceFirst("^http", "ws") + "/ws";
            Ear ear = new Ear();
            socket = http.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(10)).header("Authorization", "Bearer " + token).buildAsync(URI.create(at), ear).get(15, TimeUnit.SECONDS);
            ear.socket = socket;
            heardAt = System.nanoTime();
            failures = 0;
            changed.accept(Status.ONLINE, "");
        } catch (Refused e) {
            wanted = false;
            changed.accept(Status.STOPPED, e.getMessage());
        } catch (Exception e) {
            Throwable why = e instanceof ExecutionException && e.getCause() != null ? e.getCause() : e;
            if (why instanceof WebSocketHandshakeException h && (h.getResponse().statusCode() == 401 || h.getResponse().statusCode() == 403)) token = null;
            lost("Can't reach the Rex server");
        }
    }

    private void lost(String why) {
        drop();
        if (!wanted) return;
        long wait = Math.min(300, 5L << Math.min(6, failures++));
        wait += (long) (Math.random() * wait / 2); // so everyone doesn't come back in the same second
        changed.accept(Status.WAITING, why);
        thread.schedule(this::connect, wait, TimeUnit.SECONDS);
    }

    private void beat() {
        if (socket == null) return;
        if (System.nanoTime() - heardAt > 100_000_000_000L) {
            lost("Connection lost");
            return;
        }
        outbox.add("ping");
        flush();
    }

    // Signing in

    private String signIn() throws Exception {
        Pass p = source.get();
        if (p == null) throw new Refused("Mojang didn't confirm your account. Restart the game from the launcher and try again.");
        JsonObject start = post("/auth/start", new JsonObject());
        String code = start.get("code").getAsString();
        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(p.mine);
        s.update(("Rex Friends sign-in " + code).getBytes(StandardCharsets.UTF_8));
        Base64.Encoder b64 = Base64.getEncoder();
        JsonObject proof = new JsonObject();
        proof.addProperty("id", p.id.toString().replace("-", ""));
        proof.addProperty("key", b64.encodeToString(p.publicKey));
        proof.addProperty("expires", p.expires);
        proof.addProperty("keySig", b64.encodeToString(p.keySignature));
        proof.addProperty("profile", p.profile);
        proof.addProperty("profileSig", p.profileSignature);
        proof.addProperty("sig", b64.encodeToString(s.sign()));
        JsonObject body = new JsonObject();
        body.addProperty("code", code);
        body.add("proof", proof);
        return post("/auth/finish", body).get("token").getAsString();
    }

    private JsonObject post(String path, JsonObject body) throws Exception {
        var res = http.send(HttpRequest.newBuilder(base.resolve(path)).timeout(Duration.ofSeconds(15)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build(), HttpResponse.BodyHandlers.ofString());
        JsonObject o = JsonParser.parseString(res.body()).getAsJsonObject();
        if (res.statusCode() == 200) return o;
        String why = o.has("error") ? o.get("error").getAsString() : "The Rex server said " + res.statusCode();
        if (res.statusCode() == 403) throw new Refused(why);
        throw new java.io.IOException(why);
    }

    private final class Ear implements WebSocket.Listener {
        volatile WebSocket socket;
        private final StringBuilder part = new StringBuilder();

        /** Runs on the client's thread, and only while this is still the current connection. */
        private void here(Runnable r) {
            thread.execute(() -> {
                if (HubClient.this.socket != null && HubClient.this.socket == socket) r.run();
            });
        }

        @Override
        public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
            part.append(data);
            if (part.length() > 2_000_000) {
                ws.abort();
                here(() -> lost("Connection lost"));
                return null;
            }
            if (last) {
                String s = part.toString();
                part.setLength(0);
                here(() -> {
                    heardAt = System.nanoTime();
                    if (s.equals("pong")) return;
                    try {
                        incoming.accept(JsonParser.parseString(s).getAsJsonObject());
                    } catch (RuntimeException ignored) { } // one bad message shouldn't end the connection
                });
            }
            ws.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket ws, int code, String reason) {
            here(() -> {
                if (code >= 4001 && code <= 4003) { // signed in elsewhere, deleted, banned
                    wanted = false;
                    drop();
                    token = null;
                    changed.accept(Status.STOPPED, code == 4001 ? "Signed in on another game" : code == 4002 ? "Account deleted" : "This account is banned from Rex Friends.");
                } else lost("Connection lost");
            });
            return null;
        }

        @Override
        public void onError(WebSocket ws, Throwable error) { here(() -> lost("Connection lost")); }
    }
}
