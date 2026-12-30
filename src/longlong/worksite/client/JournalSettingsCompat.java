package longlong.worksite.client;

import java.util.Comparator;
import java.util.List;
import net.neoforged.fml.ModList;

/** Installation is a client fact, not a promise that a particular block, version or permission works. */
final class JournalSettingsCompat {
    private record Integration(String id, String name, String dependency) {
        Integration(String id, String name) { this(id, name, null); }
    }

    private static final List<Integration> INTEGRATIONS = List.of(
            new Integration("patchouli", "Patchouli"),
            new Integration("ae2", "AE2"),
            new Integration("mekanism", "Mekanism"),
            new Integration("ftbquests", "FTB Quests", "ftbteams"),
            new Integration("touhou_little_maid", "Touhou Little Maid"),
            new Integration("ars_nouveau", "Ars Nouveau"),
            new Integration("powah", "Powah!"),
            new Integration("hostilenetworks", "Hostile Neural Networks", "placebo"),
            new Integration("industrialforegoing", "Industrial Foregoing", "titanium"),
            new Integration("mysticalagriculture", "Mystical Agriculture", "cucumber"),
            new Integration("productivebees", "Productive Bees"),
            new Integration("evilcraft", "EvilCraft", "cyclopscore"),
            new Integration("pneumaticcraft", "PneumaticCraft"),
            new Integration("forbidden_arcanus", "Forbidden & Arcanus"),
            new Integration("occultism", "Occultism"),
            new Integration("modern_industrialization", "Modern Industrialization"));

    record Entry(String id, String name, boolean installed, String missingDependency) {}

    static List<Entry> entries() {
        var mods = ModList.get();
        return INTEGRATIONS.stream().map(mod -> {
            boolean present = mods.isLoaded(mod.id());
            String dependency = mod.dependency();
            String missing = present && dependency != null && !mods.isLoaded(dependency) ? dependency : null;
            return new Entry(mod.id(), mod.name(), present, missing);
        }).sorted(Comparator.comparing(Entry::installed).reversed()).toList();
    }

    private JournalSettingsCompat() {}
}
