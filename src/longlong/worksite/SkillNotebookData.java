package longlong.worksite;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import longlong.learning.SkillCard;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;

/** One owner's explicit lessons in one save. A remembered fact is never a live capability. */
final class SkillNotebookData extends SavedData {
    private static final Factory<SkillNotebookData> FACTORY =
            new Factory<>(SkillNotebookData::new, SkillNotebookData::load, DataFixTypes.LEVEL);
    static final int LIMIT = 16, MAX_EXCEPTIONS = 4;
    static final String EMPTY = "本档还没有技能。对准熔炉侧面，在手账「工坊助手」点「教她添煤」。告诉我为什么选这一面，比如方便检修。";
    static final List<String> REASONS = List.of("aisle", "service", "short", "sort", "style");
    private static final Set<String> DIRECTIONS = Set.of("north", "south", "east", "west", "up", "down");
    private static final Set<String> SIDES = Set.of("front", "back", "left", "right", "top", "bottom");
    private static final Set<String> MODES = Set.of("ingredient", "fuel", "result", "space", "upright", "inverted",
            "occupied", "none", "disabled", "input", "input_1", "input_2", "input_output", "output",
            "output_1", "output_2", "energy", "extra");

    enum Task {
        INPUT("进料"), FUEL("添燃料"), OUTPUT("取货"), LABEL("留标签位"), TRIM("留檐饰位");
        final String zh;
        Task(String zh) { this.zh = zh; }
        String key() { return name().toLowerCase(Locale.ROOT); }

        boolean accepts(String block, String mode) {
            if (block.startsWith("mekanism:")) {
                return switch (mode) {
                    case "input", "input_1", "input_2" -> this == INPUT;
                    case "output", "output_1", "output_2" -> this == OUTPUT;
                    case "input_output" -> this == INPUT || this == OUTPUT;
                    default -> false; // Extra and battery slots are not material ports.
                };
            }
            if (this == LABEL) return mode.equals("space")
                    && (block.equals("minecraft:barrel") || block.equals("minecraft:chest"));
            if (this == TRIM) return block.startsWith("minecraft:") && block.endsWith("_stairs")
                    && (mode.equals("upright") || mode.equals("inverted"));
            if (!block.equals("minecraft:furnace") && !block.equals("minecraft:smoker")
                    && !block.equals("minecraft:blast_furnace")) return false;
            return this == INPUT && mode.equals("ingredient") || this == OUTPUT && mode.equals("result")
                    || this == FUEL && mode.equals("fuel");
        }
    }

    enum Access { READY, BLOCKED, AIM }
    enum Result { UNKNOWN, AIM, CONFLICT, EXCEPTION, MATCH, ROTATED }
    record Site(String dimension, long pos) {}
    record Face(String block, Site site, String front, String side, String direction, String mode) {}
    record Reading(Face face, Access access) {}
    record Example(Face face, String reason, boolean conflict) {}

    record Page(int number, Task task, Example demo, boolean rotated, List<Example> exceptions,
                SkillCardEvidence evidence) {
        SkillCard card() { return SkillCardEvidence.rule(task, demo.face); }
        boolean verified() { return evidence.verified(this); }

        Example exceptionAt(Site site) {
            for (var entry : exceptions) if (entry.face.site.equals(site)) return entry;
            return null;
        }

        Result compare(Reading now) {
            var taught = demo.face;
            if (now == null || !taught.block.equals(now.face.block) || !taught.side.equals(now.face.side))
                return Result.UNKNOWN;
            if (now.access == Access.AIM) return Result.AIM;
            if (now.access != Access.READY || !taught.mode.equals(now.face.mode)) return Result.CONFLICT;
            if (exceptionAt(now.face.site) != null) return Result.EXCEPTION;
            return !taught.site.equals(now.face.site) && !taught.front.equals(now.face.front)
                    ? Result.ROTATED : Result.MATCH;
        }
    }

