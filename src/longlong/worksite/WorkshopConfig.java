package longlong.worksite;

import java.util.EnumMap;
import java.util.Locale;
import longlong.worksite.WorkshopFeatures.Choice;
import longlong.worksite.WorkshopFeatures.Feature;
import longlong.worksite.WorkshopFeatures.Layer;
import longlong.worksite.WorkshopFeatures.Profile;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.config.ModConfigs;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.TranslatableEnum;

/** The default keeps existing authorized worlds working; no settings can override the existing owner policy. */
final class WorkshopConfig {
    static final String MOD_ID = "longlong_worksite_observer";
    static final String KEY = MOD_ID + ".configuration.";
    private static final String FILE = "craftai-server.toml";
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
        container.registerConfig(ModConfig.Type.SERVER, SPEC, FILE);
        if (FMLEnvironment.dist == Dist.CLIENT) JournalSettingsDisplay.register(container);
        NeoForge.EVENT_BUS.addListener(JournalSettings::login);
        NeoForge.EVENT_BUS.addListener(JournalSettings::logout);
        NeoForge.EVENT_BUS.addListener(JournalSettings::stopping);
    }

    static boolean enabled(Feature feature) {
        return SPEC.isLoaded() && JournalSettings.activeLayer().enabled(feature,
                PROFILE.get().profile, FEATURES.get(feature).get().choice);
    }

    static Component profileLabel() {
        if (!SPEC.isLoaded()) return Component.literal("-");
        return Component.translatable(KEY + "profile." + JournalSettings.activeLayer().profileOr(PROFILE.get().profile).name());
    }

    /** Compare the file actually opened by FML, not a file that might have appeared since login. */
    static JournalSettings.Source source(MinecraftServer server) {
        if (!SPEC.isLoaded()) return null;
        var config = ModConfigs.getFileMap().get(FILE);
        if (config == null || config.getSpec() != SPEC || config.getLoadedConfig() == null) return null;
        var loaded = config.getFullPath().toAbsolutePath().normalize();
        var instance = FMLPaths.CONFIGDIR.get().resolve(FILE).toAbsolutePath().normalize();
        var world = server.getWorldPath(LevelResource.ROOT).resolve("serverconfig").resolve(FILE)
                .toAbsolutePath().normalize();
        return JournalSettings.source(loaded, instance, world);
    }

    static Layer current() {
        var choices = new EnumMap<Feature, Choice>(Feature.class);
        FEATURES.forEach((feature, value) -> choices.put(feature, value.get().choice));
        return new Layer(PROFILE.get().profile, choices);
    }

    static void save(Layer before, Layer next) {
        if (!next.complete()) throw new IllegalArgumentException("Incomplete workshop settings");
        if (next.equals(before)) return;
        try {
            assign(next);
            SPEC.save();
        } catch (RuntimeException failed) {
            assign(before);
            throw failed;
        }
    }

    private static void assign(Layer values) {
        if (PROFILE.get().profile != values.profile()) PROFILE.set(DutyProfile.valueOf(values.profile().name()));
        FEATURES.forEach((feature, value) -> {
            Choice next = values.choices().get(feature);
            if (value.get().choice != next) value.set(FeatureChoice.valueOf(next.name()));
        });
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
