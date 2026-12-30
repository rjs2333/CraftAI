package longlong.worksite.client;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import javax.sound.sampled.Mixer;
import longlong.gamechat.TogetherHud;
import longlong.gamechat.TogetherSession;
import longlong.gamechat.TogetherSession.Limits;
import longlong.worksite.DesktopScopeApi;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;

import static longlong.worksite.client.GameChatRuntime.t;

/** Client-thread owner of opt-in sharing. Every asynchronous callback belongs
 * to one Play instance, never to a username or a later reopened world. */
final class TogetherClient {
    private static final class Play {
        final ClientLevel level;
        final LocalPlayer player;
        final TogetherView.Region region;
        final boolean pixels;
        final Mixer.Info input;
        final Limits limits;
        final long started = now();
        TogetherView preview;
        TogetherSession grant;
        String scope, session, message;
        long nextLocal, nextPulse, sentAt, hudAt = started;
        boolean checking, pulsing, verified, hudVisible;
        MicrophoneRecorder mic;

        Play(Minecraft mc, TogetherView preview, Mixer.Info input, Limits limits) {
            level = mc.level;
            player = mc.player;
            region = preview == null ? null : preview.region();
            pixels = preview != null && preview.frame() != null;
            this.preview = preview;
            this.input = input;
            this.limits = limits;
        }

        void silence() {
            if (mic != null) mic.cancel();
            mic = null;
        }
    }

    private final GameChatRuntime runtime;
    private final GameChatHttp http;
    private final Executor worker;
    private Play current;
    private Component notice = Component.empty();

    TogetherClient(GameChatRuntime runtime, GameChatHttp http, Executor worker) {
        this.runtime = runtime;
        this.http = http;
        this.worker = worker;
    }

    static long now() { return System.nanoTime() / 1_000_000; }
    static Component label(String key, Object... args) { return t("together." + key, args); }
    Component notice() { return notice; }
    CompletableFuture<List<Mixer.Info>> inputs() {
        return CompletableFuture.supplyAsync(MicrophoneRecorder::inputs, worker);
    }

    static boolean local(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        return server != null && !server.isPublished() && mc.level != null && mc.player != null
                && mc.player.isAlive() && !mc.player.isSpectator() && mc.isWindowActive()
                && !mc.isPaused() && mc.getOverlay() == null;
    }

    static CompletableFuture<String> scope(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return CompletableFuture.completedFuture(null);
        UUID owner = mc.player.getUUID();
        return server.submit(() -> DesktopScopeApi.togetherScope(server, owner));
    }

    void start(Minecraft mc, TogetherView view, String previewScope, boolean continuous, Mixer.Info input, Limits limits) {
        if (view == null && input == null) return;
        var play = new Play(mc, view, input, limits);
        current = play;
        notice = Component.empty();
        if (!valid(mc, play)) return;
        scope(mc).whenComplete((pair, failure) -> mc.execute(() -> {
            if (!valid(mc, play)) return;
            if (failure != null || pair == null || view != null && !pair.equals(previewScope)) {
                stop(mc, "unpaired");
                return;
            }
            play.scope = pair;
            String region = play.region == null ? null : play.region.key();
            http.openTogether(pair, region, continuous, input != null, play.pixels).whenComplete((id, error) -> mc.execute(() -> {
                if (!valid(mc, play)) {
                    if (id != null) http.closeTogether(id);
                    return;
                }
                if (error != null) {
                    String reason = GameChatRuntime.describe(error);
                    stop(mc, reason.contains("together_image_unavailable") ? "image_unavailable" :
                            reason.contains("together_asr_unavailable") ? "asr" : "unpaired");
                    return;
                }
                play.session = id;
                play.grant = new TogetherSession(view != null, continuous, input != null, now(), play.limits);
                play.nextPulse = now() + 1000;
                checkLocal(mc, play);
            }));
        }));
    }

    private boolean valid(Minecraft mc, Play play) {
        if (current != play) return false;
        if (!local(mc) || mc.level != play.level || mc.player != play.player || mc.screen != null
                || mc.options.hideGui || mc.getDebugOverlay().showDebugScreen() || now() - play.hudAt >= 1500
                || play.region != null && (play.grant == null || play.grant.views() > 0) && !TogetherView.firstPerson(mc)) {
            stop(mc, "interrupted");
            return false;
        }
        if (play.grant == null ? now() - play.started > 6000 : !play.grant.live(now())) {
            stop(mc, "expired");
            return false;
        }
        return true;
    }

    boolean accepts(Minecraft mc, String id) {
        return current != null && id.equals(current.message) && valid(mc, current);
    }