    private final LinkedHashMap<Integer, Page> pages = new LinkedHashMap<>();
    // In-session feedback only. No positions, permissions or live world views are subscribed to.
    private int focus;
    private String lastReview = "";
    // Neither the one-use receipt nor the export preview survives a restart.
    SkillCardExam exam;
    SkillCardCommands.Preview preview;

    private static String key(ServerPlayer owner) { return "craftai_skill_" + owner.getUUID(); }

    static SkillNotebookData peek(ServerPlayer owner) {
        return owner.serverLevel().getServer().overworld().getDataStorage().get(FACTORY, key(owner));
    }

    static SkillNotebookData of(ServerPlayer owner) {
        return owner.serverLevel().getServer().overworld().getDataStorage().computeIfAbsent(FACTORY, key(owner));
    }

    static boolean validReason(String value) {
        return !value.isBlank() && value.codePointCount(0, value.length()) <= 48
                && value.codePoints().noneMatch(c -> c == '§' || c == '|' || Character.isISOControl(c)
                || Character.getType(c) == Character.FORMAT || Character.getType(c) == Character.LINE_SEPARATOR
                || Character.getType(c) == Character.PARAGRAPH_SEPARATOR || Character.getType(c) == Character.SURROGATE);
    }

    List<Page> pages() { return List.copyOf(pages.values()); }
    Page get(int number) { return pages.get(number); }

    boolean pending(ServerPlayer owner) {
        return exam != null && exam.active(owner);
    }

    void select(Page page) {
        if (focus != page.number) lastReview = "";
        focus = page.number;
    }

    Page find(Task task, String block) {
        for (var page : pages.values()) {
            if (page.task == task && page.demo.face.block.equals(block)) return page;
        }
        return null;
    }

    private Page put(Page page) {
        discardPending(page.number);
        pages.putLast(page.number, page);
        focus = page.number;
        lastReview = "";
        setDirty();
        return page;
    }

    Page teach(Task task, Reading now, String reason) {
        return add(task, now, reason, SkillCardEvidence.EMPTY);
    }

    Page accept(SkillCard card, Reading now) {
        var task = Task.valueOf(card.task().toUpperCase(Locale.ROOT));
        if (now == null || !card.equals(SkillCardEvidence.rule(task, now.face))) return null;
        return add(task, now, "card", SkillCardEvidence.IMPORTED);
    }

    private Page add(Task task, Reading now, String reason, SkillCardEvidence evidence) {
        if (now == null || now.access != Access.READY || !validReason(reason)
                || pages.size() >= LIMIT || find(task, now.face.block) != null) return null;
        int number = 1;
        while (pages.containsKey(number)) number++;
        return put(new Page(number, task, new Example(now.face, reason, false), false, List.of(), evidence));
    }

    Result review(Page page, Reading now) {
        var result = page.compare(now);
        var evidence = page.evidence.review(page, now, result);
        if (result == Result.CONFLICT || result == Result.EXCEPTION || !evidence.equals(page.evidence))
            discardPending(page.number);
        if (!evidence.equals(page.evidence) || result == Result.ROTATED && !page.rotated) {
            // An ordinary condition check during a burn must not lose its pending receipt.
            pages.putLast(page.number, new Page(page.number, page.task, page.demo, page.rotated || result == Result.ROTATED,
                    page.exceptions, evidence));
            setDirty();
        }
        focus = page.number;
        lastReview = switch (result) {
            case CONFLICT -> "上次复核有冲突，别照搬。";
            case EXCEPTION -> "上次复核遇到地点例外，别照搬。";
            case UNKNOWN, AIM -> "上次未核实，不作建议。";
            case MATCH, ROTATED -> page.card() != null && !page.evidence.sameEnvironment(page, now.face)
                    ? "上次环境不符，不作建议。" : "上次手动复核时正面朝" + compass(now.face.front) + "，习惯面朝"
                    + compass(now.face.direction) + "，当时条件相符。";
        };
        return result;
    }

