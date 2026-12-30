package longlong.worksite.client;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import longlong.gamechat.Conversation;
import longlong.gamechat.TogetherSpeech;
import longlong.gamechat.WavCodec;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The client runtime stays alive while the small chat screen is closed. All state mutation
 * and Minecraft access occur on the game thread; HTTP, file IO and audio stay off it. */
final class GameChatRuntime {
    private static final Logger LOG = LoggerFactory.getLogger("ourscraft/GameChat");
    private static final long STATUS_INTERVAL = 2_000_000_000L;
    private static final long POLL_INTERVAL = 750_000_000L;
    private static final long RETRY_INTERVAL = 2_000_000_000L;

    enum VoiceSource { KEY, BUTTON }

    private static final class Pending {
        final String id;
        boolean inFlight;
        boolean routing;
        boolean media;
        long nextPoll;
        Pending(String id) { this.id = id; }
    }
    private record SpeechJob(String id, String text, boolean media) {}

    private final GameChatHttp http = new GameChatHttp();
    private final Conversation history = new Conversation();
    private final Map<String, Pending> pending = new LinkedHashMap<>();
    private final GameSpeechPlayer speaker = new GameSpeechPlayer();
    private final ArrayDeque<SpeechJob> speechQueue = new ArrayDeque<>();
    private final ExecutorService voiceWorker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "ourscraft microphone and WAV import");
        thread.setDaemon(true);
        return thread;
    });
    private final TogetherClient together = new TogetherClient(this, http, voiceWorker);

    private ClientLevel level;
    private long worldGeneration;
    private GameChatHttp.Status status;
    private boolean statusInFlight;
    private long nextStatus;
    private String connectionError;
    private String draft = "";
    private long draftVersion;
    private boolean speechInFlight;
    private TogetherSpeech preparation;
    private String activeSpeechId;
    private long speechGeneration;
    private Component speechMessage = Component.empty();

    private long voiceGeneration;
    private MicrophoneRecorder recorder;
    private VoiceSource voiceSource;
    private CompletableFuture<?> voiceRequest;
    private Component voiceMessage = t("voice.hint");

    static Component t(String key, Object... args) { return Component.translatable("craftai.gamechat." + key, args); }

    TogetherClient together() { return together; }

    boolean mediaBusy() {
        return !pending.isEmpty() || recorder != null || voiceRequest != null || speechInFlight || !speechQueue.isEmpty();
    }

    void submitTogether(Minecraft mc, String id, String text, CompletableFuture<Conversation.Receipt> operation) {
        history.begin(id, text, null, false);
        startRequest(mc, id, operation, true);
    }

    void retireTogether(String id) {
        if (id == null) return;
        Pending request = pending.get(id);
        if (request != null && request.media) {
            pending.remove(id);
            history.fail(id, TogetherClient.label("retired").getString());
        }
        speechQueue.removeIf(job -> id.equals(job.id()));
        if (id.equals(activeSpeechId)) stopActiveSpeech();
    }

    void tick(Minecraft mc, boolean panelOpen) {
        if (mc.level != level || mc.player == null) {
            resetWorld();
            level = mc.player == null ? null : mc.level;
        }
        if (level == null) return;
        if (recorder != null && (!mc.isWindowActive() || !(mc.screen instanceof GameChatScreen))) {
            cancelVoice(true);
        }
        long now = System.nanoTime();
        together.tick(mc);
        if ((panelOpen || pending.values().stream().anyMatch(p -> !p.media)) && !statusInFlight && now >= nextStatus) requestStatus(mc);
        for (Pending request : List.copyOf(pending.values())) {
            if (!request.inFlight && now >= request.nextPoll) requestPoll(mc, request);
        }
        startSpeech(mc);
    }

    void opened(Minecraft mc) {
        if (!statusInFlight) requestStatus(mc);
    }

    void resetWorld() {
        if (level == null && pending.isEmpty() && recorder == null && voiceRequest == null && !speechInFlight && speechQueue.isEmpty()) return;
        together.stop(Minecraft.getInstance(), "interrupted");
        worldGeneration++;
        level = null;
        pending.clear();
        history.clear();
        status = null;
        statusInFlight = false;
        connectionError = null;
        nextStatus = 0;
        setDraft("");
        cancelVoice(false);
        stopSpeech();
        speechMessage = Component.empty();
    }

    private void requestStatus(Minecraft mc) {
        statusInFlight = true;
        long generation = worldGeneration;
        http.status().whenComplete((value, failure) -> mc.execute(() -> {
            if (generation != worldGeneration) return;
            statusInFlight = false;
            nextStatus = System.nanoTime() + STATUS_INTERVAL;
            if (failure != null) {
                status = null;
                connectionError = describe(failure);
            } else {
                status = value;
                connectionError = value.protocol() == 1 ? value.error() : "Protocol " + value.protocol();
            }
        }));
    }

    Component connectionLine() {
        if (status != null && status.ready() && status.protocol() == 1)
            return t("connected", t(status.asrAvailable() ? "available" : "unavailable"),
                    t(status.speechAvailable() ? "available" : "unavailable"));
        if (statusInFlight && connectionError == null && status == null) return t("checking");
        if (status == null && connectionError == null) return t("checking");
        return t("native_route");
    }

    boolean connected() { return status != null && status.ready() && status.protocol() == 1; }

    boolean gameConnected() { return connected() && "connected".equals(status.gameConnection()); }
    boolean localAsrAvailable() { return connected() && status.asrAvailable(); }
    boolean imageAvailable() { return connected() && status.imageAvailable(); }

    Component gameConnectionLine() {
        if (!connected()) return nativeAvailableRoute() ? t("game_connection.native") : t("checking");
        var connection = status.gameConnection();
        if (connection == null) return t("game_connection.unknown");
        return switch (connection) {
            case "connected", "reconnecting", "not_configured", "offline" -> t("game_connection." + connection);
            default -> t("game_connection.unknown");
        };
    }

    public String draft() { return draft; }
    long draftVersion() { return draftVersion; }
    void setDraft(String value) {
        if (!draft.equals(value)) {
            draft = value;
            draftVersion++;
        }
    }

    List<Conversation.View> history() { return history.history(); }

    boolean send(Minecraft mc, Conversation.Context context) {
        String text = draft.trim();
        if (text.isEmpty()) return false;
        setDraft("");
        String id = UUID.randomUUID().toString();
        history.begin(id, text, context, false);
        LOG.info("ourscraft game chat send requested id={} context={}", id, context);
        // Probe for each new message; a stale earlier status must not choose the provider.
        Pending choosing = new Pending(id);
        choosing.inFlight = choosing.routing = true;
        pending.put(id, choosing);
        long generation = worldGeneration;
        http.route().whenComplete((route, failure) -> mc.execute(() -> {
            if (generation != worldGeneration || pending.get(id) != choosing) return;
            var decision = failure == null ? route : new GameChatHttp.Route(null, failure);
            status = decision.status();
            connectionError = decision.failure() == null ? null : describe(decision.failure());
            decision.dispatch(() -> {
                LOG.info("ourscraft game chat backend=desktop id={}", id);
                startRequest(mc, id, http.send(id, text, context), false);
            }, () -> {
                pending.remove(id);
                try {
                    if (NativeGameChat.submit(mc, text)) {
                        history.handoff(id);
                        LOG.info("ourscraft game chat backend=native handoff accepted id={}", id);
                    } else {
                        restoreRejectedDraft(id);
                        history.fail(id, t("native_target_missing").getString());
                        LOG.info("ourscraft game chat backend=native no reachable target id={}", id);
                    }
                } catch (RuntimeException error) {
                    // The original conversation can own the request now. Never re-submit it automatically.
                    history.fail(id, t("native_submit_error").getString());
                    LOG.warn("ourscraft native chat handoff failed id={} error={}", id, error.getClass().getSimpleName());
                }
            });
        }));
        return true;
    }

    void stop(Minecraft mc) {
        String target = history.latestActive().orElse(null);
        Pending choosing = target == null ? null : pending.get(target);
        if (choosing != null && choosing.routing) {
            pending.remove(target);
            history.apply(new Conversation.Receipt(target, null, Conversation.State.STOPPED, "", List.of(), null));
            return;
        }
        if (target == null && !connected()) {
            openNative(mc);
            return;
        }
        String id = UUID.randomUUID().toString();
        history.begin(id, t("stop").getString(), null, true);
        LOG.info("ourscraft game chat stop requested id={} target={}", id, target);
        startRequest(mc, id, http.stop(id, target), false);
    }

    boolean nativeAvailableRoute() { return !connected() && (connectionError != null || status != null); }

    void openNative(Minecraft mc) {
        try {
            if (!NativeGameChat.open(mc)) voiceMessage = t("native_target_missing");
        } catch (RuntimeException failure) {
            voiceMessage = t("native_submit_error");
            LOG.warn("ourscraft native chat open failed error={}", failure.getClass().getSimpleName());
        }
    }

    private void startRequest(Minecraft mc, String id, CompletableFuture<Conversation.Receipt> operation, boolean media) {
        var request = new Pending(id);
        request.media = media;
        request.inFlight = true;
        pending.put(id, request);
        long generation = worldGeneration;
        operation.whenComplete((receipt, failure) -> mc.execute(() -> {
            if (generation != worldGeneration || pending.get(id) != request) return;
            if (media && !together.accepts(mc, id)) return;
            request.inFlight = false;
            if (failure != null) {
                Throwable cause = cause(failure);
                if (media && cause instanceof GameChatHttp.HttpFailure httpError
                        && httpError.getMessage().contains("together_image_unavailable")) {
                    pending.remove(id);
                    history.fail(id, TogetherClient.label("image_unavailable").getString());
                    together.stop(mc, "image_unavailable");
                    return;
                }
                if (cause instanceof GameChatHttp.HttpFailure error && error.statusCode() >= 400 && error.statusCode() < 500) {
                    if (!media) restoreRejectedDraft(id);
                    history.fail(id, describe(failure));
                    pending.remove(id);
                    if (media) together.settled(mc, id, false);
                } else {
                    // Lost POST response is not proof of a failed send. Query this same ID;
                    // never submit a second formal chat message automatically.
                    history.transportNote(id, t("receipt_unknown", describe(failure)).getString());
                    request.nextPoll = System.nanoTime() + POLL_INTERVAL;
                }
                LOG.info("ourscraft game chat send acknowledgement id={} error={}", id, describe(failure));
                nextStatus = 0;
                return;
            }
            applyReceipt(mc, request, receipt);
        }));
    }

    private void requestPoll(Minecraft mc, Pending request) {
        request.inFlight = true;
        long generation = worldGeneration;
        http.poll(request.id).whenComplete((receipt, failure) -> mc.execute(() -> {
            if (generation != worldGeneration || pending.get(request.id) != request) return;
            if (request.media && !together.accepts(mc, request.id)) return;
            request.inFlight = false;
            if (failure == null) {
                applyReceipt(mc, request, receipt);
            } else {
                Throwable cause = cause(failure);
                if (cause instanceof GameChatHttp.HttpFailure error && error.statusCode() == 404) {
                    if (!request.media) restoreRejectedDraft(request.id);
                    history.fail(request.id, describe(failure));
                    pending.remove(request.id);
                    if (request.media) together.settled(mc, request.id, false);
                    LOG.info("ourscraft game chat lookup not found id={}", request.id);
                } else {
                    history.transportNote(request.id, describe(failure));
                    request.nextPoll = System.nanoTime() + RETRY_INTERVAL;
                    nextStatus = 0;
                }
            }
        }));
    }

    private void restoreRejectedDraft(String id) {
        history.get(id).filter(turn -> turn.cursor() == null && !turn.stop() && draft.isEmpty())
                .ifPresent(turn -> setDraft(turn.text()));
    }

    private void applyReceipt(Minecraft mc, Pending request, Conversation.Receipt receipt) {
        var before = history.get(request.id).orElseThrow();
        if (!request.id.equals(receipt.id()) || !history.apply(receipt)) {
            history.transportNote(request.id, t("receipt_mismatch").getString());
            request.nextPoll = System.nanoTime() + RETRY_INTERVAL;
            return;
        }
        if (!java.util.Objects.equals(before.cursor(), receipt.cursor()) || before.state() != receipt.state())
            LOG.info("ourscraft game chat receipt id={} cursor={} state={} replyChars={} progressSteps={}",
                    receipt.id(), receipt.cursor(), receipt.state(), receipt.reply().length(), receipt.progress().size());
        if (receipt.state().terminal()) {
            if (!request.media && receipt.state() == Conversation.State.ERROR) restoreRejectedDraft(request.id);
            pending.remove(request.id);
            if (request.media) together.settled(mc, request.id, receipt.state() == Conversation.State.COMPLETED);
            history.consumeSpeech(request.id, GameChatClientConfig.enabled())
                    .ifPresent(reply -> speechQueue.add(new SpeechJob(request.id, reply, request.media)));
        } else {
            request.nextPoll = System.nanoTime() + POLL_INTERVAL;
        }
    }

    void setSpeaking(boolean enabled) {
        try { GameChatClientConfig.setEnabled(enabled); }
        catch (RuntimeException failure) {
            LOG.warn("ourscraft game speech preference save failed", failure);
            speechMessage = t("speech.save_error", describe(failure));
        }
        if (!enabled) stopSpeech();
    }

    private void startSpeech(Minecraft mc) {
        if (!GameChatClientConfig.enabled()) { if (speechInFlight || !speechQueue.isEmpty()) stopSpeech(); return; }
        if (speechInFlight || speechQueue.isEmpty()) return;
        SpeechJob job = speechQueue.removeFirst();
        if (job.media() && !together.accepts(mc, job.id())) return;
        speechInFlight = true;
        activeSpeechId = job.id();
        speechMessage = t("speech.preparing");
        long world = worldGeneration, ticket = speechGeneration;
        float volume = mc.options.getSoundSourceVolume(SoundSource.MASTER);
        preparation = new TogetherSpeech();
        preparation.prepare(http.speech(job.text()), http::speechBank, mc,
                () -> speechCurrent(world, ticket) && (!job.media() || together.accepts(mc, job.id())))
                .whenComplete((data, failure) -> mc.execute(() -> {
                    if (!speechCurrent(world, ticket) || job.media() && !together.accepts(mc, job.id())) return;
                    preparation = null;
                    if (failure != null) { speechError(job, failure); return; }
                    if (data.plan().units().isEmpty()) {
                        speechInFlight = false;
                        activeSpeechId = null;
                        speechMessage = t("speech.no_units");
                        LOG.info("ourscraft game speech no host units id={}", job.id());
                        return;
                    }
                    speechMessage = t("speech.playing");
                    speaker.play(job.id(), data.plan(), data.wav(), volume).whenComplete((playback, audioFailure) -> mc.execute(() -> {
                        if (!speechCurrent(world, ticket)) return;
                        speechInFlight = false;
                        activeSpeechId = null;
                        if (audioFailure != null) { speechError(job, audioFailure); return; }
                        speechMessage = t(playback.audible() ? "speech.played" : "speech.not_audible");
                        LOG.info("ourscraft game speech playback result id={} hostUnits={} frames={} pcmBytes={} output={} audible={}",
                                job.id(), playback.units(), playback.frames(), playback.pcmBytes(), playback.device(), playback.audible());
                    }));
                }));
    }

    private boolean speechCurrent(long world, long ticket) {
        return world == worldGeneration && ticket == speechGeneration && GameChatClientConfig.enabled();
    }

    private void speechError(SpeechJob job, Throwable failure) {
        speechInFlight = false;
        activeSpeechId = null;
        speechMessage = t("speech.error", describe(failure));
        LOG.info("ourscraft game speech playback failed id={} error={}", job.id(), describe(failure));
    }

    private void stopSpeech() {
        if (speechInFlight || !speechQueue.isEmpty())
            LOG.info("ourscraft game speech stop requested activeId={} queued={}", activeSpeechId, speechQueue.size());
        speechQueue.clear();
        stopActiveSpeech();
    }

    private void stopActiveSpeech() {
        speechGeneration++;
        if (preparation != null) preparation.cancel();
        preparation = null;
        speechInFlight = false;
        activeSpeechId = null;
        speaker.stop();
        speechMessage = Component.empty();
    }

    Component speechMessage() { return speechMessage; }
    Component voiceMessage() { return voiceMessage; }
    boolean recording() { return recorder != null; }
    VoiceSource voiceSource() { return voiceSource; }

    void beginVoice(Minecraft mc, VoiceSource source) {
        // Native voice is handled by the original UI when the desktop connection is unavailable.
        if (nativeAvailableRoute()) { openNative(mc); return; }
        if (recorder != null) return;
        cancelVoice(false);
        long world = worldGeneration;
        long ticket = ++voiceGeneration;
        var capture = new MicrophoneRecorder(voiceWorker);
        recorder = capture;
        voiceSource = source;
        voiceMessage = t("voice.recording");
        LOG.info("ourscraft game microphone capture started");
        capture.result().whenComplete((result, failure) -> mc.execute(() -> {
            if (world != worldGeneration || ticket != voiceGeneration || recorder != capture) return;
            if (failure != null || result.reachedHostLimit()) {
                if (failure != null) {
                    recorder = null;
                    voiceSource = null;
                    voiceMessage = t("voice.error", describe(failure));
                    LOG.info("ourscraft game microphone capture failed error={}", describe(failure));
                } else voiceMessage = t("voice.host_limit");
            }
        }));
    }

    void releaseVoice(Minecraft mc, VoiceSource source) {
        if (recorder == null || source != voiceSource) return;
        var capture = recorder;
        recorder = null;
        voiceSource = null;
        capture.release();
        voiceMessage = t("voice.transcribing");
        long world = worldGeneration, ticket = voiceGeneration;
        var wav = capture.result().thenApply(result -> {
            LOG.info("ourscraft game microphone capture released wavBytes={} reachedHostLimit={}",
                    result.wav().length, result.reachedHostLimit());
            return result.wav();
        });
        transcribe(mc, world, ticket, wav, "microphone");
    }

    void importWave(Minecraft mc, Path path) {
        cancelVoice(false);
        long world = worldGeneration, ticket = ++voiceGeneration;
        voiceMessage = t("voice.transcribing");
        var wav = CompletableFuture.supplyAsync(() -> {
            try {
                if (Files.size(path) > WavCodec.MAX_WAV_BYTES)
                    throw new IllegalArgumentException("WAV exceeds the World voice endpoint's 8 MiB limit");
                byte[] bytes = Files.readAllBytes(path);
                if (bytes.length > WavCodec.MAX_WAV_BYTES)
                    throw new IllegalArgumentException("WAV exceeds the World voice endpoint's 8 MiB limit");
                LOG.info("ourscraft game WAV import read wavBytes={}", bytes.length);
                return bytes;
            } catch (java.io.IOException ex) {
                throw new CompletionException(ex);
            }
        }, voiceWorker);
        transcribe(mc, world, ticket, wav, "wav");
    }

    private void transcribe(Minecraft mc, long world, long ticket, CompletableFuture<byte[]> wav, String source) {
        var chain = wav.thenCompose(http::transcribe);
        voiceRequest = chain;
        chain.whenComplete((result, failure) -> mc.execute(() -> {
            if (world != worldGeneration || ticket != voiceGeneration) return;
            voiceRequest = null;
            if (failure != null || result.error() != null && !result.error().isBlank()) {
                String error = failure != null ? describe(failure) : result.error();
                voiceMessage = t("voice.error", error);
                LOG.info("ourscraft game transcription failed source={} error={}", source, error);
                return;
            }
            String text = result.text().trim();
            if (text.isEmpty()) {
                voiceMessage = t("voice.empty");
                return;
            }
            // The result is a draft, never a send. Preserve any text written while recognition ran.
            setDraft(draft.isBlank() ? text : draft + (Character.isWhitespace(draft.charAt(draft.length() - 1)) ? "" : " ") + text);
            voiceMessage = t("voice.review");
            LOG.info("ourscraft game transcription ready source={} transcriptChars={} draftRequiresConfirmation=true", source, text.length());
        }));
    }

    void selectSingleWave() { voiceMessage = t("voice.single_file"); }

    void cancelVoice(boolean show) {
        boolean active = recorder != null || voiceRequest != null;
        voiceGeneration++;
        if (recorder != null) recorder.cancel();
        recorder = null;
        voiceSource = null;
        if (voiceRequest != null) voiceRequest.cancel(true);
        voiceRequest = null;
        if (active && show) voiceMessage = t("voice.cancelled");
        else if (active || !show) voiceMessage = t("voice.hint");
        if (active) LOG.info("ourscraft game voice input cancelled");
    }

    private static Throwable cause(Throwable failure) {
        while (failure instanceof CompletionException && failure.getCause() != null) failure = failure.getCause();
        return failure;
    }

    static String describe(Throwable failure) {
        Throwable cause = cause(failure);
        String message = cause.getMessage();
        return message == null || message.isBlank() ? cause.getClass().getSimpleName() : message;
    }
}
