package longlong.worksite;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import longlong.worksite.WorkshopFeatures.Feature;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

/** Album presentation preferences belong to the owner of a world, not to any of the evidence books. */
public final class JournalMemory {
    private JournalMemory() {}

    public enum Topic {
        FIRST, STOCK, BUILD, FACTORY, TRIP, NOTE, WISH, HERE;

        static Topic of(Album.Source source) {
            return switch (source.ref().code().charAt(0)) {
                case 'S' -> FIRST;
                case 'B' -> switch (source.scene()) {
                    case "trade", "made", "buffer" -> STOCK;
                    case "lamp", "torches", "inspect", "arch", "counter" -> BUILD;
                    default -> throw new IllegalArgumentException("album receipt");
                };
                case 'F' -> FACTORY;
                case 'J' -> TRIP;
                case 'R' -> NOTE;
                case 'W' -> WISH;
                case 'H' -> HERE;
                default -> throw new IllegalArgumentException("album source");
            };
        }
    }

    public enum Column { PICK, SHOW, TELL }

    public record Rules(Set<Topic> automatic, Set<Topic> shown, Set<Topic> mentioned) {
        // Old albums have no preferences. A place was always a deliberate action, never a suggestion.
        public static final Rules DEFAULT = new Rules(EnumSet.complementOf(EnumSet.of(Topic.HERE)),
                EnumSet.allOf(Topic.class), EnumSet.allOf(Topic.class));
        static final Rules PRIVATE = new Rules(Set.of(), Set.of(), Set.of());

        public Rules {
            automatic = Set.copyOf(automatic);
            shown = Set.copyOf(shown);
            mentioned = Set.copyOf(mentioned);
            if (automatic.contains(Topic.HERE) || !shown.containsAll(mentioned))
                throw new IllegalArgumentException("invalid album visibility");
        }

        public boolean enabled(Topic topic, Column column) {
            return switch (column) {
                case PICK -> automatic.contains(topic);
                case SHOW -> shown.contains(topic);
                case TELL -> mentioned.contains(topic);
            };
        }

        public boolean editable(Topic topic, Column column) {
            return switch (column) {
                case PICK -> topic != Topic.HERE;
                case SHOW -> true;
                case TELL -> shown.contains(topic);
            };
        }

        public Rules toggle(Topic topic, Column column) {
            if (!editable(topic, column)) return this;
            return switch (column) {
                case PICK -> new Rules(flip(automatic, topic), shown, mentioned);
                case SHOW -> new Rules(automatic, flip(shown, topic),
                        mentioned.contains(topic) ? flip(mentioned, topic) : mentioned);
                case TELL -> new Rules(automatic, shown, flip(mentioned, topic));
            };
        }

        private static Set<Topic> flip(Set<Topic> current, Topic topic) {
            var next = EnumSet.noneOf(Topic.class);
            next.addAll(current);
            if (!next.remove(topic)) next.add(topic);
            return next;
        }

        boolean mention(Album.Page page) {
            return page.saved() && mentioned.contains(Topic.of(page.source()));
        }
    }

    public enum Status { READY, SAVED, STALE, UNAVAILABLE, DAMAGED, DISABLED, BUSY, UNREADABLE }
    public record Snapshot(Status status, Rules rules, boolean learning) {}
    public record Note(int id, String story, boolean letter) {
        static Note of(JourneyBook.Page page) {
            return new Note(page.id(), page.story(), page.letter() != null);
        }

        List<Component> preview() {
            return List.of(text("forget.title", id), Component.literal(story),
                    text(letter ? "forget.letter" : "forget.alone"), text("forget.source"));
        }
    }
    public record Notebook(Status status, List<Note> notes) {}

    public static Component text(String key, Object... args) {
        return Component.translatable("craftai.journal.memory." + key, args);
    }

    static boolean privateOwner(ServerPlayer player) {
        if (player == null) return false;
        var server = player.serverLevel().getServer();
        return server.isSameThread() && !server.isDedicatedServer() && !server.isPublished()
                && server.isSingleplayerOwner(player.getGameProfile())
                && server.getPlayerList().getPlayer(player.getUUID()) == player
                && player.isAlive() && !player.isSpectator();
    }

    private static ServerPlayer owner(MinecraftServer server, UUID id, ResourceKey<Level> dimension) {
        if (!server.isSameThread()) return null;
        var player = server.getPlayerList().getPlayer(id);
        return privateOwner(player) && player.serverLevel().dimension().equals(dimension) ? player : null;
    }

    static Rules rules(ServerPlayer owner) {
        var rules = JournalMemoryData.read(owner);
        // A damaged preference record cannot silently make old pages public to the companion.
        return rules == null ? Rules.PRIVATE : rules;
    }

    public static Snapshot read(MinecraftServer server, UUID id, ResourceKey<Level> dimension) {
        var player = owner(server, id, dimension);
        if (player == null) return new Snapshot(Status.UNAVAILABLE, null, false);
        var rules = JournalMemoryData.read(player);
        return new Snapshot(rules == null ? Status.DAMAGED : Status.READY, rules,
                WorkshopConfig.enabled(Feature.LEARNING));
    }

    public static Snapshot save(MinecraftServer server, UUID id, ResourceKey<Level> dimension,
                                Rules expected, Rules draft) {
        var current = read(server, id, dimension);
        if (current.status != Status.READY) return current;
        if (!current.rules.equals(expected)) return new Snapshot(Status.STALE, current.rules, current.learning);
        if (!expected.equals(draft)) JournalMemoryData.write(server, id, draft);
        return new Snapshot(Status.SAVED, draft, current.learning);
    }

    /** Fetch stories only after an explicit request. No location or letter text is copied to the screen. */
    public static Notebook notebook(MinecraftServer server, UUID id, ResourceKey<Level> dimension) {
        var player = owner(server, id, dimension);
        if (player == null) return new Notebook(Status.UNAVAILABLE, List.of());
        if (!WorkshopConfig.enabled(Feature.LEARNING)) return new Notebook(Status.DISABLED, List.of());
        if (Journey.inProgress(player)) return new Notebook(Status.BUSY, List.of());
        var book = JourneyBook.get(player, false);
        if (book == null) return new Notebook(Status.READY, List.of());
        if (!book.readable()) return new Notebook(Status.UNREADABLE, List.of());
        return new Notebook(Status.READY, book.pages().stream().map(Note::of).toList());
    }

    private static final Pattern FORGET = Pattern.compile("journey forget ([1-9][0-9]?) confirm");

    /** Server-only evidence for JournalSubject. JourneyBook can reuse a number, even for identical text. */
    public static final class DeletionTarget {
        private final JourneyBook.Page page;

        DeletionTarget(JourneyBook.Page page) { this.page = page; }

        @Override public boolean equals(Object other) {
            return other instanceof DeletionTarget that && page == that.page;
        }

        @Override public int hashCode() { return System.identityHashCode(page); }
    }

    public static DeletionTarget deletionTarget(ServerPlayer owner, String path) {
        var match = FORGET.matcher(path);
        if (!match.matches() || !privateOwner(owner) || !WorkshopConfig.enabled(Feature.LEARNING)
                || Journey.inProgress(owner)) return null;
        var book = JourneyBook.get(owner, false);
        if (book == null || !book.readable()) return null;
        var page = book.page(Integer.parseInt(match.group(1)));
        return page == null ? null : new DeletionTarget(page);
    }

    public static List<Component> deletionPreview(ServerPlayer owner, String path) {
        var target = deletionTarget(owner, path);
        if (target == null) return List.of(text("gone"));
        return Note.of(target.page).preview();
    }
}
