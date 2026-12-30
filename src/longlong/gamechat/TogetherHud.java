package longlong.gamechat;

/** The recorder can be idle both during a pause and after the last permitted clip.
 * Only the remaining grant tells the player whether listening can resume. */
public record TogetherHud(String state, boolean voiceEnabled, int retrySeconds) {
    public static TogetherHud describe(TogetherSession grant, long now, boolean busy,
                                       boolean capturing, boolean speaking) {
        var limit = grant.voiceLimit();
        boolean voice = limit == TogetherSession.VoiceLimit.NONE;
        int retry = voice ? grant.retrySeconds(now) : 0;
        String state;
        if (grant.stage() == TogetherSession.Stage.TRANSCRIBING)
            state = voice ? "transcribing" : "last_transcription";
        else if (grant.stage() == TogetherSession.Stage.WAITING)
            state = voice ? "waiting_resume" : "waiting";
        else if (limit == TogetherSession.VoiceLimit.NO_SPEECH) state = "noise_limit";
        else if (limit == TogetherSession.VoiceLimit.ATTEMPTS) state = "attempt_limit";
        else if (retry > 0) state = "voice_backoff";
        else if (voice && (busy || !grant.listen(now))) state = "muted";
        else if (voice) state = !capturing ? "opening" : speaking ? "speaking" : "listening";
        else if (busy) state = "finishing";
        else state = grant.views() > 0 ? "watching" : "complete";
        return new TogetherHud(state, voice, retry);
    }
}
