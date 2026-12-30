package longlong.worksite;

import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.SocketException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicInteger;
import longlong.gamechat.Conversation;
import longlong.gamechat.HostSpeech;
import longlong.gamechat.TogetherSpeech;
import longlong.gamechat.WavCodec;
import longlong.worksite.client.GameChatHttp;

/** Transport fixture only; no claim of an installed Coopanion or actual game acceptance. */
public final class GameChatHttpTest {
    private static final String PREFIX = "/craftai/game-chat/v1/";
    private static final AtomicInteger SUBMITS = new AtomicInteger(), STOPS = new AtomicInteger(), STATUS = new AtomicInteger();
    private static final AtomicInteger DESKTOP = new AtomicInteger(), NATIVE = new AtomicInteger();

    public static void main(String[] args) throws Exception {
        var server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        byte[] wav = WavCodec.encodePcm16(new byte[]{1, 2, 3, 4}, 16000, 1);
        byte[] bankFixture = WavCodec.encodePcm16(new byte[]{9, 8, 7, 6}, 48000, 1); // PCM transport fixture only.
        server.createContext(PREFIX, exchange -> {
            try (exchange) {
                String path = exchange.getRequestURI().getPath().substring(PREFIX.length());
                if (path.equals("status")) {
                    assert exchange.getRequestMethod().equals("GET");
                    int request = STATUS.incrementAndGet();
                    json(exchange, 200, switch (request) {
                        case 1 -> "{\"ready\":true,\"protocol\":1,\"asrAvailable\":true,\"speechAvailable\":true}";
                        case 2 -> "{\"ready\":true,\"protocol\":1,\"asrAvailable\":true,\"speechAvailable\":true,\"gameConnection\":\"reconnecting\"}";
                        case 5 -> "{\"ready\":false,\"protocol\":1,\"asrAvailable\":false,\"speechAvailable\":false}";
                        case 6 -> "{\"ready\":true,\"protocol\":2,\"asrAvailable\":true,\"speechAvailable\":true}";
                        default -> "{\"ready\":true,\"protocol\":1,\"asrAvailable\":true,\"speechAvailable\":true,\"gameConnection\":\"connected\"}";
                    });
                } else if (path.equals("messages")) {
                    assert exchange.getRequestMethod().equals("POST");
                    var body = JsonParser.parseString(body(exchange)).getAsJsonObject();
                    assert body.get("id").getAsString().equals("test-message");
                    assert body.get("text").getAsString().equals("请放入这个箱子");
                    var context = body.getAsJsonObject("context");
                    assert context.get("x").getAsInt() == 3 && context.get("y").getAsInt() == 64 && context.get("z").getAsInt() == -2;
                    assert context.get("dimension").getAsString().equals("minecraft:overworld");
                    assert context.get("block").getAsString().equals("minecraft:chest");
                    SUBMITS.incrementAndGet();
                    json(exchange, 200, "{\"id\":\"test-message\",\"cursor\":77,\"state\":\"queued\",\"reply\":\"\",\"progress\":[]}");
                } else if (path.equals("messages/test-message")) {
                    json(exchange, 200, "{\"id\":\"test-message\",\"cursor\":77,\"state\":\"running\",\"reply\":\"正在执行\",\"progress\":[\"craftai_delivery\"]}");
                } else if (path.equals("stop")) {
                    var body = JsonParser.parseString(body(exchange)).getAsJsonObject();
                    assert body.get("id").getAsString().equals("stop-message") && body.get("targetId").getAsString().equals("test-message");
                    STOPS.incrementAndGet();
                    json(exchange, 200, "{\"id\":\"stop-message\",\"cursor\":78,\"state\":\"completed\",\"reply\":\"已停止\",\"progress\":[]}");
                } else if (path.equals("transcribe")) {
                    assert exchange.getRequestHeaders().getFirst("Content-Type").equals("audio/wav");
                    assert Arrays.equals(exchange.getRequestBody().readAllBytes(), wav);
                    json(exchange, 200, "{\"text\":\"测试中文\",\"error\":null}");
                } else if (path.equals("speech")) {
                    assert JsonParser.parseString(body(exchange)).getAsJsonObject().get("text").getAsString().equals("已停止");
                    json(exchange, 200, "{\"units\":[{\"at\":0,\"key\":\"yi\",\"tone\":3,\"pos\":0,\"of\":1,\"end\":\"。\"}],\"bank\":{\"hz\":364,\"units\":{\"yi\":[0.5,0.12]}},\"pitchHz\":410,\"unitsPerSecond\":12}");
                } else if (path.equals("speech/bank.wav")) {
                    exchange.getResponseHeaders().set("Content-Type", "audio/wav");
                    exchange.sendResponseHeaders(200, bankFixture.length);
                    exchange.getResponseBody().write(bankFixture);
                } else {
                    json(exchange, 404, "{\"error\":\"unknown_message\"}");
                }
            } catch (AssertionError err) {
                throw new IOException("transport contract assertion failed", err);
            }
        });
        server.start();
        try {
            var client = new GameChatHttp(URI.create("http://127.0.0.1:" + server.getAddress().getPort() + PREFIX));
            var status = client.status().join();
            assert status.ready() && status.protocol() == 1 && status.asrAvailable() && status.speechAvailable();
            assert status.gameConnection() == null; // legacy World, chat still usable
            status = client.status().join();
            assert status.ready() && "reconnecting".equals(status.gameConnection());
            status = client.status().join();
            assert status.ready() && "connected".equals(status.gameConnection());
            var context = new Conversation.Context("minecraft:overworld", 3, 64, -2, "minecraft:chest");
            var sent = client.send("test-message", "请放入这个箱子", context).join();
            assert sent.cursor() == 77 && sent.state() == Conversation.State.QUEUED;
            var current = client.poll(sent.id()).join();
            assert current.cursor() == 77 && current.state() == Conversation.State.RUNNING;
            assert current.reply().equals("正在执行") && current.progress().equals(java.util.List.of("craftai_delivery"));
            assert client.stop("stop-message", sent.id()).join().reply().equals("已停止");
            assert client.transcribe(wav).join().text().equals("测试中文");
            var plan = client.speech("已停止").join();
            assert plan.bank().get("yi").offsetSeconds() == .5;
            cancelBankDownload(plan);
            assert Arrays.equals(client.speechBank().join(), bankFixture);
            try {
                client.poll("does-not-exist").join();
                throw new AssertionError("404 should remain visible");
            } catch (CompletionException failure) {
                assert failure.getCause() instanceof GameChatHttp.HttpFailure http && http.statusCode() == 404;
            }
            assert SUBMITS.get() == 1 && STOPS.get() == 1;
            // Real HTTP status responses choose exactly one branch, before any POST.
            client.route().join().dispatch(DESKTOP::incrementAndGet, NATIVE::incrementAndGet);
            client.route().join().dispatch(DESKTOP::incrementAndGet, NATIVE::incrementAndGet);
            client.route().join().dispatch(DESKTOP::incrementAndGet, NATIVE::incrementAndGet);
            client.route().join().dispatch(DESKTOP::incrementAndGet, NATIVE::incrementAndGet);
            assert DESKTOP.get() == 2 && NATIVE.get() == 2;
            // A desktop action alone fails: no invocation of the fallback callback.
            try {
                client.route().join().dispatch(() -> { throw new IllegalStateException("lost acknowledgement"); }, NATIVE::incrementAndGet);
                throw new AssertionError("desktop failure expected");
            } catch (IllegalStateException expected) { assert NATIVE.get() == 2; }
            assert SUBMITS.get() == 1 && STOPS.get() == 1;
        } finally {
            server.stop(0);
        }
        // No listener is the non-installed desktop companion case; no model key is needed.
        var absent = new GameChatHttp(URI.create("http://127.0.0.1:" + server.getAddress().getPort() + PREFIX));
        absent.route().join().dispatch(DESKTOP::incrementAndGet, NATIVE::incrementAndGet);
        assert DESKTOP.get() == 2 && NATIVE.get() == 3;
    }

