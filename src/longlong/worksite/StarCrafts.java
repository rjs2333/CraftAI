package longlong.worksite;

import java.util.ArrayList;
import java.util.List;
import longlong.worksite.WorkshopFeatures.Feature;
import net.minecraft.server.level.ServerPlayer;
import static longlong.worksite.BuildRelayPlan.*;
import static longlong.worksite.SkillNotebookData.*;

/** Chapters describe results. The relay and the notebook still own every edit and exam. */
final class StarCrafts {
    private static final String FURNACE = "minecraft:furnace";
    private static final String SMOKER = "minecraft:smoker";
    private static final String CHAMBER = "mekanism:enrichment_chamber";

    private StarCrafts() {}

    static void relay(StarDeck.Builder b) {
        b.add("timber", true, "cooperation survival",
                "relay/timber");
        b.add("garden", true, "cooperation survival|creative",
                "relay/bloom sapling");
        b.add("secret", true, "cooperation survival|creative",
                "relay/fish");
        b.add("cover", true, "cooperation survival|creative !work",
                "relay/book photo");
        b.add("spire", false, "cooperation survival|creative",
                "relay/peak");
        b.add("crossing", false, "cooperation survival|creative",
                "relay/wide");
        b.add("seam", true, "cooperation survival|creative",
                "relay/seam");
        b.add("surprise", false, "cooperation survival|creative",
                "relay/twist");
        b.add("opposites", false, "cooperation survival",
                "relay/both");
        b.add("outpost", false, "cooperation survival|creative work",
                "relay/outpost");
        b.add("porch", true, "cooperation survival inventory has/minecraft:sea_lantern",
                "relay/porch");
        b.add("dusk", true, "cooperation creative overworld",
                "relay/light sunset photo");
        b.add("redraw", true, "cooperation creative",
                "relay/undo relay/placed");
        b.add("fins", false, "cooperation creative",
                "relay/fin relay/book");
        b.add("gallery", false, "cooperation creative",
                "relay/spectrum");
        b.add("encore", true, "cooperation survival|creative work",
                "relay/encore");
    }

    static void skill(StarDeck.Builder b) {
        b.add("shelf", true, "machines skill/chest",
                "craft/minecraft:chest station/minecraft:chest skill/chest");
        b.add("eaves", true, "machines skill/trim",
                "skill/trim");
        b.add("hopper", true, "machines skill/input",
                "craft/minecraft:furnace station/minecraft:furnace skill/input");
        b.add("underneath", false, "machines skill/output",
                "skill/output smelt/minecraft:stone");
        b.add("compass", false, "machines furnace skill/fuel",
                "skill/turn");
        b.add("warehouse", true, "machines lesson skill/label",
                "skill/label");
        b.add("mirror", false, "machines lesson skill/inverted",
                "skill/inverted");
        b.add("repaint", true, "machines lesson skill/shift",
                "skill/shift");
        b.add("aisle", true, "machines lesson skill/aside",
                "skill/aside");
        b.add("ports", false, "machines furnace lesson skill/port",
                "skill/port");
        b.add("coal", true, "machines inventory cooperation furnace lesson skill/demo",
                "skill/demo");
        b.add("diploma", false, "machines inventory cooperation furnace lesson skill/exam",
                "skill/exam");
        b.add("chamber", false, "mekanism station/mekanism:enrichment_chamber skill/chamber",
                "skill/chamber");
        b.add("supper", true, "machines inventory station/minecraft:smoker skill/smoker",
                "skill/smoker machine/minecraft:smoker");
        b.add("foundry", false, "machines inventory station/minecraft:blast_furnace skill/practice",
                "master/minecraft:blast_furnace");
        b.add("duet", false, "machines inventory station/minecraft:smoker station/minecraft:blast_furnace skill/practice",
                "machine/minecraft:smoker machine/minecraft:blast_furnace");
    }

    // A draft vanishes on confirmation. Classify the accepted shape, never an unapproved preview.
    static List<String> built(Mode mode, boolean creative, int round, Draft draft) {
        var goals = new ArrayList<String>();
        if (creative) goals.add("placed");
        if (draft.joint() != null) {
            goals.add("seam");
            if (creative && mode == Mode.CLIENT && draft.idea() == Idea.FISH && round >= 3) goals.add("fin");
            return goals;
        }
        var blocks = draft.blocks();
        switch (draft.idea()) {
            case GATE -> {
                if (!creative && blocks.containsValue(Paint.OAK_PLANKS) && blocks.containsValue(Paint.COBBLESTONE))
                    goals.add("timber");
                if (mode == Mode.CLIENT) {
                    var span = blocks.keySet().stream().mapToInt(draft.rotation() % 2 == 0 ? Cell::x : Cell::z)
                            .summaryStatistics();
                    if (span.getMax() - span.getMin() >= 4) goals.add("wide");
                }
            }
            case BLOOM -> {
                if (mode == Mode.FUSION) goals.add("bloom");
            }
            case FISH -> {
                if (mode == Mode.BLIND) goals.add("fish");
            }
            case BEACON -> {
                if (blocks.keySet().stream().anyMatch(c -> c.y() == HEIGHT - 1)) goals.add("peak");
                if (creative && mode == Mode.CLIENT && blocks.containsValue(Paint.SEA_LANTERN)) goals.add("light");
            }
        }
        return goals;
    }