    void stop(Minecraft mc, String reason) {
        Play play = current;
        if (play == null) return;
        current = null;
        if (play.grant != null) play.grant.close();
        play.silence();
        play.preview = null;
        runtime.retireTogether(play.message);
        if (play.session != null) http.closeTogether(play.session);
        notice = sessionNotice(play, reason);
        if (mc.player != null) mc.gui.setOverlayMessage(notice, false);
    }

    private void verify(Minecraft mc, Play play, Runnable then) {
        scope(mc).whenComplete((pair, failure) -> mc.execute(() -> {
            if (!valid(mc, play)) return;
            if (failure != null || !play.scope.equals(pair)) {
                stop(mc, "unpaired");
                return;
            }
            play.grant.checkedLocal(now());
            then.run();
        }));
    }

    private void checkLocal(Minecraft mc, Play play) {
        play.checking = true;
        verify(mc, play, () -> {
            play.checking = false;
            play.verified = true;
            play.nextLocal = now() + 250;
        });
    }

    void tick(Minecraft mc) {
        Play play = current;
        if (play == null || !valid(mc, play) || play.grant == null) return;
        long time = now();
        TogetherSession grant = play.grant;
        if (!play.checking && time >= play.nextLocal) checkLocal(mc, play);
        if (!play.pulsing && time >= play.nextPulse) {
            play.pulsing = true;
            http.pulseTogether(play.session).whenComplete((ready, error) -> mc.execute(() -> {
                if (!valid(mc, play)) return;
                if (error != null || !Boolean.TRUE.equals(ready)) {
                    stop(mc, error != null && GameChatRuntime.describe(error).contains("together_image_unavailable")
                            ? "image_unavailable" : "unpaired");
                    return;
                }
                grant.checkedWorld(now());
                play.pulsing = false;
                play.nextPulse = now() + 1000;
            }));
        }
        if (!play.verified || !play.hudVisible) return;
        if (grant.stage() == TogetherSession.Stage.WAITING && time - play.sentAt >= 90_000) {
            stop(mc, "outcome_unknown");
            return;
        }
        if (runtime.mediaBusy()) {
            play.silence();
            grant.suppressEcho(time);
            return;
        }
        if (grant.spent()) { stop(mc, voiceLimitKey(grant)); return; }

        if (grant.inspect(time) && (play.mic == null || !play.mic.speaking())) return;
        if (play.mic == null && grant.listen(time)) listen(mc, play);
    }

    /** A slice and its optional RGB crop always come from the same rendered
     * world frame. The initial post reuses the actual preview, not a retake. */
    void worldFrame(Minecraft mc) {
        Play play = current;
        if (play == null || !play.verified || !play.hudVisible || !play.grant.inspect(now())
                || runtime.mediaBusy() || play.mic != null && play.mic.speaking() || !valid(mc, play)) return;
        TogetherView view = play.preview;
        play.preview = null;
        if (view == null) {
            try { view = TogetherView.sample(mc, play.region, play.pixels); }
            catch (RuntimeException failure) { stop(mc, "render_error"); return; }
        }
        List<String> cells = view.states();
        int seq = play.grant.offerView(cells, view.frame(), now());
        if (seq == 0) return;
        play.silence();
        Component summary = label(play.pixels ? "sent_image" : "sent_view", label("region." + play.region.key()), cells.get(4));
        if (!play.pixels) {
            commit(mc, play, seq, summary, cells, null);
            return;
        }
        play.sentAt = now();
        var image = view.frame();
        CompletableFuture.supplyAsync(() -> {
            try { return image.png(); }
            catch (java.io.IOException failure) { throw new CompletionException(failure); }
        }, worker).whenComplete((png, failure) -> mc.execute(() -> {
            if (!valid(mc, play)) return;
            if (failure != null) { stop(mc, "render_error"); return; }
            commit(mc, play, seq, summary, cells, png);
        }));
    }

    private void listen(Minecraft mc, Play play) {
        var grant = play.grant;
        var mic = new MicrophoneRecorder(worker, play.input, () -> grant.live(now()));
        play.mic = mic;
        mic.result().whenComplete((segment, failure) -> mc.execute(() -> {
            if (!valid(mc, play) || play.mic != mic) return;
            play.mic = null;
            if (failure != null) { stop(mc, "device_error"); return; }
            if (segment.reachedHostLimit()) { stop(mc, "too_long"); return; }
            if (runtime.mediaBusy()) { grant.suppressEcho(now()); return; }
            int seq = grant.beginVoice(now());
            if (seq == 0) return;
            verify(mc, play, () -> http.recognizeTogether(play.session, seq, segment.wav())
                    .whenComplete((draft, error) -> mc.execute(() -> {
                        if (!valid(mc, play)) return;
                        if (error != null || draft.error() != null) { stop(mc, "asr"); return; }
                        if (grant.recognized(seq, !draft.text().isBlank(), now())) {
                            commit(mc, play, seq, label("sent_voice", draft.text()), null, null);
                        } else if (grant.voiceLimit() != TogetherSession.VoiceLimit.NONE && grant.views() > 0)
                            mc.gui.setOverlayMessage(sessionNotice(play, voiceLimitKey(grant)), false);
                    })));
        }));
    }

