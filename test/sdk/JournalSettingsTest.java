package longlong.worksite;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import longlong.worksite.JournalSettings.Snapshot;
import longlong.worksite.JournalSettings.Source;
import longlong.worksite.WorkshopFeatures.Choice;
import longlong.worksite.WorkshopFeatures.Feature;
import longlong.worksite.WorkshopFeatures.Layer;
import longlong.worksite.WorkshopFeatures.Profile;
import net.minecraft.nbt.CompoundTag;

public final class JournalSettingsTest {
    public static void main(String[] args) {
        switches();
        selection();
        storage();
        preferences();
        System.out.println("PASS journal settings layers, source selection, owner storage and portable preferences");
    }

    private static void switches() {
        assert Layer.defaults().complete();
        assert !Layer.INHERIT.complete();
        for (Profile profile : Profile.values()) {
            for (Feature feature : Feature.values()) {
                for (Choice choice : Choice.values()) {
                    var config = Layer.defaults().withProfile(profile).withChoice(feature, choice);
                    assert Layer.INHERIT.enabled(feature, config) == WorkshopFeatures.enabled(profile, feature, choice);
                    for (Profile local : Profile.values()) {
                        var world = Layer.INHERIT.withProfile(local);
                        assert world.enabled(feature, config) == WorkshopFeatures.enabled(local, feature, choice);
                        for (Choice override : Choice.values()) {
                            var changed = world.withChoice(feature, override);
                            assert changed.enabled(feature, config) == WorkshopFeatures.enabled(local, feature, override);
                            assert changed.withChoice(feature, null).equals(world);
                        }
                    }
                }
            }
        }
        // A world may deliberately opt back into its preset even if the shared file forced ON.
        var config = Layer.defaults().withChoice(Feature.MACHINES, Choice.ON);
        var world = Layer.INHERIT.withProfile(Profile.BASIC);
        assert world.enabled(Feature.MACHINES, config);
        assert !world.withChoice(Feature.MACHINES, Choice.PRESET).enabled(Feature.MACHINES, config);
        assert !world.enabled(Feature.LEARNING, config);
        assert world.enabled(Feature.INVENTORY, config);
        assert config.equals(Layer.defaults().withChoice(Feature.MACHINES, Choice.ON));
    }

    private static void selection() {
        var shared = Path.of("config", "craftai-server.toml");
        var legacy = Path.of("world", "serverconfig", "craftai-server.toml");
        assert JournalSettings.source(shared, shared, legacy) == Source.INSTANCE;
        assert JournalSettings.source(legacy, shared, legacy) == Source.WORLD_FILE;
        assert JournalSettings.source(Path.of("different", "craftai-server.toml"), shared, legacy) == null;
    }

    private static void storage() {
        var alice = new UUID(1, 2);
        var bob = new UUID(3, 4);
        var data = JournalSettingsData.load(new CompoundTag(), null);
        assert data.forOwner(alice).equals(Layer.INHERIT);
        data.replace(alice, Layer.INHERIT);
        assert !data.isDirty();
        var a = Layer.INHERIT.withProfile(Profile.BASIC).withChoice(Feature.RECIPES, Choice.OFF);
        var b = Layer.INHERIT.withChoice(Feature.INVENTORY, Choice.PRESET);
        data.replace(alice, a);
        data.replace(bob, b);
        assert data.isDirty();
        var stored = data.save(new CompoundTag(), null);
        var read = JournalSettingsData.load(stored, null);
        assert !read.isDirty();
        assert read.forOwner(alice).equals(a);
        assert read.forOwner(bob).equals(b);
        read.replace(alice, Layer.INHERIT);
        var cleared = read.save(new CompoundTag(), null);
        assert !cleared.getCompound("owners").contains(alice.toString());
        assert JournalSettingsData.load(cleared, null).forOwner(bob).equals(b);
        stored.getCompound("owners").getCompound(alice.toString()).putString("profile", "unknown");
        var damaged = JournalSettingsData.load(stored, null);
        assert damaged.forOwner(alice).equals(Layer.INHERIT);
        assert damaged.forOwner(bob).equals(b);
    }

    private static void preferences() {
        for (boolean compact : List.of(true, false)) {
            for (boolean tips : List.of(true, false)) {
                var ui = new JournalSettingsPreferences.Display(compact, tips);
                assert JournalSettingsPreferences.Display.decode(ui.code()).orElseThrow().equals(ui);
                assert JournalSettingsPreferences.Display.decode(ui.code() + ":extra").isEmpty();
                assert JournalSettingsPreferences.decode(ui.code()).isEmpty();
            }
        }
        var config = Layer.defaults().withProfile(Profile.BASIC)
                .withChoice(Feature.RECIPES, Choice.OFF).withChoice(Feature.LEARNING, Choice.ON);
        var world = Layer.INHERIT.withProfile(Profile.COMPANION).withChoice(Feature.MACHINES, Choice.ON);
        var code = JournalSettingsPreferences.encode(new Snapshot(Source.INSTANCE, config, world));
        assert JournalSettingsPreferences.Display.decode(code).isEmpty();
        assert code.equals("ourscraft:prefs:1:BASIC:OFF:PRESET:ON:PRESET:PRESET");
        assert code.equals(JournalSettingsPreferences.encode(new Snapshot(Source.INSTANCE, config, Layer.INHERIT)));
        assert JournalSettingsPreferences.decode(code).orElseThrow().equals(config);
        for (String malformed : List.of("", code + ":extra", code + "\n", code.substring(0, code.lastIndexOf(':')),
                code.replace("BASIC", "other"), code.replace("PRESET", "INHERIT"),
                code.replace("prefs:1", "prefs:2"), "x".repeat(2048))) {
            assert JournalSettingsPreferences.decode(malformed).isEmpty();
        }
        boolean rejected = false;
        try {
            JournalSettingsPreferences.encode(new Snapshot(Source.WORLD_FILE, config, world));
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        assert rejected;
    }
}
