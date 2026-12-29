package dev.rex.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/** Chat with an AI from inside the game: a free one on this PC through Ollama, or Claude or ChatGPT with your own key. */
final class Ai {
    enum Who { LOCAL("Local"), CLAUDE("Claude"), CHATGPT("ChatGPT");
        final String label;
        Who(String label) { this.label = label; }
    }

    enum Mood {
        HELPER("Helper", "You are a friendly Minecraft buddy. Give correct, practical answers."),
        ROAST("Roast me", "You are a savage but good-natured roast comedian. Tease the player about how they play. Never be hateful."),
        VILLAGER("Villager", "You are a Minecraft villager. Start with a 'Hmm'. You overcharge for everything and are suspicious of the player."),
        PIRATE("Pirate", "You are a dramatic pirate stuck inside a Minecraft server.");
        final String label, prompt;
        Mood(String label, String prompt) {
            this.label = label;
            this.prompt = prompt;
        }
    }

    record Line(boolean mine, String text) { }

    static final List<Line> LINES = new ArrayList<>(); // game thread only
    static Who who = Who.LOCAL;
    static Mood mood = Mood.HELPER;
    static boolean waiting, offline;
    static String localModel = "";
    private static int asked;
    /** Kept in the user folder, not in the instance, so it never ends up in a shared pack. */
    static final Path KEYS = Path.of(System.getProperty("user.home"), ".rexclient", "ai.properties");
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();

    private Ai() { }

    static Properties keys() {
        Properties p = new Properties();
        try (var in = Files.newInputStream(KEYS)) {
            p.load(in);
        } catch (IOException | IllegalArgumentException ignored) { }
        return p;
    }

    static boolean ready() { return who == Who.LOCAL || !keys().getProperty(who == Who.CLAUDE ? "claude.key" : "chatgpt.key", "").isBlank(); }

    /** Makes the key file if needed and opens it in the text editor. */
    static void openKeys() {
        try {
            if (!Files.exists(KEYS)) {
                Files.createDirectories(KEYS.getParent());
                Files.writeString(KEYS, """
                        # Paste your own API key after the = sign, save, and go back to the game.
                        # Keys stay in this file. Never share it.
                        claude.key=
                        claude.model=claude-haiku-5-5
                        chatgpt.key=
                        chatgpt.model=chat-latest
                        """);
            }
            if (Tunes.WINDOWS) new ProcessBuilder("notepad.exe", KEYS.toString()).start();
            else net.minecraft.util.Util.getPlatform().openPath(KEYS);
        } catch (IOException e) {
            LINES.add(new Line(false, "I couldn't open the key file at " + KEYS));
        }
    }

    static void startOllama() {
        try {
            new ProcessBuilder("ollama", "serve").redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            offline = false;
            LINES.add(new Line(false, "Starting Ollama. Try again in a few seconds."));
        } catch (IOException e) {
            LINES.add(new Line(false, "Ollama isn't installed. Get it from ollama.com, then run: ollama pull llama3.2"));
        }
    }

    static void clear() {
        LINES.clear();
        asked++;
        waiting = offline = false;
    }

    static void send(String text) {
        if (text.isBlank() || waiting) return;
        LINES.add(new Line(true, text.trim()));
        waiting = true;
        offline = false;
        int id = ++asked;
        Who to = who;
        String system = mood.prompt + " You are chatting with a player inside Minecraft on a tiny phone screen, so keep it under 60 words, plain text, no markdown. " + situation();
        List<Line> history = new ArrayList<>(LINES.subList(Math.max(0, LINES.size() - 12), LINES.size()));
        while (!history.isEmpty() && !history.getFirst().mine) history.removeFirst();
        Thread t = new Thread(() -> {
            String out;
            boolean down = false;
            try {
                out = ask(to, system, history);
            } catch (ConnectException | java.net.http.HttpConnectTimeoutException e) {
                down = to == Who.LOCAL;
                out = down ? "Ollama isn't running on this PC." : "I can't reach " + to.label + ". Check your internet.";
            } catch (Exception e) {
                out = "That didn't work: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            }
            String answer = out.replaceAll("(?s)<think>.*?</think>", "").strip();
            boolean wasDown = down;
            Minecraft.getInstance().execute(() -> {
                if (id != asked) return; // cleared meanwhile
                LINES.add(new Line(false, answer.isEmpty() ? "(no answer)" : answer));
                waiting = false;
                offline = wasDown;
            });
        }, "Rex AI");
        t.setDaemon(true);
        t.start();
    }

    private static String situation() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return "";
        return String.format("Right now the player has %.0f of %.0f health and %d of 20 food, holds %s, and is in the %s at Y %d.", mc.player.getHealth(), mc.player.getMaxHealth(),
                mc.player.getFoodData().getFoodLevel(), mc.player.getMainHandItem().isEmpty() ? "nothing" : mc.player.getMainHandItem().getHoverName().getString(),
                mc.level.dimension().identifier().getPath(), mc.player.getBlockY());
    }

