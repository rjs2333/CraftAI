package longlong.worksite;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.serialization.JsonOps;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.server.Bootstrap;
import static longlong.worksite.CommissionBook.*;

/** Actual Minecraft bootstrap, command/component codecs, base receipts and NBT; no test world is started. */
public final class CommissionNativeTest {
    private static final UUID OWNER = new UUID(17, 42), CUSTOMER = new UUID(44, 19);
    private static final String WORLD = "minecraft:overworld";
    private static final Resident LOCAL = new Resident("minecraft:toolsmith", true, Place.MEETING);
    private static final Spot SPOT = new Spot(Place.MEETING, new BlockPos(7241, 70, -3164), "minecraft:stone");

    public static void main(String[] args) throws ReflectiveOperationException {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        commands();
        story();
        rejectStaleEvidence();
        siteGeneration();
        busyShop();
        retention();
        System.out.println("PASS CommissionNativeTest: commands, wire, inspection gate, site generation, 96 intervening receipts, reload, expiry, notes, summary");
    }

    private static void commands() {
        var dispatcher = new CommandDispatcher<CommandSourceStack>();
        var root = dispatcher.register(Commands.literal("craftai").then(Commission.command()));
        dispatcher.register(Commands.literal("ourscraft").redirect(root));
        for (String sub : List.of("", "status", "offer", "accept 1", "decline 1", "cancel", "cancel 2", "deliver 2",
                "leave 3", "note 2", "notes")) {
            var parsed = dispatcher.parse(("craftai commission " + sub).strip(), null);
            assert parsed.getContext().getCommand() != null && !parsed.getReader().canRead() : sub;
        }
        assert !dispatcher.parse("ourscraft commission", null).getReader().canRead();
        for (String bad : List.of("accept", "decline 0", "deliver -1", "open", "leave 1 someone", "note 0")) {
            var parsed = dispatcher.parse("craftai commission " + bad, null);
            assert parsed.getContext().getCommand() == null || parsed.getReader().canRead() : bad;
        }
        var link = Commission.link("deliver", "commission deliver 9");
        var json = ComponentSerialization.CODEC.encodeStart(JsonOps.INSTANCE, link).getOrThrow();
        var click = ComponentSerialization.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow().getStyle().getClickEvent();
        assert click.getValue().equals("/craftai commission deliver 9") && click.getAction() == ClickEvent.Action.RUN_COMMAND;
        assert Commission.link("open", "base open").getStyle().getClickEvent().getAction() == ClickEvent.Action.SUGGEST_COMMAND;
    }

    private static BaseBook shop() {
        var b = new BaseBook();
        b.grant = new UUID(19, 39);
        b.goods = SPOT.pos().north();
        b.till = SPOT.pos().west();
        b.road = SPOT.pos().south(2);
        b.along = Direction.SOUTH;
        b.dimension = WORLD;
        b.product = "minecraft:paper";
        b.price = 24;
        b.siteVersion = 2;
        return b;
    }

    private static void redraw(BaseBook b) {
        b.siteVersion++;
        b.roadReceipts.clear();
        b.lampMask = 0;
        b.inspected = false;
    }

    private static void lamp(BaseBook b) {
        b.lampMask |= 1 << b.lamps();
        b.record(1, "lamp", "minecraft:torch", 1, 0, "");
    }

    private static void inspect(BaseBook b) {
        b.inspected = true;
        b.record(1, "inspect", "minecraft:torch", 3, 0, "");
    }

    private static void sale(BaseBook b) {
        b.record(1, "trade", "minecraft:iron_ingot", 4, 1, "private:never_in_a_summary");
    }

    private static String summary(CommissionBook book, BaseBook b, long t, String dimension) {
        String text = Commission.describe(book, b, t, dimension);
        assert !text.isBlank() && text.length() <= 160 && !text.contains("|") && !text.contains("\n");
        for (String value : List.of("7241", "3164", "toolsmith", "private", "minecraft", CUSTOMER.toString(),
                OWNER.toString(), "uuid", "never_in_a_summary")) assert !text.contains(value) : text;
        return text;
    }

    private static CommissionBook restore(CommissionBook book) {
        var data = book.save(new CompoundTag(), null);
        var copy = load(data, OWNER);
        assert copy.readable() && !copy.isDirty() && Objects.equals(copy.current(), book.current());
        assert copy.notes().equals(book.notes());
        return copy;
    }

