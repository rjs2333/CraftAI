package longlong.worksite;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import longlong.worksite.JournalItemsBook.Ref;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** The two tools navigate on the client. Only the local owner's server can issue or resolve a paper. */
public final class JournalItems {
    private JournalItems() {}

    private static final String PAPER = "ourscraft_paper";
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(WorkshopConfig.MOD_ID);
    public static final DeferredItem<Item> JOURNAL = item("journal");
    public static final DeferredItem<Item> FISH_MARKER = item("fish_marker");
    public static final DeferredItem<Item> WORKSHOP_ORDER = item("workshop_order");
    public static final DeferredItem<Item> PROMISE_LETTER = item("promise_letter");

    private static DeferredItem<Item> item(String id) {
        return ITEMS.registerItem(id, properties -> new Item(properties.stacksTo(1)) {
            @Override public void appendHoverText(ItemStack stack, TooltipContext context,
                                                  List<Component> tooltip, TooltipFlag flag) {
                tooltip.add(Component.translatable("craftai.journal.journalitem.hint." + id)
                        .withStyle(ChatFormatting.GRAY));
            }
        });
    }

    public static void register(IEventBus bus) {
        ITEMS.register(bus);
        bus.addListener(BuildCreativeModeTabContentsEvent.class, event -> {
            if (event.getTabKey().location().equals(ResourceLocation.withDefaultNamespace("tools_and_utilities"))) {
                event.accept(JOURNAL.get());
                event.accept(FISH_MARKER.get());
            }
        });
    }

    public enum Kind { ORDER, STORY, COMMISSION }

    private enum State {
        PREVIEW("preview"), ISSUED("issued"), ALREADY("already"), READ(null);

        final String notice;

        State(String notice) { this.notice = notice; }
    }

    private record Selection(MinecraftServer server, UUID owner, ResourceKey<Level> dimension, Ref ref) {
        boolean matches(ServerPlayer player) {
            return player.serverLevel().getServer() == server && owner.equals(player.getUUID())
                    && dimension.equals(player.serverLevel().dimension());
        }
    }

    /** Only a successful preview has a selection. Read results cannot be used to print another copy. */
    public static final class View {
        private final boolean ok;
        private final Component title;
        private final List<Component> lines;
        private final List<String> next;
        private final Selection selection;

        private View(boolean ok, Component title, List<Component> lines, List<String> next, Selection selection) {
            this.ok = ok;
            this.title = title;
            this.lines = List.copyOf(lines);
            this.next = List.copyOf(next);
            this.selection = selection;
        }

        public boolean ok() { return ok; }
        public Component title() { return title; }
        public List<Component> lines() { return lines; }
        public List<String> next() { return next; }

        public Component nextLabel(int index) {
            return JournalItemsPage.text("route." + switch (next.get(index)) {
                case "base status" -> "base";
                case "base ledger" -> "ledger";
                case "story status" -> "story";
                default -> "commission";
            });
        }
    }

    private static boolean allowed(ServerPlayer player) {
        return player != null && BaseOperations.allowed(player)
                && WorkshopConfig.enabled(WorkshopFeatures.Feature.MACHINES);
    }

    private static View problem(String key) {
        return new View(false, JournalItemsPage.text("unavailable"), List.of(JournalItemsPage.text(key)), List.of(), null);
    }

    private static Item paper(Kind kind) {
        return kind == Kind.ORDER ? WORKSHOP_ORDER.get() : PROMISE_LETTER.get();
    }

    private static View show(JournalItemsPage page, State state, Selection selection) {
        var lines = new ArrayList<>(page.lines());
        if (state.notice != null) lines.addFirst(JournalItemsPage.text(state.notice));
        return new View(state != State.ALREADY, paper(page.ref().kind()).getDescription(),
                lines, page.next(), selection);
    }

    /** Server thread only. COMMISSION defaults to the most recent completed village note. */
    public static View preview(ServerPlayer owner, Kind kind) {
        return preview(owner, kind, 0);
    }

