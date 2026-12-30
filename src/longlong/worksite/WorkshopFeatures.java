package longlong.worksite;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/** Presets affect availability only; this policy never grants access to a world, companion or machine. */
public final class WorkshopFeatures {
    public enum Profile { BASIC, COMPANION }
    public enum Choice { PRESET, ON, OFF }
    public enum Feature { RECIPES, INVENTORY, LEARNING, MACHINES, COOPERATION }

    private WorkshopFeatures() {}

    /**
     * A complete layer is the loaded NeoForge configuration. In a world layer a missing field
     * inherits the corresponding setting, whereas an explicit PRESET follows the resolved profile
     * even when the configuration below it has an explicit ON or OFF.
     */
    public record Layer(Profile profile, Map<Feature, Choice> choices) {
        public static final Layer INHERIT = new Layer(null, Map.of());

        public Layer {
            choices = Map.copyOf(choices);
        }

        public static Layer defaults() {
            var values = new EnumMap<Feature, Choice>(Feature.class);
            for (Feature feature : Feature.values()) values.put(feature, Choice.PRESET);
            return new Layer(Profile.COMPANION, values);
        }

        public Layer withProfile(Profile next) {
            return new Layer(next, choices);
        }

        public Layer withChoice(Feature feature, Choice next) {
            var values = new EnumMap<Feature, Choice>(Feature.class);
            values.putAll(choices);
            if (next == null) values.remove(feature);
            else values.put(feature, next);
            return new Layer(profile, values);
        }

        public boolean complete() {
            return profile != null && choices.size() == Feature.values().length;
        }

        public Profile profileOr(Profile base) {
            return Objects.requireNonNullElse(profile, base);
        }

        public boolean enabled(Feature feature, Profile baseProfile, Choice baseChoice) {
            return WorkshopFeatures.enabled(profileOr(baseProfile), feature, choices.getOrDefault(feature, baseChoice));
        }

        public boolean enabled(Feature feature, Layer base) {
            return enabled(feature, base.profile, base.choices.get(feature));
        }
    }

    public static boolean enabled(Profile profile, Feature feature, Choice choice) {
        return switch (choice) {
            case ON -> true;
            case OFF -> false;
            case PRESET -> profile == Profile.COMPANION
                    || feature == Feature.RECIPES || feature == Feature.INVENTORY;
        };
    }
}