    private static void story() {
        var b = shop();
        assert CommissionSite.near(b, SPOT.pos()) && !CommissionSite.near(b, SPOT.pos().above(4))
                && !CommissionSite.near(b, SPOT.pos().west(6));
        var book = new CommissionBook(OWNER);
        assert book.firstVisit() && summary(book, b, 0, WORLD).contains("没有");
        var first = book.offer(CUSTOMER, LOCAL, SPOT, b, 20, 4);
        assert !book.awaitingLamps(b, 25);
        assert first.left(20 + INVITE - 1) == 1 && first.left(20 + INVITE) == 0 && first.left(19) == 0;
        assert summary(book, b, 25, WORLD).contains("还没接下");
        assert book.offer(OWNER, LOCAL, SPOT, b, 26, 1) == null;
        book.close();
        assert !book.awaitingLamps(b, 30);
        book = restore(book);
        assert !book.firstVisit() && book.current() == null;
        var proposed = book.offer(CUSTOMER, LOCAL, SPOT, b, 100, 5);
        assert proposed.id() == first.id() + 1 && !proposed.accepted() && proof(proposed, b) == null;
        book = restore(book);
        sale(b);
        book.accept(b, 140, 3);
        var order = book.current();
        assert order.after() == 1 && order.dark() == 3 && order.left(140 + TERM - 1) == 1;
        assert summary(book, null, 150, "minecraft:the_nether").contains("所在的世界");
        assert summary(book, b, 140 + TERM, WORLD).contains("过期");
        assert book.awaitingLamps(b, 140 + TERM - 1) && !book.awaitingLamps(b, 140 + TERM);
        assert !book.awaitingLamps(b, 139);
        assert summary(book, b, 160, WORLD).contains("0盏");
        lamp(b);
        sale(b);
        lamp(b);
        book = restore(book);
        assert summary(book, b, 260, WORLD).contains("2盏");
        assert book.awaitingLamps(b, 260) && !b.inspected;
        assert proof(order, b).lamps().equals(List.of(2L, 4L));
        lamp(b);
        assert !book.awaitingLamps(b, 300);
        assert !proof(order, b).inspected() && summary(book, b, 300, WORLD).contains("检查通行");
        inspect(b);
        sale(b);
        assert summary(book, b, 305, WORLD).contains("验收回执");
        var proof = proof(order, b);
        assert proof.lamps().equals(List.of(2L, 4L, 5L)) && proof.inspection() == 6;
        var note = book.finish(1, true, 11, proof);
        assert note.byHand() && note.dark() == 3 && note.light() == 11 && note.resident().regular();
        book = restore(book);
        assert summary(book, b, 310, WORLD).contains("感谢笺");
        var data = book.save(new CompoundTag(), null);
        assert !data.contains("current") && !data.toString().contains("villager") && !data.toString().contains("pos");
        assert !load(data, CUSTOMER).readable();
        data.getList("notes", Tag.TAG_COMPOUND).getCompound(0).putLong("inspection", 2);
        assert !load(data, OWNER).readable();
        assert book.offer(CUSTOMER, LOCAL, SPOT, shop(), 320, 1) == null; // base journal rolled back
    }

    private static void rejectStaleEvidence() {
        var b = shop();
        lamp(b); lamp(b); lamp(b); inspect(b);
        var stale = b.roadReceipts.getFirst();
        redraw(b);
        var book = new CommissionBook(OWNER);
        book.offer(CUSTOMER, LOCAL, SPOT, b, 1, 5);
        book.accept(b, 42, 2);
        var r = book.current();
        assert proof(r, b).lamps().isEmpty() && !proof(r, b).inspected();
        b.roadReceipts.addLast(stale);
        b.lampMask = 1;
        assert proof(r, b) == null;
        b.roadReceipts.clear();
        var data = book.save(new CompoundTag(), null);
        data.getCompound("current").remove("after");
        assert !load(data, OWNER).readable();
        b.lampMask = 7;
        b.inspected = true;
        assert proof(r, b) == null; // flags on their own are not evidence
        b.lampMask = 0;
        inspect(b);
        assert proof(r, b) == null; // three hand-placed torches and an inspection
        redraw(b);
        book.close();
        book.offer(CUSTOMER, LOCAL, SPOT, b, 50, 4);
        book.accept(b, 51, 4);
        r = book.current();
        lamp(b); lamp(b); lamp(b); inspect(b);
        assert proof(r, b).inspected();
        b.road = b.road.east();
        assert proof(r, b) == null && summary(book, b, 70, WORLD).contains("已变");
        b.road = r.road().start();
        b.along = Direction.EAST;
        assert proof(r, b) == null;
        b.along = Direction.SOUTH;
        b.grant = CUSTOMER;
        assert proof(r, b) == null && !book.awaitingLamps(b, 80);
        b.grant = r.road().grant();
        b.dimension = "minecraft:the_nether";
        assert proof(r, b) == null;
        b.dimension = WORLD;
        assert proof(r, b).inspected();
        var last = b.roadReceipts.removeLast();
        assert proof(r, b) == null && summary(book, b, 90, WORLD).contains("不齐");
        b.roadReceipts.addFirst(last);
        assert proof(r, b) == null; // inspection before lamps
        b.roadReceipts.removeFirst();
        b.roadReceipts.addLast(last);
        b.serial--;
        assert proof(r, b) == null; // future receipt
        b.serial++;
        var first = b.roadReceipts.removeFirst();
        b.roadReceipts.addFirst(b.roadReceipts.getFirst());
        assert proof(r, b) == null; // duplicate sequence number
        b.roadReceipts.removeFirst();
        b.roadReceipts.addFirst(new BaseBook.Receipt(first.number(), 1, "lamp", "minecraft:torch", 2, 0, ""));
        assert proof(r, b) == null;
    }