    static List<String> recorded(BuildRelayBook.Entry entry, BuildRelayBook.Entry previous) {
        var goals = new ArrayList<String>();
        goals.add("book");
        var work = entry.work();
        var turns = work.turns();
        var first = turns.getFirst().idea();
        if (work.mode() == Mode.BLIND && work.guess() != first) goals.add("twist");
        if (work.mode() == Mode.FUSION) {
            var ideas = turns.stream().map(BuildRelayGame.Turn::idea).distinct().toList();
            if (turns.getFirst().followed() > 0) {
                boolean living = ideas.contains(Idea.FISH) || ideas.contains(Idea.BLOOM);
                boolean built = ideas.contains(Idea.GATE) || ideas.contains(Idea.BEACON);
                if (living && built) goals.add("both");
            } else if (ideas.size() >= 3) goals.add("spectrum");
        }
        if (previous != null) {
            if (work.mode() == Mode.CLIENT && first == previous.work().turns().getFirst().idea()) goals.add("encore");
            long dx = (long) entry.x() - previous.x(), dz = (long) entry.z() - previous.z();
            if (entry.dimension().equals(previous.dimension()) && dx * dx + dz * dz >= 32 * 32)
                goals.add("outpost");
        }
        return goals;
    }

    static boolean available(ServerPlayer player, String key) {
        boolean recipes = WorkshopConfig.enabled(Feature.RECIPES);
        if (key.equals("practice")) return recipes;
        if (key.equals("smoker") && !recipes) return false;
        if (key.equals("demo") || key.equals("exam")) {
            if (!recipes || !player.mayBuild() || SkillCardExam.recipe(player) == null) return false;
        } else if (key.equals("fuel") && recipes && SkillCardExam.recipe(player) == null) return false;
        var book = SkillNotebookData.peek(player);
        return available(book == null ? List.of() : book.pages(), player.serverLevel().dimension().location().toString(), key);
    }

    /** Existing one-off evidence matters when dealing cards, never as progress on a new trip. */
    static boolean available(List<Page> pages, String dimension, String key) {
        boolean room = pages.size() < SkillNotebookData.LIMIT;
        return switch (key) {
            case "chest" -> room && missing(pages, Task.LABEL, "minecraft:chest");
            case "trim" -> room;
            case "input" -> room && missing(pages, Task.INPUT, FURNACE);
            case "output" -> room && missing(pages, Task.OUTPUT, FURNACE);
            case "smoker" -> room && missing(pages, Task.INPUT, SMOKER);
            case "fuel" -> room && missing(pages, Task.FUEL, FURNACE)
                    || pages.stream().anyMatch(p -> p.task() == Task.FUEL && !p.rotated()
                    && here(p, FURNACE, dimension));
            case "label" -> pages.stream().anyMatch(p -> p.task() == Task.LABEL && !p.rotated());
            case "shift" -> pages.stream().anyMatch(p -> p.task() == Task.LABEL);
            case "aside" -> pages.stream().anyMatch(p -> p.task() == Task.LABEL && p.exceptions().size() < MAX_EXCEPTIONS);
            case "inverted" -> pages.stream().anyMatch(p -> p.task() == Task.TRIM && p.exceptions().size() < MAX_EXCEPTIONS);
            case "port" -> pages.stream().anyMatch(p -> pendingPort(p, FURNACE, dimension));
            case "chamber" -> room && (missing(pages, Task.INPUT, CHAMBER) || missing(pages, Task.OUTPUT, CHAMBER))
                    || pages.stream().anyMatch(p -> pendingPort(p, CHAMBER, dimension));
            case "demo", "exam" -> pages.stream().anyMatch(p -> p.task() == Task.FUEL && here(p, FURNACE, dimension)
                    && p.card() != null && !p.verified() && p.exceptions().isEmpty()
                    && p.evidence().demonstrated() == key.equals("exam"));
            default -> false;
        };
    }

    private static boolean missing(List<Page> pages, Task task, String block) {
        return pages.stream().noneMatch(p -> p.task() == task && p.demo().face().block().equals(block));
    }

    private static boolean here(Page page, String block, String dimension) {
        var face = page.demo().face();
        return face.block().equals(block) && face.site().dimension().equals(dimension);
    }

    private static boolean pendingPort(Page page, String block, String dimension) {
        return (page.task() == Task.INPUT || page.task() == Task.OUTPUT) && here(page, block, dimension)
                && page.card() != null && !page.verified() && page.exceptions().isEmpty();
    }

    static String taught(Page page) {
        var block = page.demo().face().block();
        return switch (page.task()) {
            case LABEL -> block.equals("minecraft:chest") ? "chest" : null;
            case TRIM -> "trim";
            case INPUT -> block.equals(FURNACE) ? "input" : block.equals(SMOKER) ? "smoker" : null;
            case OUTPUT -> block.equals(FURNACE) ? "output" : null;
            default -> null;
        };
    }

    static String counter(Page page, Reading now) {
        var taught = page.demo().face();
        var face = now.face();
        if (taught.site().equals(face.site()) || page.exceptionAt(face.site()) != null || now.access() != Access.READY)
            return null;
        if (page.task() == Task.TRIM && !taught.mode().equals(face.mode())) return "inverted";
        if (page.task() == Task.LABEL && taught.mode().equals(face.mode())) return "aside";
        return null;
    }

    static String reviewed(Page before, Page after) {
        if (!before.rotated() && after.rotated()) {
            if (after.task() == Task.LABEL) return "label";
            if (after.task() == Task.FUEL && after.demo().face().block().equals(FURNACE)) return "turn";
        }
        if (after.task() != Task.FUEL && !before.verified() && after.verified())
            return after.demo().face().block().equals(CHAMBER) ? "chamber" : "port";
        return null;
    }
}
