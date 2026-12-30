package longlong.worksite.client;

import longlong.gamechat.TogetherSession.Limits;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;

/** Local preferences, never per-world permissions or active sharing state. */
public final class GameChatClientConfig {
    private static final String KEY = "craftai.journal.media05.";
    private static final ModConfigSpec SPEC;
    private static final ModConfigSpec.BooleanValue SPEAK;
    private static final ModConfigSpec.ConfigValue<String> MICROPHONE;
    private static final ModConfigSpec.IntValue INTERVAL, VIEWS, MINUTES, VOICES, ATTEMPTS;
    private static boolean pendingDefault = true;
    static {
        var builder = new ModConfigSpec.Builder();
        SPEAK = builder.comment("Play the formal reply to each message sent from the game, using the Coopanion voice bank.")
                .translation("craftai.gamechat.configuration.speakReplies").define("speakReplies", true);
        MICROPHONE = builder.comment("Preferred hands-free input name on this client. Empty: pick each time. Never grants access.")
                .translation(KEY + "microphone").define("preferredMicrophone", "");
        var defaults = Limits.DEFAULT;
        INTERVAL = builder.comment("Minimum seconds between samples during continuous sharing.")
                .translation(KEY + "interval").defineInRange("viewIntervalSeconds", defaults.intervalSeconds(),
                        Limits.MIN_INTERVAL, Limits.MAX_INTERVAL);
        VIEWS = builder.comment("Maximum shared views per session, including the preview.")
                .translation(KEY + "views").defineInRange("maxViews", defaults.views(), 1, Limits.MAX_VIEWS);
        MINUTES = builder.comment("Lifetime of one sharing session in minutes. The original expiry margin still applies.")
                .translation(KEY + "minutes").defineInRange("sessionMinutes", defaults.minutes(), 1, Limits.MAX_MINUTES);
        VOICES = builder.comment("Maximum hands-free messages sent per session.")
                .translation(KEY + "voices").defineInRange("maxVoiceMessages", defaults.voices(), 1, Limits.MAX_VOICES);
        ATTEMPTS = builder.comment("Maximum recognition attempts per session, including blank or repeated clips.")
                .translation(KEY + "attempts").defineInRange("maxVoiceAttempts", defaults.attempts(), 1, Limits.MAX_ATTEMPTS);
        SPEC = builder.build();
    }

    private GameChatClientConfig() {}

    public static void register(ModContainer container) {
        container.registerConfig(ModConfig.Type.CLIENT, SPEC, "craftai-client-chat.toml");
    }

    public static boolean enabled() { return SPEC.isLoaded() ? SPEAK.get() : pendingDefault; }

    public static void setEnabled(boolean value) {
        if (SPEC.isLoaded()) {
            SPEAK.set(value);
            SPEAK.save();
        }
        pendingDefault = value;
    }

    static JournalMediaPreferences preferences() {
        if (!SPEC.isLoaded()) return new JournalMediaPreferences(pendingDefault, "", Limits.DEFAULT);
        return new JournalMediaPreferences(SPEAK.get(), MICROPHONE.get(),
                new Limits(INTERVAL.get(), VIEWS.get(), MINUTES.get(), VOICES.get(), ATTEMPTS.get()));
    }

    static void save(JournalMediaPreferences settings) {
        if (!SPEC.isLoaded()) throw new IllegalStateException("Client chat config is not loaded");
        var previous = preferences();
        try {
            apply(settings);
            SPEAK.save(); // All values belong to this same client spec.
            pendingDefault = settings.speakReplies();
        } catch (RuntimeException failure) {
            apply(previous);
            throw failure;
        }
    }

    private static void apply(JournalMediaPreferences settings) {
        var limits = settings.limits();
        SPEAK.set(settings.speakReplies());
        MICROPHONE.set(settings.microphone());
        INTERVAL.set(limits.intervalSeconds());
        VIEWS.set(limits.views());
        MINUTES.set(limits.minutes());
        VOICES.set(limits.voices());
        ATTEMPTS.set(limits.attempts());
    }
}
