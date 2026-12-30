package longlong.worksite.client;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonParseException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import longlong.gamechat.Conversation;
import longlong.gamechat.HostSpeech;

/** Ours Craft World's loopback-only product endpoint; one asynchronous request per user action. */
public final class GameChatHttp {
    public static final URI DEFAULT_ROOT = URI.create("http://127.0.0.1:17894/craftai/game-chat/v1/");
    private static final Duration CHAT_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration VOICE_TIMEOUT = Duration.ofMinutes(3);
    private static final Duration TOGETHER_TIMEOUT = Duration.ofSeconds(3);
    private static final Gson JSON = new Gson();

    public record Status(boolean ready, int protocol, boolean asrAvailable, boolean speechAvailable, boolean imageAvailable,
                         String gameConnection, String error) {}
    /** A fresh, read-only probe chooses the backend before any message is submitted.
     * Failure of the chosen backend is not a reason to send the same turn elsewhere. */
    public record Route(Status status, Throwable failure) {
        public boolean desktop() { return failure == null && status != null && status.ready() && status.protocol() == 1; }
        public void dispatch(Runnable desktopAction, Runnable nativeAction) {
            if (desktop()) desktopAction.run();
            else nativeAction.run();
        }
    }
    public record Transcription(String text, String error) {}

    public static final class HttpFailure extends RuntimeException {
        private final int statusCode;
        public HttpFailure(int statusCode, String message) { super(message); this.statusCode = statusCode; }
        public int statusCode() { return statusCode; }
    }

    private final HttpClient client;
    private final URI root;

    public GameChatHttp() { this(localRoot()); }

    /** Match World's existing port override. The host is never configurable. */
    private static URI localRoot() {
        String configured = System.getenv("CRAFTAI_GAME_CHAT_PORT");
        if (configured == null || configured.isBlank()) return DEFAULT_ROOT;
        int port = Integer.parseInt(configured);
        if (port <= 0 || port > 65535) throw new IllegalArgumentException("Invalid CRAFTAI_GAME_CHAT_PORT");
        return URI.create("http://127.0.0.1:" + port + DEFAULT_ROOT.getPath());
    }
    public GameChatHttp(URI root) {
        this.root = URI.create(root.toString().endsWith("/") ? root.toString() : root + "/");
        client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    }

    public CompletableFuture<Status> status() {
        return json(get("status", CHAT_TIMEOUT)).thenApply(body ->
                new Status(booleanValue(body, "ready"), body.get("protocol").getAsInt(),
                        booleanValue(body, "asrAvailable"), booleanValue(body, "speechAvailable"),
                        booleanValue(body, "imageAvailable"),
                        optionalString(body, "gameConnection"), string(body, "error", null)));
    }

    public CompletableFuture<Route> route() {
        return status().handle(Route::new);
    }

    public CompletableFuture<Conversation.Receipt> send(String id, String text, Conversation.Context context) {
        JsonObject body = new JsonObject();
        body.addProperty("id", id);
        body.addProperty("text", text);
        if (context != null) body.add("context", JSON.toJsonTree(context));
        return json(postJson("messages", body, CHAT_TIMEOUT)).thenApply(GameChatHttp::receipt);
    }

    public CompletableFuture<Conversation.Receipt> poll(String id) {
        return json(get("messages/" + id, CHAT_TIMEOUT)).thenApply(GameChatHttp::receipt);
    }

    public CompletableFuture<String> ideaSession(String scope) {
        var body = new JsonObject();
        body.addProperty("scope", scope);
        return json(postJson("ideas/session", body, TOGETHER_TIMEOUT))
                .thenApply(response -> java.util.UUID.fromString(response.get("epoch").getAsString()).toString());
    }

    public CompletableFuture<Conversation.Receipt> idea(String id, String epoch) {
        var body = new JsonObject();
        body.addProperty("id", id);
        body.addProperty("epoch", epoch);
        return json(postJson("ideas", body, CHAT_TIMEOUT)).thenApply(GameChatHttp::receipt);
    }