    private static void siteGeneration() {
        var b = shop();
        var book = new CommissionBook(OWNER);
        book.offer(CUSTOMER, LOCAL, SPOT, b, 10, 3);
        book.accept(b, 20, 3);
        var old = book.save(new CompoundTag(), null);
        old.getCompound("current").remove("siteVersion");
        assert !load(old, OWNER).readable();
        old.putInt("version", 1);
        var legacy = load(old, OWNER);
        assert legacy.readable() && !legacy.current().road().matches(b);
        var till = b.till;
        b.till = till.east(2);
        b.siteVersion++;
        assert !book.awaitingLamps(b, 30);
        lamp(b); lamp(b); lamp(b); inspect(b);
        b.till = till;
        b.siteVersion++;
        book = restore(book);
        assert proof(book.current(), b) == null && summary(book, b, 40, WORLD).contains("已变");
        book.close();
        redraw(b);
        book.offer(CUSTOMER, LOCAL, SPOT, b, 50, 3);
        book.accept(b, 60, 3);
        assert book.awaitingLamps(b, 61);
        redraw(b); // identical road and coordinates, different grant generation
        assert !book.awaitingLamps(b, 62) && proof(book.current(), b) == null;
    }

    private static void busyShop() throws ReflectiveOperationException {
        var b = shop();
        var book = new CommissionBook(OWNER);
        book.offer(CUSTOMER, LOCAL, SPOT, b, 10, 2);
        book.accept(b, 20, 2);
        for (int i = 0; i < 32; i++) b.record(1, "made", "minecraft:paper", 3, 0, "minecraft:paper");
        lamp(b); lamp(b);
        for (int i = 0; i < 32; i++) sale(b);
        assert book.awaitingLamps(b, 4000) && proof(book.current(), b).lamps().equals(List.of(33L, 34L));
        lamp(b);
        assert !book.awaitingLamps(b, 4100);
        inspect(b);
        for (int i = 0; i < 32; i++) sale(b);
        var read = BaseBook.class.getDeclaredMethod("load", CompoundTag.class, HolderLookup.Provider.class);
        read.setAccessible(true);
        b = (BaseBook) read.invoke(null, b.save(new CompoundTag(), null), null);
        book = restore(book);
        assert b.receipts.size() == 32 && b.receipts.getFirst().number() == 69 && b.roadReceipts.size() == 4;
        var proof = proof(book.current(), b);
        assert proof.lamps().equals(List.of(33L, 34L, 67L)) && proof.inspection() == 68;
        assert summary(book, b, 8000, WORLD).contains("验收回执");
        book.finish(1, true, 12, proof);
        assert restore(book).latest().proof().equals(proof);
    }

    private static void retention() {
        var book = new CommissionBook(OWNER);
        var b = shop();
        for (int i = 0; i < LIMIT + 2; i++) {
            redraw(b);
            b.road = b.road.east();
            book.offer(CUSTOMER, LOCAL, SPOT, b, 100 + i, 2);
            book.accept(b, 100 + i, 2);
            lamp(b); lamp(b); lamp(b); inspect(b);
            book.finish(4, false, 11, proof(book.current(), b));
        }
        book = restore(book);
        assert book.notes().size() == LIMIT && book.latest().id() == LIMIT + 2 && book.notes().getLast().id() == 3;
    }
}
