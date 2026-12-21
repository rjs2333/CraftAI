package longlong.worksite;

/** Presets affect availability only; this policy never grants access to a world, companion or machine. */
public final class WorkshopFeatures {
    public enum Profile { BASIC, COMPANION }
    public enum Choice { PRESET, ON, OFF }
    public enum Feature { RECIPES, INVENTORY, LEARNING, MACHINES, COOPERATION }

    private WorkshopFeatures() {}

    public static boolean enabled(Profile profile, Feature feature, Choice choice) {
        return switch (choice) {
            case ON -> true;
            case OFF -> false;
            case PRESET -> profile == Profile.COMPANION
                    || feature == Feature.RECIPES || feature == Feature.INVENTORY;
        };
    }
}