    private void commit(Minecraft mc, Play play, int seq, Component text, List<String> cells, byte[] png) {
        play.sentAt = now();
        verify(mc, play, () -> {
            if (runtime.mediaBusy()) { stop(mc, "interrupted"); return; }
            play.message = UUID.randomUUID().toString();
            runtime.submitTogether(mc, play.message, text.getString(),
                    http.sendTogether(play.session, seq, play.message, cells, png));
        });
    }

    void settled(Minecraft mc, String id, boolean completed) {
        if (!accepts(mc, id)) return;
        if (!completed) { stop(mc, "failed"); return; }
        current.grant.settled(now());
        if (GameChatClientConfig.enabled()) current.grant.suppressEcho(now());
    }

    private static String voiceLimitKey(TogetherSession grant) {
        return switch (grant.voiceLimit()) {
            case NO_SPEECH -> "noise_limit";
            case ATTEMPTS -> "attempt_limit";
            default -> "complete";
        };
    }

    private static Component sessionNotice(Play play, String key) {
        return key.equals("attempt_limit") ? JournalMediaScreen.text("attempt_limit", play.limits.attempts()) : label(key);
    }

    void draw(Minecraft mc, GuiGraphics g) {
        Play play = current;
        if (play == null || !valid(mc, play)) return;
        play.hudAt = now();
        play.hudVisible = true;
        TogetherSession grant = play.grant;
        var hud = play.verified ? TogetherHud.describe(grant, play.hudAt, runtime.mediaBusy(),
                play.mic != null && play.mic.capturing(), play.mic != null && play.mic.speaking())
                : new TogetherHud("checking", play.input != null, 0);
        var line = Component.empty();
        if (play.region != null && (grant == null || grant.views() > 0))
            line.append(label(play.pixels ? "image_count" : "view_count", label("region." + play.region.key()),
                    grant == null ? "–" : grant.views())).append("   ");
        line.append(hud.voiceEnabled() ? label("mic_budget",
                grant == null ? "–" : grant.voices(), grant == null ? "–" : grant.attempts()) : label("voice_off"));
        Component stop = label("stop_key", GameChatClient.stopKeyLabel());
        Component status = hud.state().equals("voice_backoff") ? label(hud.state(), hud.retrySeconds()) : sessionNotice(play, hud.state());
        int seconds = grant == null ? 0 : grant.remainingSeconds(play.hudAt);
        String timer = grant == null ? "" : seconds / 60 + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60;
        int timerWidth = mc.font.width(timer), stopWidth = mc.font.width(stop);
        int lineWidth = mc.font.width(line), statusWidth = mc.font.width(status);
        // A long key binding or the English two-mode budget gets a separate controls row.
        int width = Math.max(lineWidth + stopWidth, statusWidth + timerWidth) + 10;
        boolean wrap = width + 25 > g.guiWidth();
        if (wrap) width = Math.max(Math.max(lineWidth, statusWidth), stopWidth + timerWidth + 10);
        int bottom = wrap ? 43 : 32;
        g.fill(5, 5, 20 + width, bottom, 0xDE10202A);
        g.fill(5, 5, 7, bottom, play.mic == null ? 0xFF8CD7FF : 0xFFFF976D);
        g.drawString(mc.font, line, 12, 9, 0xF1F7FA);
        g.drawString(mc.font, status, 12, 20, play.mic == null ? 0xA8D9EB : 0xFFFFBD91);
        g.drawString(mc.font, stop, wrap ? 12 : 12 + width - stopWidth, wrap ? 31 : 9, 0xFFE09A);
        g.drawString(mc.font, timer, 12 + width - timerWidth, wrap ? 31 : 20, 0xFFE09A);
        if (play.region != null && grant != null && grant.views() > 0) {
            int cx = Math.round((1 + play.region.x) * g.guiWidth() / 2f), cy = g.guiHeight() / 2;
            int dx = Math.round(g.guiWidth() * (play.pixels ? .15f : .05f));
            int dy = Math.round(g.guiHeight() * (play.pixels ? .16f : .08f));
            for (int i = -1; i <= 1; i += 2) for (int j = -1; j <= 1; j += 2) {
                int x = cx + i * dx, y = cy + j * dy;
                g.fill(x - 2, y, x + 3, y + 1, 0xBD9ADFEF);
                g.fill(x, y - 2, x + 1, y + 3, 0xBD9ADFEF);
            }
        }
    }
}