    void invalidate(Page page) {
        var cleared = page.evidence.reset();
        if (!cleared.equals(page.evidence))
            put(new Page(page.number, page.task, page.demo, page.rotated, page.exceptions, cleared));
        else discardPending(page.number);
    }

    Page completed(Page page, Face face) {
        var evidence = page.evidence.completed(page, face);
        return put(new Page(page.number, page.task, page.demo, page.rotated || !face.front.equals(page.demo.face.front),
                page.exceptions, evidence));
    }

    Page revise(Page page, Reading now, String reason) {
        if (now == null || now.access != Access.READY || !page.demo.face.block.equals(now.face.block)
                || page.exceptionAt(now.face.site) != null || !validReason(reason)) return null;
        return put(new Page(page.number, page.task, new Example(now.face, reason, false), false, page.exceptions,
                SkillCardEvidence.EMPTY));
    }

    boolean counter(Page page, Reading now, String reason) {
        var result = page.compare(now);
        if (result == Result.UNKNOWN || result == Result.AIM || !validReason(reason)) return false;
        var exceptions = new ArrayList<>(page.exceptions);
        exceptions.removeIf(entry -> entry.face.site.equals(now.face.site));
        if (exceptions.size() >= MAX_EXCEPTIONS) return false;
        exceptions.add(new Example(now.face, reason, result == Result.CONFLICT));
        put(new Page(page.number, page.task, page.demo, page.rotated, List.copyOf(exceptions), page.evidence.reset()));
        return true;
    }

    boolean restore(Page page, int index) {
        if (index < 1 || index > page.exceptions.size()) return false;
        var exceptions = new ArrayList<>(page.exceptions);
        exceptions.remove(index - 1);
        put(new Page(page.number, page.task, page.demo, page.rotated, List.copyOf(exceptions), page.evidence.reset()));
        return true;
    }

    private void discardPending(int number) {
        if (exam != null && exam.page() == number) exam = null;
        if (preview != null && preview.page().number() == number) preview = null;
    }

    void forget(Page page) {
        discardPending(page.number);
        pages.remove(page.number);
        if (focus == page.number) {
            focus = 0;
            lastReview = "";
        }
        setDirty();
    }

    private static String compass(String direction) {
        return switch (direction) {
            case "north" -> "北";
            case "east" -> "东";
            case "south" -> "南";
            case "west" -> "西";
            case "up" -> "上";
            case "down" -> "下";
            default -> throw new IllegalArgumentException();
        };
    }

    // The desktop gets only fixed vocabulary and bounded numbers, never user notes or target identifiers.
    String summary() {
        if (pages.isEmpty()) return EMPTY;
        var page = pages.getOrDefault(focus, pages.lastEntry().getValue());
        var face = page.demo.face;
        String model = switch (face.block) {
            case "minecraft:furnace" -> "熔炉";
            case "minecraft:smoker" -> "烟熏炉";
            case "minecraft:blast_furnace" -> "高炉";
            case "minecraft:barrel" -> "木桶";
            case "minecraft:chest" -> "单箱";
            case "mekanism:enrichment_chamber" -> "富集室";
            default -> page.task == Task.TRIM ? "该种楼梯" : "该型 Mekanism 机器";
        };
        String side = switch (face.side) {
            case "front" -> "正面";
            case "back" -> "背面";
            case "left" -> "左侧";
            case "right" -> "右侧";
            case "top" -> "顶部";
            case "bottom" -> "底部";
            default -> throw new IllegalStateException();
        };
        String why = switch (page.demo.reason) {
            case "aisle" -> "，为了让出过道";
            case "service" -> "，为了方便检修";
            case "short" -> "，为了缩短线路";
            case "sort" -> "，为了分区收纳";
            case "style" -> "，为了保持风格统一";
            default -> "";
        };
        String evidence = page.rotated ? "曾在另一朝向核对过条件。" : "还没在另一朝向复核。";
        var card = page.card();
        if (card != null) {
            evidence = (card.smelting() ? (page.evidence.demonstrated() ? "主人已实做，" : "主人未实做，") + "异炉新产出"
                    : "只核对接口，异机支持") + page.evidence.supports().size() + "/2，"
                    + (page.verified() ? "已核实。" : "待验证。");
        }
        return "本档技能" + pages.size() + "条。#" + page.number
                + (page.evidence.fromCard() ? " 导入规则：" : " 个人习惯：") + model + side + page.task.zh
                + why + "，" + page.exceptions.size() + "处例外。" + lastReview + evidence
                + "对准现场，在「技能学习」点「更多」里的「换一台复习」，选第 " + page.number + " 页复核。";
    }

