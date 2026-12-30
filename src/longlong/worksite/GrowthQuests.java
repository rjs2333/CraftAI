package longlong.worksite;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;

/** Live team facts. Missing entries convey no progress or completion. */
final class GrowthQuests {
    private GrowthQuests() {}

    record Snapshot(String state, Map<String, Entry> entries, UUID team) {}
    record Entry(String id, String item, String status, long current, long total) {}
    record Page(String state, int page, boolean more, List<Choice> entries) {}
    record Choice(String id, String chapter, String title, String item, String status, long current, long total) {}

    /** Only requested by the companion's book search. Keep team identity on the server. */
    static Page browse(ServerPlayer player, String query, int page) {
        page = Math.max(1, page);
        try {
            if (!ModList.get().isLoaded("ftbquests")) return new Page("absent", page, false, List.of());
            if (PackCoachFtb.supported()) return PackCoachFtb.current(player).browse(query, page);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            Checkup.propagate(failure);
        }
        return new Page("unavailable", page, false, List.of());
    }

    static Snapshot read(ServerPlayer player, Set<String> wanted) {
        try {
            if (!ModList.get().isLoaded("ftbquests")) return new Snapshot("absent", Map.of(), null);
            if (PackCoachFtb.supported()) return PackCoachFtb.current(player).snapshot(wanted);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            Checkup.propagate(failure);
        }
        return new Snapshot("unavailable", Map.of(), null);
    }
}