    // Keep the response pending: a cancelled callback alone would still leave
    // the World server waiting for the download / decoder to finish.
    private static void cancelBankDownload(HostSpeech.Plan plan) throws IOException {
        try (var listener = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            listener.setSoTimeout(4000);
            var http = new GameChatHttp(URI.create("http://127.0.0.1:" + listener.getLocalPort() + PREFIX));
            var speech = new TogetherSpeech();
            var prepared = speech.prepare(CompletableFuture.completedFuture(plan), http::speechBank, Runnable::run, () -> true);
            try (var socket = listener.accept()) {
                socket.setSoTimeout(4000);
                var input = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
                String request = input.readLine();
                assert request.startsWith("GET " + PREFIX + "speech/bank.wav ");
                while (!input.readLine().isEmpty()) { /* header */ }
                speech.cancel();
                try {
                    assert input.read() == -1 : "the server must see the caller disconnect";
                } catch (SocketException reset) { /* connection reset is also a disconnect */ }
                assert prepared.isCompletedExceptionally();
            }
        }
    }

    private static String body(HttpExchange e) throws IOException {
        return new String(e.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    }

    private static void json(HttpExchange e, int status, String value) throws IOException {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        e.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        e.sendResponseHeaders(status, bytes.length);
        e.getResponseBody().write(bytes);
    }
}