    public CompletableFuture<Void> retireIdea(String id) {
        var body = new JsonObject();
        body.addProperty("id", id);
        return json(postJson("ideas/close", body, CHAT_TIMEOUT)).thenAccept(ignored -> {});
    }

    public CompletableFuture<Conversation.Receipt> stop(String id, String targetId) {
        JsonObject body = new JsonObject();
        body.addProperty("id", id);
        if (targetId != null) body.addProperty("targetId", targetId);
        return json(postJson("stop", body, CHAT_TIMEOUT)).thenApply(GameChatHttp::receipt);
    }

    public CompletableFuture<Transcription> transcribe(byte[] wav) {
        var request = HttpRequest.newBuilder(root.resolve("transcribe")).timeout(VOICE_TIMEOUT)
                .header("Content-Type", "audio/wav").POST(HttpRequest.BodyPublishers.ofByteArray(wav)).build();
        return json(request).thenApply(body -> new Transcription(string(body, "text", ""), string(body, "error", null)));
    }

    public CompletableFuture<String> openTogether(String scope, String region, boolean continuous, boolean voice, boolean pixels) {
        var input = new JsonObject();
        input.addProperty("scope", scope);
        if (region != null) input.addProperty("region", region);
        input.addProperty("continuous", continuous);
        input.addProperty("voice", voice);
        input.addProperty("pixels", pixels);
        return json(postJson("together/open", input, TOGETHER_TIMEOUT))
                .thenApply(response -> java.util.UUID.fromString(response.get("session").getAsString()).toString());
    }

    public CompletableFuture<Boolean> pulseTogether(String session) {
        return json(postJson("together/pulse", grant(session), TOGETHER_TIMEOUT))
                .thenApply(response -> booleanValue(response, "ready"));
    }

    public CompletableFuture<Void> closeTogether(String session) {
        return json(postJson("together/close", grant(session), TOGETHER_TIMEOUT)).thenAccept(ignored -> {});
    }

    public CompletableFuture<Transcription> recognizeTogether(String session, int seq, byte[] wav) {
        var request = HttpRequest.newBuilder(root.resolve("together/transcribe")).timeout(VOICE_TIMEOUT)
                .header("Content-Type", "audio/wav")
                .header("X-Ourscraft-Session", session).header("X-Ourscraft-Sequence", Integer.toString(seq))
                .POST(HttpRequest.BodyPublishers.ofByteArray(wav)).build();
        return json(request).thenApply(body -> new Transcription(string(body, "text", ""), string(body, "error", null)));
    }

    /** A voice commit references the recognized draft, never arbitrary text or raw audio. */
    public CompletableFuture<Conversation.Receipt> sendTogether(String session, int seq, String id, List<String> cells, byte[] png) {
        var input = grant(session);
        input.addProperty("id", id);
        input.addProperty("seq", seq);
        input.addProperty("kind", cells == null ? "voice" : "watch");
        if (cells != null) input.add("cells", JSON.toJsonTree(cells));
        if (png != null) input.addProperty("png", Base64.getEncoder().encodeToString(png));
        return json(postJson("together/messages", input, CHAT_TIMEOUT)).thenApply(GameChatHttp::receipt);
    }

    private static JsonObject grant(String session) {
        var input = new JsonObject();
        input.addProperty("session", session);
        return input;
    }

    public CompletableFuture<HostSpeech.Plan> speech(String text) {
        JsonObject body = new JsonObject();
        body.addProperty("text", text);
        return json(postJson("speech", body, VOICE_TIMEOUT)).thenApply(GameChatHttp::speechPlan);
    }

    public CompletableFuture<byte[]> speechBank() {
        return client.sendAsync(get("speech/bank.wav", VOICE_TIMEOUT), HttpResponse.BodyHandlers.ofByteArray())
                .thenApply(response -> {
                    if (response.statusCode() / 100 != 2)
                        throw failure(response.statusCode(), new String(response.body(), StandardCharsets.UTF_8));
                    return response.body();
                });
    }

