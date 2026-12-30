package longlong.worksite;

import java.util.List;
import longlong.learning.SkillCard;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import static longlong.worksite.SkillNotebookData.*;

/** Persistence and evidence policy only. No synthetic reading here is a claim that a furnace actually ran. */
public final class SkillCardTest {
    private static final String LOCAL = "私房配方 X123 记住我的背包";
    private static final String FUEL = "oc1.mc1211.furnace.fuel.left.fuel.stone200";
    private static final String CHAMBER = "oc1.mc1211mek10719.enrichment.input.left.input.port";
    private static final String ATM_CHAMBER = "oc1.mc1211mek10714.enrichment.input.left.input.port";

    private static Reading left(long pos, String front, String world, String mode) {
        String block = mode.equals("fuel") ? "minecraft:furnace" : "mekanism:enrichment_chamber";
        return new Reading(new Face(block, new Site("minecraft:overworld", pos), front, "left", world, mode), Access.READY);
    }

    private static void format() {
        assert SkillNotebook.verifiedCount(null).isEmpty();
        for (String valid : List.of(FUEL, CHAMBER, ATM_CHAMBER, "oc1.mc1211.furnace.input.top.ingredient.port",
                "oc1.mc1211.furnace.output.bottom.result.port",
                "oc1.mc1211mek10714.enrichment.output.right.input_output.port",
                "oc1.mc1211mek10719.enrichment.output.right.input_output.port")) {
            var parsed = SkillCard.parse(valid);
            assert parsed.error() == null && parsed.card().token().equals(valid);
        }
        for (String invalid : List.of("", FUEL + ".", FUEL + ".pos", FUEL + " /kill", FUEL + "\n",
                "/ourscraft skill import " + FUEL, FUEL + "短句", "x".repeat(2000),
                FUEL.replace("left", "top"), FUEL.replace("stone200", "port"), FUEL.replace(".left.", ".front|run."),
                CHAMBER.replace("input.port", "output.port"), CHAMBER.replace("enrichment", "crusher"),
                CHAMBER.replace("port", "stone200"), CHAMBER.replace("left", "north"))) {
            assert SkillCard.parse(invalid).error() == SkillCard.Error.FORMAT : invalid;
        }
        assert SkillCard.parse(FUEL.replace("oc1", "oc2")).error() == SkillCard.Error.VERSION;
        assert SkillCard.parse(CHAMBER.replace("10719", "10718")).error() == SkillCard.Error.VERSION;
        assert SkillCard.parse(CHAMBER.replace("mek10719", "")).error() == SkillCard.Error.VERSION;
        assert SkillCard.parse(FUEL.replace("1211", "1211mek10714")).error() == SkillCard.Error.VERSION;
        assert SkillCard.parse(FUEL.replace("1211", "1212")).error() == SkillCard.Error.VERSION;
    }

    private static void smelting() {
        var a = left(111, "south", "west", "fuel");
        var b = left(222, "west", "north", "fuel");
        var c = left(333, "north", "east", "fuel");
        var book = new SkillNotebookData();
        var p = book.teach(Task.FUEL, a, LOCAL);
        book.review(p, b);
        book.review(book.get(1), c);
        p = book.get(1);
        assert p.rotated() && p.evidence().supports().isEmpty() && !p.verified();
        assert p.evidence().completed(p, b.face()).supports().isEmpty();
        var old = book.save(new CompoundTag(), null);
        old.getList("pages", Tag.TAG_COMPOUND).getCompound(0).remove("proof");
        var legacy = SkillNotebookData.load(old, null).get(1);
        assert legacy.rotated() && legacy.demo().reason().equals(LOCAL) && !legacy.verified();

        p = book.completed(p, a.face());
        assert p.evidence().demonstrated() && p.evidence().supports().isEmpty();
        p = book.completed(p, left(111, "west", "north", "fuel").face());
        assert p.evidence().supports().isEmpty(); // turning the teaching furnace cannot earn a transfer
        p = book.completed(p, b.face());
        p = book.completed(p, b.face());
        assert p.evidence().supports().size() == 1 && !p.verified();
        var other = new Face("minecraft:furnace", new Site("minecraft:the_nether", 333), "north", "left", "east", "fuel");
        assert p.evidence().completed(p, other).supports().size() == 1;
        p = book.completed(p, c.face());
        assert p.verified() && p.card().token().equals(FUEL);
        assert !book.summary().contains(LOCAL) && book.summary().contains("异炉新产出2/2") && book.summary().length() <= 180;
        var saved = book.save(new CompoundTag(), null);
        var restored = SkillNotebookData.load(saved, null);
        assert restored.get(1).verified() && restored.get(1).equals(p);
        var proof = saved.getList("pages", Tag.TAG_COMPOUND).getCompound(0).getCompound("proof");
        var rows = proof.getList("supports", Tag.TAG_COMPOUND);
        rows.getCompound(1).putLong("pos", 222);
        assert !SkillNotebookData.load(saved, null).get(1).verified();
        rows.getCompound(1).putLong("pos", 333);
        rows.getCompound(1).putString("direction", "west");
        assert !SkillNotebookData.load(saved, null).get(1).verified();
        rows.getCompound(1).putString("direction", "east");
        proof.putString("signature", "old-environment");
        assert !SkillNotebookData.load(saved, null).get(1).verified();

        var receiver = new SkillNotebookData();
        var rule = SkillCard.parse(p.card().token()).card();
        assert receiver.accept(rule, null) == null;
        assert receiver.accept(rule, new Reading(a.face(), Access.BLOCKED)) == null;
        assert receiver.accept(rule, left(2, "north", "west", "fuel")) == null;
        var copy = receiver.accept(rule, left(42, "west", "north", "fuel"));
        assert copy.evidence().fromCard() && !copy.verified() && !copy.rotated();
        assert copy.evidence().supports().isEmpty() && !copy.evidence().demonstrated();
        assert copy.demo().face().site().pos() == 42 && !copy.demo().reason().equals(LOCAL);
        assert receiver.accept(rule, b) == null && receiver.pages().size() == 1;
        assert receiver.accept(SkillCard.parse(FUEL.replace("left", "right")).card(), a) == null;
        var back = SkillNotebookData.load(receiver.save(new CompoundTag(), null), null);
        assert back.get(1).equals(copy) && !back.get(1).verified();
        back.review(copy, b);
        back.review(back.get(1), c);
        assert !back.get(1).verified() && back.get(1).evidence().supports().isEmpty();
        assert book.counter(p, c, "给小车让路");
        assert !book.get(1).verified() && book.get(1).evidence().supports().isEmpty();
        assert book.restore(book.get(1), 1) && !book.get(1).verified();
        book.forget(book.get(1));
        assert SkillNotebookData.load(book.save(new CompoundTag(), null), null).pages().isEmpty();
        assert restored.get(1).verified();
        restored.review(restored.get(1), left(222, "south", "west", "fuel"));
        assert !restored.get(1).verified() && restored.get(1).evidence().supports().size() == 1;
        assert restored.revise(restored.get(1), a, "sort").evidence().equals(SkillCardEvidence.EMPTY);
    }