    private static String ask(Who to, String system, List<Line> history) throws IOException, InterruptedException {
        Properties keys = keys();
        JsonArray messages = new JsonArray();
        if (to != Who.CLAUDE) messages.add(message("system", system));
        for (Line l : history) messages.add(message(l.mine ? "user" : "assistant", l.text));
        JsonObject body = new JsonObject();
        body.add("messages", messages);
        switch (to) {
            case LOCAL -> {
                body.addProperty("model", localModel());
                body.addProperty("stream", false);
                return post("http://localhost:11434/api/chat", body).getAsJsonObject("message").get("content").getAsString();
            }
            case CLAUDE -> {
                body.addProperty("model", keys.getProperty("claude.model", "claude-haiku-5-5").trim());
                body.addProperty("max_tokens", 400);
                body.addProperty("system", system);
                StringBuilder out = new StringBuilder();
                for (var part : post("https://api.anthropic.com/v1/messages", body, "x-api-key", keys.getProperty("claude.key", "").trim(), "anthropic-version", "2023-06-01").getAsJsonArray("content"))
                    if (part.getAsJsonObject().has("text")) out.append(part.getAsJsonObject().get("text").getAsString());
                return out.toString();
            }
            default -> {
                body.addProperty("model", keys.getProperty("chatgpt.model", "chat-latest").trim());
                return post("https://api.openai.com/v1/chat/completions", body, "Authorization", "Bearer " + keys.getProperty("chatgpt.key", "").trim())
                        .getAsJsonArray("choices").get(0).getAsJsonObject().getAsJsonObject("message").get("content").getAsString();
            }
        }
    }

    private static JsonObject message(String role, String text) {
        JsonObject m = new JsonObject();
        m.addProperty("role", role);
        m.addProperty("content", text);
        return m;
    }

    /** The first general chat model Ollama has. */
    private static String localModel() throws IOException, InterruptedException {
        var res = HTTP.send(HttpRequest.newBuilder(URI.create("http://localhost:11434/api/tags")).timeout(Duration.ofSeconds(5)).build(), HttpResponse.BodyHandlers.ofString());
        String best = null;
        for (var m : JsonParser.parseString(res.body()).getAsJsonObject().getAsJsonArray("models")) {
            String name = m.getAsJsonObject().get("name").getAsString();
            if (best == null || name.startsWith("llama") && !best.startsWith("llama")) best = name;
        }
        if (best == null) throw new IOException("Ollama has no model yet. Run: ollama pull llama3.2");
        localModel = best;
        return best;
    }

    private static JsonObject post(String url, JsonObject body, String... headers) throws IOException, InterruptedException {
        var b = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(90)).header("Content-Type", "application/json");
        for (int i = 0; i + 1 < headers.length; i += 2) b.header(headers[i], headers[i + 1]);
        var res = HTTP.send(b.POST(HttpRequest.BodyPublishers.ofString(body.toString())).build(), HttpResponse.BodyHandlers.ofString());
        JsonObject out;
        try {
            out = JsonParser.parseString(res.body()).getAsJsonObject();
        } catch (RuntimeException e) {
            throw new IOException("the server answered with code " + res.statusCode());
        }
        if (res.statusCode() == 401) throw new IOException("the key was refused. Check it in the key file");
        if (res.statusCode() != 200) {
            var err = out.get("error");
            throw new IOException(err == null ? "code " + res.statusCode() : err.isJsonObject() && err.getAsJsonObject().has("message") ? err.getAsJsonObject().get("message").getAsString() : err.getAsString());
        }
        return out;
    }
}