    private HttpRequest get(String path, Duration timeout) {
        return HttpRequest.newBuilder(root.resolve(path)).timeout(timeout).GET().build();
    }

    private HttpRequest postJson(String path, JsonObject body, Duration timeout) {
        return HttpRequest.newBuilder(root.resolve(path)).timeout(timeout)
                .header("Content-Type", "application/json; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(JSON.toJson(body), StandardCharsets.UTF_8)).build();
    }

    private CompletableFuture<JsonObject> json(HttpRequest request) {
        return client.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)).thenApply(response -> {
            if (response.statusCode() / 100 != 2) throw failure(response.statusCode(), response.body());
            return JsonParser.parseString(response.body()).getAsJsonObject();
        });
    }

    private static HttpFailure failure(int status, String body) {
        String reason = null;
        try { reason = string(JsonParser.parseString(body).getAsJsonObject(), "error", null); }
        catch (RuntimeException ignored) {}
        return new HttpFailure(status, "HTTP " + status + (reason == null || reason.isBlank() ? "" : ": " + reason));
    }

    private static Conversation.Receipt receipt(JsonObject body) {
        String id = body.get("id").getAsString();
        var state = Conversation.State.valueOf(body.get("state").getAsString().toUpperCase(Locale.ROOT));
        Long cursor = body.has("cursor") && !body.get("cursor").isJsonNull() ? body.get("cursor").getAsLong() : null;
        List<String> progress = new ArrayList<>();
        if (body.has("progress") && body.get("progress").isJsonArray())
            for (JsonElement value : body.getAsJsonArray("progress")) progress.add(value.getAsString());
        return new Conversation.Receipt(id, cursor, state, string(body, "reply", ""), progress, string(body, "error", null));
    }

    private static HostSpeech.Plan speechPlan(JsonObject body) {
        var units = new ArrayList<HostSpeech.Unit>();
        for (JsonElement element : body.getAsJsonArray("units")) {
            JsonObject u = element.getAsJsonObject();
            units.add(new HostSpeech.Unit(integer(u, "at"), u.get("key").getAsString(), integer(u, "tone"),
                    booleanValue(u, "stress"), booleanValue(u, "weak"), integer(u, "pos"), integer(u, "of"), string(u, "end", "")));
        }
        JsonObject manifest = body.getAsJsonObject("bank");
        double hz = manifest.get("hz").getAsDouble();
        var bank = new LinkedHashMap<String, HostSpeech.Slice>();
        for (var entry : manifest.getAsJsonObject("units").entrySet()) {
            JsonArray pair = entry.getValue().getAsJsonArray();
            if (pair.size() != 2) throw new JsonParseException("Invalid host bank slice");
            bank.put(entry.getKey(), new HostSpeech.Slice(pair.get(0).getAsDouble(), pair.get(1).getAsDouble()));
        }
        double pitch = body.has("pitchHz") ? body.get("pitchHz").getAsDouble() : 400;
        double speed = body.has("unitsPerSecond") ? body.get("unitsPerSecond").getAsDouble() : 13;
        return new HostSpeech.Plan(units, hz, bank, pitch, speed);
    }

    private static String string(JsonObject json, String field, String fallback) {
        return json.has(field) && !json.get(field).isJsonNull() ? json.get(field).getAsString() : fallback;
    }
    private static String optionalString(JsonObject json, String field) {
        var value = json.get(field);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() ? value.getAsString() : null;
    }
    private static boolean booleanValue(JsonObject json, String field) {
        return json.has(field) && !json.get(field).isJsonNull() && json.get(field).getAsBoolean();
    }
    private static int integer(JsonObject json, String field) {
        return json.has(field) && !json.get(field).isJsonNull() ? json.get(field).getAsInt() : 0;
    }
}