    public static View previewCommission(ServerPlayer owner, int noteId) {
        if (noteId < 1) return problem("expired");
        return preview(owner, Kind.COMMISSION, noteId);
    }

    private static View preview(ServerPlayer owner, Kind kind, int noteId) {
        if (!allowed(owner)) return problem("denied");
        var page = JournalItemsPage.lookup(owner, kind, noteId, false);
        if (page.ref() == null) return problem(page.problem());
        var book = JournalItemsBook.get(owner, false);
        if (book != null) {
            if (!book.readable() || book.conflicts(page.ref())) return problem("damaged");
            if (book.issued(page.ref())) return show(page, State.ALREADY, null);
        }
        var selection = new Selection(owner.serverLevel().getServer(), owner.getUUID(),
                owner.serverLevel().dimension(), page.ref());
        return show(page, State.PREVIEW, selection);
    }

    /** Confirm the same preview, not a newly selected order or a different world's latest note. */
    public static View issue(ServerPlayer owner, View preview) {
        if (!allowed(owner)) return problem("denied");
        var requested = preview == null ? null : preview.selection;
        if (requested == null || !requested.matches(owner)) return problem("changed");
        var ref = requested.ref();
        var page = JournalItemsPage.lookup(owner, ref.kind(), noteId(ref), true);
        if (page.ref() == null) return problem(page.problem());
        if (!ref.equals(page.ref())) return problem("changed");
        var book = JournalItemsBook.get(owner, false);
        if (book != null) {
            if (!book.readable() || book.conflicts(ref)) return problem("damaged");
            if (book.issued(ref)) return show(page, State.ALREADY, null);
        }
        var inventory = owner.getInventory();
        int slot = inventory.getFreeSlot();
        if (slot < 0) return problem("full");
        if (book == null) book = JournalItemsBook.get(owner, true);
        if (!book.readable()) return problem("damaged");
        var item = new ItemStack(paper(ref.kind()));
        var data = new CompoundTag();
        var seal = book.issue(ref);
        if (seal == null) return problem("changed");
        data.put(PAPER, seal);
        item.set(DataComponents.CUSTOM_DATA, CustomData.of(data));
        inventory.setItem(slot, item);
        inventory.setChanged();
        owner.inventoryMenu.broadcastChanges();
        return show(page, State.ISSUED, null);
    }

    private static int noteId(Ref ref) {
        return ref.kind() == Kind.COMMISSION ? (int) ref.number() : 0;
    }

    /** expected is a detached copy of the main hand at the moment the client requested @paper. */
    public static View read(ServerPlayer owner, ItemStack expected) {
        if (!allowed(owner)) return problem("denied");
        var held = owner.getMainHandItem();
        if (expected == null || !ItemStack.matches(held, expected)
                || !held.is(WORKSHOP_ORDER.get()) && !held.is(PROMISE_LETTER.get())) return problem("moved");
        if (held.getCount() != 1) return problem("invalid");
        var data = held.get(DataComponents.CUSTOM_DATA);
        if (data == null) return problem("invalid");
        var tag = data.copyTag().getCompound(PAPER);
        if (!JournalItemsBook.valid(tag)) return problem("invalid");
        if (!owner.getUUID().equals(tag.getUUID("owner"))) return problem("foreign");
        var book = JournalItemsBook.get(owner, false);
        if (book == null) return problem("missing");
        if (!book.readable()) return problem("damaged");
        if (!book.sameWorld(tag)) return problem("world");
        Ref ref = book.resolve(tag);
        if (ref == null) return problem("expired");
        if (!held.is(paper(ref.kind()))) return problem("invalid");
        var page = JournalItemsPage.lookup(owner, ref.kind(), noteId(ref), true);
        if (page.ref() == null) return problem(page.problem());
        if (!ref.equals(page.ref())) return problem("expired");
        return show(page, State.READ, null);
    }
}
