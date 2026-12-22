package longlong.worksite.client;

import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;

/** A separate client-only preference; existing server config and desktop-pet settings stay unchanged. */
public final class GameChatClientConfig {
    private static final ModConfigSpec SPEC;
    private static final ModConfigSpec.BooleanValue SPEAK;
    private static boolean pendingDefault = true;
    static {
        var builder = new ModConfigSpec.Builder();
        SPEAK = builder.comment("Play the formal reply to each message sent from the game, using the Coopanion voice bank.")
                .translation("craftai.gamechat.configuration.speakReplies").define("speakReplies", true);
        SPEC = builder.build();
    }

    private GameChatClientConfig() {}

    public static void register(ModContainer container) {
        container.registerConfig(ModConfig.Type.CLIENT, SPEC, "craftai-client-chat.toml");
    }

    public static boolean enabled() { return SPEC.isLoaded() ? SPEAK.get() : pendingDefault; }

    public static void setEnabled(boolean value) {
        pendingDefault = value;
        if (SPEC.isLoaded()) {
            SPEAK.set(value);
            SPEAK.save();
        }
    }
}
