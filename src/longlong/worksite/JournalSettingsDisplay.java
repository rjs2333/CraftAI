package longlong.worksite;

import longlong.worksite.JournalSettingsPreferences.Display;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;

/** These controls affect the settings screen only. They do not require an open world. */
public final class JournalSettingsDisplay {
    private static final ModConfigSpec SPEC;
    private static final ModConfigSpec.BooleanValue COMPACT, TIPS;
    static {
        var builder = new ModConfigSpec.Builder();
        COMPACT = builder.translation("craftai.journal.settings.compact")
                .define("compact", Display.DEFAULTS.compact());
        TIPS = builder.translation("craftai.journal.settings.tips")
                .define("tips", Display.DEFAULTS.tips());
        SPEC = builder.build();
    }

    private JournalSettingsDisplay() {}

    static void register(ModContainer container) {
        container.registerConfig(ModConfig.Type.CLIENT, SPEC, "craftai-client-journal.toml");
    }

    public static Display read() {
        return SPEC.isLoaded() ? new Display(COMPACT.get(), TIPS.get()) : null;
    }

    public static boolean save(Display expected, Display next) {
        if (!expected.equals(read())) return false;
        try {
            COMPACT.set(next.compact());
            TIPS.set(next.tips());
            SPEC.save();
            return true;
        } catch (RuntimeException failed) {
            COMPACT.set(expected.compact());
            TIPS.set(expected.tips());
            throw failed;
        }
    }
}
