package longlong.worksite;

import java.util.ArrayList;
import java.util.List;
import longlong.learning.SkillCard;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import static longlong.worksite.SkillNotebookData.*;

/** Two independent transfer sites, in addition to the owner's original example. No live access is persisted. */
record SkillCardEvidence(boolean fromCard, boolean demonstrated, List<Face> supports) {
    static final SkillCardEvidence EMPTY = new SkillCardEvidence(false, false, List.of());
    static final SkillCardEvidence IMPORTED = new SkillCardEvidence(true, false, List.of());
    private static final List<String> COMPASS = List.of("north", "east", "south", "west");

    SkillCardEvidence { supports = List.copyOf(supports); }

    static SkillCard rule(Task task, Face face) {
        if (!SkillCard.supported(face.block(), task.key(), face.side(), face.mode()) || !consistent(face)) return null;
        if (face.block().startsWith("mekanism:")) {
            var version = MekanismVersion.current();
            if (!version.supported()) return null;
            return new SkillCard(face.block(), task.key(), face.side(), face.mode(), version.environment);
        }
        return new SkillCard(face.block(), task.key(), face.side(), face.mode());
    }

    private static boolean consistent(Face face) {
        int front = COMPASS.indexOf(face.front());
        if (front < 0) return false;
        String world = switch (face.side()) {
            case "top" -> "up";
            case "bottom" -> "down";
            case "front" -> face.front();
            case "left" -> COMPASS.get((front + 1) % 4);
            case "back" -> COMPASS.get((front + 2) % 4);
            case "right" -> COMPASS.get((front + 3) % 4);
            default -> "";
        };
        return world.equals(face.direction());
    }

    SkillCardEvidence reset() { return fromCard ? IMPORTED : EMPTY; }

    boolean verified(Page page) {
        var rule = page.card();
        return rule != null && page.exceptions().isEmpty() && (!rule.smelting() || demonstrated)
                && supports.size() == 2 && supports.stream().anyMatch(face -> !face.front().equals(page.demo().face().front()));
    }

    boolean sameEnvironment(Page page, Face face) {
        var demo = page.demo().face();
        return demo.site().dimension().equals(face.site().dimension()) && consistent(face)
                && demo.block().equals(face.block()) && demo.side().equals(face.side()) && demo.mode().equals(face.mode());
    }

    SkillCardEvidence review(Page page, Reading reading, Result result) {
        var rule = page.card();
        if (rule == null || reading == null || result == Result.UNKNOWN || result == Result.AIM) return this;
        if (result == Result.CONFLICT || result == Result.EXCEPTION) return reset();
        var face = reading.face();
        if (!sameEnvironment(page, face)) return this;
        var demo = page.demo().face();
        if (face.site().equals(demo.site())) return face.equals(demo) ? this : reset();
        for (var old : supports) {
            if (old.site().equals(face.site()) && !old.equals(face)) {
                var kept = new ArrayList<>(supports);
                kept.remove(old);
                return new SkillCardEvidence(fromCard, demonstrated, kept);
            }
        }
        // A sided read must never contribute a smelt, even after a successful demonstration.
        return rule.smelting() ? this : transfer(demo, face);
    }

    SkillCardEvidence completed(Page page, Face face) {
        var rule = page.card();
        if (rule == null || !rule.smelting() || !sameEnvironment(page, face)
                || page.exceptionAt(face.site()) != null) return this;
        var demo = page.demo().face();
        if (face.equals(demo)) return new SkillCardEvidence(fromCard, true, supports);
        return demonstrated ? transfer(demo, face) : this;
    }

    private SkillCardEvidence transfer(Face demo, Face face) {
        if (demo.site().equals(face.site()) || supports.stream().anyMatch(f -> f.site().equals(face.site()))) return this;
        var rows = new ArrayList<>(supports);
        if (rows.size() == 2) {
            if (face.front().equals(demo.front()) || rows.stream().anyMatch(f -> !f.front().equals(demo.front()))) return this;
            rows.removeLast(); // Keep a rotated witness if the first two sites faced the same way.
        }
        rows.add(face);
        return new SkillCardEvidence(fromCard, demonstrated, rows);
    }

    private static String signature(SkillCard rule, Face demo) {
        return rule.token() + ":" + demo.site().dimension() + ":" + demo.site().pos()
                + ":" + demo.front() + ":" + demo.direction();
    }

    CompoundTag save(SkillCard rule, Face demo) {
        var tag = new CompoundTag();
        tag.putString("signature", signature(rule, demo));
        tag.putBoolean("imported", fromCard);
        tag.putBoolean("demonstrated", demonstrated);
        var rows = new ListTag();
        for (var face : supports) {
            var row = new CompoundTag();
            row.putLong("pos", face.site().pos());
            row.putString("front", face.front());
            row.putString("direction", face.direction());
            rows.add(row);
        }
        tag.put("supports", rows);
        return tag;
    }

    static SkillCardEvidence load(CompoundTag tag, Task task, Face demo) {
        // Reconstruct the expected signature from the running mod, never from the saved token.
        return load(tag, rule(task, demo), demo);
    }

    static SkillCardEvidence load(CompoundTag tag, SkillCard rule, Face demo) {
        var empty = tag.getBoolean("imported") ? IMPORTED : EMPTY;
        if (rule == null || !signature(rule, demo).equals(tag.getString("signature"))
                || !(tag.get("supports") instanceof ListTag rows) || rows.size() > 2) return empty;
        boolean shown = tag.getBoolean("demonstrated");
        if (shown && !rule.smelting() || !shown && rule.smelting() && !rows.isEmpty()) return empty;
        var faces = new ArrayList<Face>();
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.getCompound(i);
            var site = new Site(demo.site().dimension(), row.getLong("pos"));
            var face = new Face(demo.block(), site, row.getString("front"), demo.side(),
                    row.getString("direction"), demo.mode());
            if (!row.contains("pos", Tag.TAG_LONG) || site.equals(demo.site()) || !consistent(face)
                    || faces.stream().anyMatch(old -> old.site().equals(site))) return empty;
            faces.add(face);
        }
        return new SkillCardEvidence(empty.fromCard, shown, faces);
    }
}