    private static CompoundTag write(Example example) {
        var tag = new CompoundTag();
        var face = example.face;
        tag.putString("block", face.block);
        tag.putString("dimension", face.site.dimension);
        tag.putLong("pos", face.site.pos);
        tag.putString("front", face.front);
        tag.putString("side", face.side);
        tag.putString("direction", face.direction);
        tag.putString("mode", face.mode);
        tag.putString("reason", example.reason);
        tag.putBoolean("conflict", example.conflict);
        return tag;
    }

    private static Example read(CompoundTag tag) {
        var site = new Site(tag.getString("dimension"), tag.getLong("pos"));
        var face = new Face(tag.getString("block"), site, tag.getString("front"), tag.getString("side"),
                tag.getString("direction"), tag.getString("mode"));
        var reason = tag.getString("reason");
        if (!tag.contains("pos", Tag.TAG_LONG) || !Policy.registryId(site.dimension) || !Policy.registryId(face.block)
                || !DIRECTIONS.contains(face.front) || !DIRECTIONS.contains(face.direction)
                || !SIDES.contains(face.side) || !MODES.contains(face.mode) || !validReason(reason)) return null;
        return new Example(face, reason, tag.getBoolean("conflict"));
    }

    @Override public CompoundTag save(CompoundTag data, HolderLookup.Provider registries) {
        var list = new ListTag();
        for (var page : pages.values()) {
            var tag = write(page.demo);
            tag.putInt("number", page.number);
            tag.putString("task", page.task.key());
            tag.putBoolean("rotated", page.rotated);
            if (page.card() != null) tag.put("proof", page.evidence.save(page.card(), page.demo.face));
            var exceptions = new ListTag();
            for (var entry : page.exceptions) exceptions.add(write(entry));
            tag.put("exceptions", exceptions);
            list.add(tag);
        }
        data.put("pages", list);
        return data;
    }

    static SkillNotebookData load(CompoundTag data, HolderLookup.Provider registries) {
        var book = new SkillNotebookData();
        var list = data.getList("pages", Tag.TAG_COMPOUND);
        for (int i = 0; i < Math.min(list.size(), LIMIT); i++) {
            var tag = list.getCompound(i);
            int number = tag.getInt("number");
            Task task = null;
            for (var candidate : Task.values()) if (candidate.key().equals(tag.getString("task"))) task = candidate;
            var demo = read(tag);
            if (number < 1 || number > LIMIT || book.get(number) != null || task == null || demo == null
                    || !task.accepts(demo.face.block, demo.face.mode) || book.find(task, demo.face.block) != null
                    || !(tag.get("exceptions") instanceof ListTag rows)) continue;
            var exceptions = new ArrayList<Example>();
            for (int j = 0; j < Math.min(rows.size(), MAX_EXCEPTIONS); j++) {
                var entry = read(rows.getCompound(j));
                if (entry != null && entry.face.block.equals(demo.face.block)) exceptions.add(entry);
            }
            // A damaged exception must never become permission to suggest the old habit.
            if (exceptions.size() == rows.size()) {
                var proof = SkillCardEvidence.load(tag.getCompound("proof"), task, demo.face);
                book.pages.put(number, new Page(number, task, demo, tag.getBoolean("rotated"),
                        List.copyOf(exceptions), exceptions.isEmpty() ? proof : proof.reset()));
            }
        }
        return book;
    }
}
