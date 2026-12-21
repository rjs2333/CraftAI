package longlong.worksite;

import java.util.EnumMap;
import java.util.Locale;
import longlong.worksite.WorkshopFeatures.Choice;
import longlong.worksite.WorkshopFeatures.Feature;
import longlong.worksite.WorkshopFeatures.Profile;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.TranslatableEnum;

/** The default keeps existing authorized worlds working; no settings can override the existing owner policy. */
final class WorkshopConfig {
    static final String MOD_ID = "longlong_worksite_observer";
    static final String KEY = MOD_ID + ".configuration.";
    private static final EnumMap<Feature, ModConfigSpec.EnumValue<FeatureChoice>> FEATURES = new EnumMap<>(Feature.class);
    private static final ModConfigSpec.EnumValue<DutyProfile> PROFILE;
    private static final ModConfigSpec SPEC;
    static {
        var builder = new ModConfigSpec.Builder();
        PROFILE = builder.comment("BASIC: recipe and inventory checks only. COMPANION: includes the existing owner-authorized features.")
                .translation(KEY + "profile").defineEnum("profile", DutyProfile.COMPANION);
        define(builder, Feature.RECIPES, "Current recipe lookup from the game and workshop Lua.");
        define(builder, Feature.INVENTORY, "Player's own-bag command and authorized companion bag lookup.");
        define(builder, Feature.LEARNING, "Trial reviews and historical stock and bag records. Off does not delete records.");
        define(builder, Feature.MACHINES, "Owner-authorized station, power, side, route and layout observations.");
        define(builder, Feature.COOPERATION, "Owner-authorized delivery, companion role and cooperation tools.");
        SPEC = builder.build();
    }

    private WorkshopConfig() {}

    private static void define(ModConfigSpec.Builder builder, Feature feature, String hint) {
        var key = feature.name().toLowerCase(Locale.ROOT);
        FEATURES.put(feature, builder.comment(hint, "PRESET: inherit the selected profile. ON/OFF overrides the profile.")
                .translation(KEY + key).defineEnum(key, FeatureChoice.PRESET));
    }

    static void register(ModContainer container) {
        container.registerConfig(ModConfig.Type.SERVER, SPEC, "craftai-server.toml");
    }

    static boolean enabled(Feature feature) {
        return SPEC.isLoaded() && WorkshopFeatures.enabled(PROFILE.get().profile, feature, FEATURES.get(feature).get().choice);
    }

    static Component profileLabel() {
        return SPEC.isLoaded() ? PROFILE.get().getTranslatedName() : Component.literal("-");
    }

    private enum DutyProfile implements TranslatableEnum {
        BASIC(Profile.BASIC), COMPANION(Profile.COMPANION);
        private final Profile profile;
        DutyProfile(Profile profile) { this.profile = profile; }
        @Override public Component getTranslatedName() { return Component.translatable(KEY + "profile." + name()); }
    }

    private enum FeatureChoice implements TranslatableEnum {
        PRESET(Choice.PRESET), ON(Choice.ON), OFF(Choice.OFF);
        private final Choice choice;
        FeatureChoice(Choice choice) { this.choice = choice; }
        @Override public Component getTranslatedName() { return Component.translatable(KEY + "choice." + name()); }
    }
}
