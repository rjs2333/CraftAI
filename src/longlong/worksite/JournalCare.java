package longlong.worksite;

import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import longlong.learning.LookoutRhythm.Pace;
import longlong.worksite.WorkshopFeatures.Feature;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/** A preference is a filter, never consent. Only Lookout can start or resume observation. */
public final class JournalCare {
    public static final int NAME_LIMIT = 12;
    public enum Topic { DANGER, MATERIAL, WORK, RECIPE, SHORTAGE, TROUBLE }

    public record Preferences(String name, Pace pace, Set<Topic> muted) {
        public static final Preferences DEFAULTS = new Preferences("", Pace.NORMAL, Set.of());

        public Preferences {
            if (!validName(name)) throw new IllegalArgumentException("Invalid form of address");
            name = name.strip();
            Objects.requireNonNull(pace);
            muted = Set.copyOf(muted);
        }

        public boolean on(Topic topic) { return !muted.contains(topic); }

        public Preferences named(String value) { return new Preferences(value, pace, muted); }

        public Preferences paced(Pace value) { return new Preferences(name, value, muted); }

        public Preferences toggle(Topic topic) {
            var next = EnumSet.noneOf(Topic.class);
            next.addAll(muted);
            if (!next.add(topic)) next.remove(topic);
            return new Preferences(name, pace, next);
        }

        public boolean work() {
            return on(Topic.WORK) && (on(Topic.SHORTAGE) || on(Topic.TROUBLE));
        }

        public boolean recipes() { return on(Topic.MATERIAL) && on(Topic.RECIPE); }

        public boolean anyTips(boolean materials, boolean machines) {
            return on(Topic.DANGER) || materials && (on(Topic.MATERIAL) || machines && work());
        }
    }

    public record Snapshot(Preferences preferences, boolean enabled, boolean quiet, boolean cooperation,
                           boolean materials, boolean recipes, boolean machines, boolean shopOpen) {}

    public enum Result { READY, SAVED, STALE, UNAVAILABLE }
    public record Reply(Result result, Snapshot snapshot) {}

    private JournalCare() {}

    public static Component text(String key, Object... arguments) {
        return Component.translatable("craftai.journal.care." + key, arguments);
    }

    public static boolean validName(String value) {
        return value.codePointCount(0, value.length()) <= NAME_LIMIT && value.codePoints().noneMatch(c ->
                c == '§' || Character.isISOControl(c) || Character.getType(c) == Character.FORMAT
                        || Character.getType(c) == Character.SURROGATE || Character.getType(c) == Character.LINE_SEPARATOR
                        || Character.getType(c) == Character.PARAGRAPH_SEPARATOR);
    }

    static ServerPlayer owner(MinecraftServer server, UUID id, ResourceKey<Level> dimension) {
        if (!server.isSameThread() || server != ServerLifecycleHooks.getCurrentServer() || !server.isRunning()
                || server.isDedicatedServer() || server.isPublished()) return null;
        var player = server.getPlayerList().getPlayer(id);
        return player != null && player.serverLevel().dimension().equals(dimension)
                && WorkshopCommands.localOwner(player.createCommandSourceStack()) ? player : null;
    }

    private static Snapshot current(ServerPlayer player) {
        var book = LookoutBook.find(player, false);
        boolean machines = WorkshopConfig.enabled(Feature.MACHINES);
        // Only the existing grant and opening state, never the station or its contents.
        var shop = machines && BaseOperations.allowed(player) ? BaseBook.find(player) : null;
        return new Snapshot(book == null ? Preferences.DEFAULTS : book.preferences(),
                book != null && book.enabled, book != null && book.quiet,
                WorkshopConfig.enabled(Feature.COOPERATION), Lookout.materialsAllowed(),
                WorkshopConfig.enabled(Feature.RECIPES), machines,
                shop != null && shop.grant != null && shop.open);
    }

    public static Reply read(MinecraftServer server, UUID id, ResourceKey<Level> dimension) {
        var player = owner(server, id, dimension);
        if (player == null || !player.isAlive() || player.isSpectator()) return new Reply(Result.UNAVAILABLE, null);
        return new Reply(Result.READY, current(player));
    }

    public static Reply save(MinecraftServer server, UUID id, ResourceKey<Level> dimension,
                             Snapshot expected, Preferences next) {
        var player = owner(server, id, dimension);
        if (player == null || !player.isAlive() || player.isSpectator()) return new Reply(Result.UNAVAILABLE, null);
        var before = current(player);
        if (!before.equals(expected)) return new Reply(Result.STALE, before);
        if (!before.preferences().equals(next)) LookoutBook.find(player, true).configure(next);
        return new Reply(Result.SAVED, current(player));
    }
}