    private static Reading top(long pos, String front) {
        return new Reading(new Face("minecraft:furnace", new Site("minecraft:overworld", pos),
                front, "top", "up", "ingredient"), Access.READY);
    }

    private static void ports() {
        var book = new SkillNotebookData();
        var a = top(1, "south");
        var b = top(2, "south");
        var c = top(3, "south");
        var d = top(4, "west");
        var p = book.teach(Task.INPUT, a, LOCAL);
        for (var row : List.of(a, b, b, b)) book.review(book.get(1), row);
        assert book.get(1).evidence().supports().size() == 1;
        book.review(book.get(1), c);
        assert !book.get(1).verified(); // two sites, but no turn yet
        book.review(book.get(1), d);
        p = book.get(1);
        assert p.verified() && !p.evidence().demonstrated() && p.card().token().equals("oc1.mc1211.furnace.input.top.ingredient.port");
        assert book.summary().contains("只核对接口") && !book.summary().contains(LOCAL);
        assert book.review(p, new Reading(d.face(), Access.BLOCKED)) == Result.CONFLICT;
        assert !book.get(1).verified() && book.get(1).evidence().supports().isEmpty();
        book.review(book.get(1), d);
        book.review(book.get(1), b);
        assert book.get(1).verified();
        assert book.review(book.get(1), new Reading(b.face(), Access.BLOCKED)) == Result.CONFLICT;
        assert !book.get(1).verified();
    }

    private static void chamber() {
        var v14 = MekanismVersion.identify("10.7.14");
        var v19 = MekanismVersion.identify("10.7.19");
        assert v14.supported() && v14.environment.equals("mc1211mek10714");
        assert v19.supported() && v19.environment.equals("mc1211mek10719");
        for (var unknown : new String[]{null, "", "10.7", "10.7.15", "10.7.19-beta", "10.7.14.79", "10.7.19.85"})
            assert MekanismVersion.identify(unknown) == MekanismVersion.UNSUPPORTED;
        var a = left(1, "south", "west", "input");
        var b = left(2, "south", "west", "input");
        var c = left(3, "west", "north", "input");
        var rule14 = SkillCard.parse(ATM_CHAMBER).card();
        var rule19 = SkillCard.parse(CHAMBER).card();
        assert !rule14.equals(rule19);
        assert rule19.equals(new SkillCard(a.face().block(), "input", "left", "input"));
        var proof = new SkillCardEvidence(true, false, List.of(b.face(), c.face()));
        for (var local : List.of(rule14, rule19)) {
            var other = local.equals(rule14) ? rule19 : rule14;
            var saved = proof.save(local, a.face());
            assert saved.getString("signature").startsWith(local.token() + ":");
            assert SkillCardEvidence.load(saved, local, a.face()).equals(proof);
            assert SkillCardEvidence.load(saved, other, a.face()).equals(SkillCardEvidence.IMPORTED);
            // No FML game in this SDK lane: neither release may be assumed from the token.
            assert SkillCardEvidence.load(saved, Task.INPUT, a.face()).equals(SkillCardEvidence.IMPORTED);
            assert new SkillNotebookData().accept(local, a) == null;
        }
    }

    public static void main(String[] args) {
        format();
        smelting();
        ports();
        chamber();
        System.out.println("PASS skillcard policy: versions, bounded card, separate saves, proof tiers, NBT, rotation and revocation");
    }
}
