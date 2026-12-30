package longlong.worksite;

import java.util.EnumMap;
import java.util.List;
import java.util.Optional;
import longlong.worksite.WorkshopFeatures.Choice;
import longlong.worksite.WorkshopFeatures.Feature;
import longlong.worksite.WorkshopFeatures.Layer;
import longlong.worksite.WorkshopFeatures.Profile;

/** A versioned clipboard code. Neither the world layer nor arbitrary config fields belong in this format. */
public final class JournalSettingsPreferences {
    private static final String PREFIX = "ourscraft:prefs:1:";
    private static final List<Feature> FIELDS = List.of(Feature.RECIPES, Feature.INVENTORY,
            Feature.LEARNING, Feature.MACHINES, Feature.COOPERATION);

    private JournalSettingsPreferences() {}

    /** Personal display choices have a different prefix and can be transferred at the title screen. */
    public record Display(boolean compact, boolean tips) {
        public static final Display DEFAULTS = new Display(false, true);

        public String code() {
            return "ourscraft:ui:1:" + (compact ? "COMPACT" : "AUTO") + (tips ? ":TIPS" : ":QUIET");
        }

        public static Optional<Display> decode(String code) {
            if (code == null || code.length() > 32) return Optional.empty();
            return switch (code) {
                case "ourscraft:ui:1:AUTO:TIPS" -> Optional.of(DEFAULTS);
                case "ourscraft:ui:1:AUTO:QUIET" -> Optional.of(new Display(false, false));
                case "ourscraft:ui:1:COMPACT:TIPS" -> Optional.of(new Display(true, true));
                case "ourscraft:ui:1:COMPACT:QUIET" -> Optional.of(new Display(true, false));
                default -> Optional.empty();
            };
        }
    }

    public static String encode(JournalSettings.Snapshot snapshot) {
        if (snapshot.source() != JournalSettings.Source.INSTANCE || !snapshot.config().complete())
            throw new IllegalArgumentException("Instance defaults required");
        var base = snapshot.config();
        var code = new StringBuilder(PREFIX).append(base.profile().name());
        for (Feature feature : FIELDS) code.append(':').append(base.choices().get(feature).name());
        return code.toString();
    }

    /** Import is a draft, not a save. Do not echo or log unrelated clipboard contents. */
    public static Optional<Layer> decode(String code) {
        if (code == null || code.length() > 80 || !code.startsWith(PREFIX)) return Optional.empty();
        var values = code.substring(PREFIX.length()).split(":", -1);
        if (values.length != FIELDS.size() + 1) return Optional.empty();
        try {
            var choices = new EnumMap<Feature, Choice>(Feature.class);
            for (int i = 0; i < FIELDS.size(); i++) choices.put(FIELDS.get(i), Choice.valueOf(values[i + 1]));
            return Optional.of(new Layer(Profile.valueOf(values[0]), choices));
        } catch (IllegalArgumentException invalid) {
            return Optional.empty();
        }
    }
}
