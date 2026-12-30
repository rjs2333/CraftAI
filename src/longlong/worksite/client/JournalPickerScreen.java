package longlong.worksite.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import longlong.worksite.JournalPicker;
import longlong.worksite.JournalPicker.Choice;
import longlong.worksite.JournalPicker.Results;
import longlong.worksite.JournalPicker.State;
import longlong.worksite.JournalPicker.Stock;
import longlong.worksite.JournalPickerDraft;
import longlong.worksite.JournalPickerDraft.Mode;
import longlong.worksite.PantryView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringUtil;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** A journal form, never a container. The item tiles are buttons over registry icons, not inventory slots. */
public final class JournalPickerScreen extends Screen {
    private static final int INK = 0xFF392D20, TEAL = 0xFF1D6258, RUST = 0xFF983D24;
    private static final int PAPER = 0xFFFFF1CF, NIGHT = 0xFF1C3342, GOLD = 0xFFFFD584;
    private static final int BUTTON = 0xFFE5C58C, MUTED = 0xFFE8D9B9, CELL = 22;
    private enum Source { COMMON, BAG, ALL }
    private static BiConsumer<Screen, String> navigation;

    private final Screen parent;
    private final BiConsumer<Screen, String> visit;
    private final JournalPicker context;
    private final JournalPickerDraft draft;
    private final boolean byNumber;
    private final ItemStack cover;
    private final JournalPickerCatalog catalog = new JournalPickerCatalog();
    private final List<Tile> cells = new ArrayList<>(), goals = new ArrayList<>();
    private final List<Action> tabs = new ArrayList<>(), increments = new ArrayList<>();
    private Source source = Source.COMMON;
    private CompletableFuture<Results<Stock>> bagRead;
    private CompletableFuture<Results<Choice>> recipeRead;
    private ResourceLocation requested, checkedId;
    private Results<Stock> bag;
    private Results<Choice> recipes;
    private ResourceLocation preferredRecipe;
    private String query = "";
    private int page, option;
    private boolean full, leaving, rejectedPaste;

    private int left, top, right, bottom, gridTop, gridBottom, mouseX, mouseY;
    private Action previous, next, earlier, later, clear, erase, remove, submit, summary, check;
    private EditBox search, quantity;
    private ItemStack selected = ItemStack.EMPTY;
    private List<Component> tooltip;

    public static void register(BiConsumer<Screen, String> visit) {
        navigation = Objects.requireNonNull(visit);
    }

    static boolean connected() { return navigation != null; }

    static void fromPantry(Screen parent, String mode) {
        if (connected()) open(parent, mode, navigation);
    }

    static void ideas(Screen parent, boolean chest) {
        if (connected()) navigation.accept(parent, chest ? "pantry chest" : "pantry ideas");
    }

    public static void open(Screen parent, String mode, BiConsumer<Screen, String> visit) {
        var mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        if (mc.player == null || mc.level == null) return;
        if (server == null || server.isPublished() || !mc.player.isAlive() || mc.player.isSpectator()) {
            mc.player.displayClientMessage(text("local"), true);
            return;
        }
        // Replacing an inventory screen while carrying a stack can return or drop it.
        if (!mc.player.containerMenu.getCarried().isEmpty()) {
            mc.player.displayClientMessage(text("cursor"), true);
            return;
        }
        var context = new JournalPicker(server, mc.player.getUUID(), mc.level.dimension());
        mc.setScreen(new JournalPickerScreen(parent, mode, visit, context, false));
    }

    private JournalPickerScreen(Screen parent, String mode, BiConsumer<Screen, String> visit, JournalPicker context,
                                boolean byNumber) {
        super(text(byNumber ? "title.number" : "title." + mode));
        this.parent = parent;
        this.visit = Objects.requireNonNull(visit);
        this.context = context;
        this.byNumber = byNumber;
        draft = new JournalPickerDraft(mode);
        if (draft.mode() == Mode.STALL) source = Source.ALL;
        cover = new ItemStack(switch (draft.mode()) {
            case RECIPE -> Items.BOOK;
            case BAG -> Items.SPYGLASS;
            case PLAN -> Items.CRAFTING_TABLE;
            case CHEST -> Items.CHEST;
            case QUOTE -> Items.REDSTONE;
            case STALL -> Items.EMERALD;
        });
    }

    static Component text(String key, Object... args) {
        return Component.translatable("craftai.journal.picker." + key, args);
    }

    private boolean valid() {
        return minecraft.screen == this && minecraft.getSingleplayerServer() == context.server()
                && !context.server().isPublished() && minecraft.player != null && minecraft.player.isAlive()
                && !minecraft.player.isSpectator() && minecraft.player.getUUID().equals(context.owner())
                && minecraft.level != null && minecraft.level.dimension().equals(context.dimension());
    }

    @Override public void onClose() { minecraft.setScreen(valid() ? parent : null); }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void renderBackground(GuiGraphics g, int x, int y, float time) {}

    @Override public void removed() {
        // A completion has no callback into the UI. Discard old reads and refresh when returning.
        bagRead = null;
        recipeRead = null;
        requested = null;
        bag = null;
        recipes = null;
        super.removed();
    }

    @Override protected void init() {
        leaving = false;
        int w = Math.min(460, width - 12), h = Math.min(290, height - 12);
        left = (width - w) / 2;
        top = (height - h) / 2;
        right = left + w;
        bottom = top + h;
        cells.clear();
        goals.clear();
        tabs.clear();
        increments.clear();
        add(right - 24, top + 4, 17, 17, Component.literal("×"), this::onClose);
        if (byNumber) numberField(w);
        else catalogFields(w, h);
        footer(w);
        if (byNumber) draft.clear();
        else {
            if (source == Source.BAG && bag == null && bagRead == null) readBag();
            grid();
        }
        selection();
    }

    private void numberField(int w) {
        int y = (top + bottom - 66) / 2 - 10;
        search = addRenderableWidget(new EditBox(font, left + 13, y, w - 98, 20, text("number")) {
            @Override public void insertText(String value) {
                // Vanilla silently removes control characters. Never turn a malformed paste into a valid ID.
                if (value.length() > JournalPickerDraft.MAX_RECIPE_ID || !StringUtil.filterText(value).equals(value)) {
                    setValue("");
                    rejectedPaste = true;
                    return;
                }
                super.insertText(value);
            }
        });
        // One extra character ensures a truncated overlong edit still fails validation.
        search.setMaxLength(JournalPickerDraft.MAX_RECIPE_ID + 1);
        search.setHint(Component.literal("minecraft:oak_sign"));
        search.setValue(query);
        search.setResponder(value -> {
            // EditBox also calls its responder when the cursor moves without changing the value.
            if (value.equals(query)) return;
            query = value;
            rejectedPaste = false;
            checkedId = null;
            draft.clear();
            selection();
        });
        check = add(right - 80, y, 67, 20, text("check"), this::checkNumber);
        setInitialFocus(search);
    }

    private void checkNumber() {
        checkedId = JournalPickerDraft.recipeId(query);
        draft.clear();
        selection();
    }

    private void catalogFields(int w, int h) {
        if (draft.mode() == Mode.RECIPE) {
            add(right - 107, top + 4, 79, 17, text("number"), () -> {
                if (valid()) minecraft.setScreen(new JournalPickerScreen(this, "recipe", visit, context, true));
            });
        }
        int tabWidth = Math.min(57, (w - 164) / 3);
        int tabX = right - 9 - 3 * (tabWidth + 3) + 3;
        search = addRenderableWidget(new EditBox(font, left + 9, top + 29, tabX - left - 34, 18, text("search")));
        search.setMaxLength(128);
        search.setHint(text("search"));
        search.setValue(query);
        search.setResponder(this::search);
        erase = add(tabX - 22, top + 29, 18, 18, Component.literal("×"), () -> {
            search.setValue("");
            setFocused(search);
        });
        for (var section : Source.values()) {
            var label = switch (section) {
                case COMMON -> text("common");
                case BAG -> text("bag");
                case ALL -> text("all");
            };
            tabs.add(add(tabX, top + 29, tabWidth, 18, label, () -> browse(section)));
            tabX += tabWidth + 3;
        }

        int columns = Math.max(1, (w - 18) / CELL);
        int rows = Math.max(1, (h - 159) / CELL);
        int start = left + (w - columns * CELL) / 2;
        gridTop = top + 52 + (h - 159 - rows * CELL) / 2;
        gridBottom = gridTop + rows * CELL;
        for (int i = 0; i < columns * rows; i++) {
            cells.add(addRenderableWidget(new Tile(start + i % columns * CELL,
                    gridTop + i / columns * CELL, CELL - 2, false)));
        }
        previous = add(left + 9, bottom - 106, 18, 16, Component.literal("<"), () -> turn(-1));
        next = add(left + 91, bottom - 106, 18, 16, Component.literal(">"), () -> turn(1));
    }

    private void footer(int w) {
        int y = bottom - 85;
        if (draft.mode() == Mode.RECIPE) {
            earlier = add(right - 109, y, 18, 20, Component.literal("<"), () -> alternative(-1));
            later = add(right - 27, y, 18, 20, Component.literal(">"), () -> alternative(1));
        } else if (draft.mode() != Mode.STALL) {
            increments.add(add(right - 185, y, 19, 20, Component.literal("−"), () -> adjust(-1)));
            quantity = addRenderableWidget(new EditBox(font, right - 163, y, 62, 20, text("quantity")));
            quantity.setMaxLength(64);
            quantity.setFilter(value -> value.chars().allMatch(c -> c >= '0' && c <= '9'));
            quantity.setValue(draft.number());
            quantity.setResponder(value -> {
                draft.number(value);
                full = false;
                controls();
            });
            increments.add(add(right - 98, y, 19, 20, Component.literal("+"), () -> adjust(1)));
            increments.add(add(right - 76, y, 28, 20, Component.literal("+8"), () -> adjust(8)));
            increments.add(add(right - 45, y, 36, 20, Component.literal("+64"), () -> adjust(64)));
        }
        if (draft.multiple()) {
            int stride = (w - 15) / JournalPickerDraft.SLOTS;
            for (int i = 0; i < JournalPickerDraft.SLOTS; i++)
                goals.add(addRenderableWidget(new Tile(left + 9 + i * stride, bottom - 58, stride - 3, true)));
        }
        int button = Math.min(70, (w - 128) / 3);
        add(left + 9, bottom - 27, button, 19, byNumber ? CommonComponents.GUI_BACK : CommonComponents.GUI_CANCEL,
                this::onClose);
        clear = add(left + 12 + button, bottom - 27, button, 19, text("clear"), this::clear);
        if (draft.mode() == Mode.RECIPE) summary = add(left + 15 + button * 2, bottom - 27, button, 19,
                text("summary"), () -> submit(draft.summary(choice())));
        if (draft.multiple()) remove = add(left + 15 + button * 2, bottom - 27, button, 19, text("remove"), () -> {
            draft.remove();
            selection();
        });
        var confirm = switch (draft.mode()) {
            case RECIPE -> PantryView.text("recipe_button");
            case PLAN, CHEST -> PantryView.text("plan_button");
            case BAG -> text("count");
            case QUOTE -> text("quote");
            case STALL -> text("stall_next");
        };
        submit = add(right - 101, bottom - 27, 92, 19, confirm, () -> submit(draft.route(choice())));
        submit.primary = true;
    }

    private void search(String value) {
        if (value.equals(query)) return;
        query = value;
        if (!value.isEmpty()) {
            source = Source.ALL;
            bag = null;
            bagRead = null;
        }
        catalog.filter(value);
        page = 0;
        grid();
    }

    private void browse(Source section) {
        source = section;
        page = 0;
        bag = null;
        bagRead = null;
        if (section == Source.BAG) readBag();
        if (!query.isEmpty()) search.setValue("");
        else grid();
    }

    private void readBag() {
        bagRead = context.server().submit(context::bag).exceptionally(error -> Results.failed());
    }

    @Override public void tick() {
        if (!valid()) {
            onClose();
            return;
        }
        if (source == Source.ALL && catalog.indexing()) {
            int before = catalog.size();
            catalog.advance(minecraft.level.enabledFeatures(), draft.mode() == Mode.STALL);
            if (before != catalog.size()) grid();
        }
        if (bagRead != null && bagRead.isDone()) {
            bag = bagRead.join();
            bagRead = null;
            if (draft.mode() == Mode.STALL) {
                var enabled = minecraft.level.enabledFeatures();
                bag = new Results<>(bag.state(), bag.rows().stream()
                        .filter(row -> JournalPickerDraft.stallItem(row.item())
                                && BuiltInRegistries.ITEM.get(row.item()).isEnabled(enabled)).toList());
            }
            grid();
        }
        if (draft.mode() == Mode.RECIPE) updateRecipes();
    }

    private void updateRecipes() {
        // Keep at most one server scan in flight, even when browsing quickly through many products.
        var id = byNumber ? checkedId : draft.selected();
        if (recipeRead != null) {
            if (!recipeRead.isDone()) return;
            if (requested != null && requested.equals(id)) {
                recipes = recipeRead.join();
                for (int i = 0; i < choices(); i++) {
                    if (recipes.rows().get(i).recipe().equals(preferredRecipe)) option = i;
                }
                if (byNumber && choice() != null) {
                    draft.select(choice().product());
                    selected = new ItemStack(BuiltInRegistries.ITEM.get(choice().product()));
                }
                controls();
            }
            recipeRead = null;
            requested = null;
        }
        if (id == null || recipes != null) return;
        requested = id;
        var session = context;
        boolean exact = byNumber;
        recipeRead = session.server().submit(() -> exact ? session.lookup(id) : session.recipes(id))
                .exceptionally(error -> Results.failed());
    }

    private int size() {
        return switch (source) {
            case COMMON -> JournalPickerCatalog.COMMON.size();
            case BAG -> bag == null ? 0 : bag.rows().size();
            case ALL -> catalog.size();
        };
    }

    private int pages() { return Math.max(1, Math.ceilDiv(size(), cells.size())); }

    private void grid() {
        page = Math.min(page, pages() - 1);
        for (int i = 0; i < cells.size(); i++) {
            var tile = cells.get(i);
            int index = page * cells.size() + i;
            if (index >= size()) tile.hide();
            else switch (source) {
                case COMMON -> tile.show(JournalPickerCatalog.COMMON.get(index), 0);
                case ALL -> tile.show(catalog.item(index), 0);
                case BAG -> {
                    var row = bag.rows().get(index);
                    tile.show(BuiltInRegistries.ITEM.get(row.item()), row.count());
                }
            }
        }
        for (var section : Source.values()) tabs.get(section.ordinal()).chosen = source == section;
        previous.active = page > 0;
        next.active = page + 1 < pages();
        erase.active = !query.isEmpty();
        clear.active = draft.selected() != null || !query.isEmpty();
    }

    private void turn(int delta) {
        page = Math.clamp(page + delta, 0, pages() - 1);
        grid();
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (!byNumber && x >= left && x < right && y >= gridTop && y < gridBottom && vertical != 0) {
            turn(vertical > 0 ? -1 : 1);
            return true;
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        boolean replace = quantity != null && !quantity.isFocused() && quantity.isMouseOver(x, y);
        boolean handled = super.mouseClicked(x, y, button);
        if (replace && quantity.isFocused()) {
            quantity.setCursorPosition(quantity.getValue().length());
            quantity.setHighlightPos(0);
        }
        return handled;
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == 257 || key == 335) {
            if (search.isFocused()) {
                if (byNumber) {
                    if (submit.active) setFocused(submit);
                    else if (check.active) checkNumber();
                } else if (cells.getFirst().visible) setFocused(cells.getFirst());
                return true;
            }
            if (quantity != null && quantity.isFocused()) {
                if (submit.active) setFocused(submit);
                return true;
            }
        }
        return super.keyPressed(key, scan, modifiers);
    }

    private void selection() {
        full = false;
        var id = draft.selected();
        selected = id == null ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.get(id));
        if (quantity != null) quantity.setValue(draft.number());
        if (draft.multiple()) {
            var list = draft.items();
            for (int i = 0; i < goals.size(); i++) {
                if (i < list.size()) goals.get(i).show(BuiltInRegistries.ITEM.get(list.get(i)), 0);
                else goals.get(i).hide();
            }
        }
        if (draft.mode() == Mode.RECIPE) {
            option = 0;
            recipes = null;
            requested = null;
        }
        controls();
    }

    private void clear() {
        if (byNumber) {
            search.setValue("");
            setFocused(search);
            return;
        }
        draft.clear();
        preferredRecipe = null;
        browse(draft.mode() == Mode.STALL ? Source.ALL : Source.COMMON);
        selection();
    }

    private void adjust(int delta) {
        draft.adjust(delta);
        quantity.setValue(draft.number());
    }

    private int choices() { return recipes == null ? 0 : recipes.rows().size(); }
    private Choice choice() { return choices() == 0 ? null : recipes.rows().get(option); }

    private void alternative(int delta) {
        option = Math.floorMod(option + delta, choices());
        preferredRecipe = choice().recipe();
        controls();
    }

    private void controls() {
        boolean picked = draft.selected() != null;
        clear.active = picked || !query.isEmpty();
        if (remove != null) remove.active = picked;
        if (quantity != null) {
            int count = draft.amount(draft.selected());
            quantity.active = picked;
            quantity.setEditable(picked);
            quantity.setTextColor(count == 0 || count > draft.capacity() ? 0xFFFF9787 : PAPER);
            for (var button : increments) button.active = picked
                    && (button == increments.getFirst() ? count > 1 : count < draft.capacity());
        } else if (earlier != null) {
            earlier.visible = earlier.active = later.visible = later.active = choices() > 1;
        }
        if (byNumber) check.active = !leaving && JournalPickerDraft.recipeId(query) != null
                && (checkedId == null || recipes != null);
        submit.active = !full && !leaving && draft.route(choice()) != null;
        if (summary != null) summary.active = submit.active;
    }

    private void submit(String path) {
        if (!valid() || leaving || full || path == null) return;
        leaving = true;
        submit.active = false;
        if (summary != null) summary.active = false;
        visit.accept(this, path);
    }

    @Override public void render(GuiGraphics g, int x, int y, float time) {
        mouseX = x;
        mouseY = y;
        tooltip = null;
        int w = right - left;
        g.fill(0, 0, width, height, 0x72080F1F);
        g.fill(left - 2, top - 2, right + 2, bottom + 2, 0xFF101D29);
        g.fill(left, top, right, bottom, PAPER);
        g.fill(left, top, right, top + 25, NIGHT);
        g.renderItem(cover, left + 8, top + 4);
        boolean headerAction = draft.multiple() || draft.mode() == Mode.RECIPE && !byNumber;
        line(g, title, left + 30, top + 9, w - (headerAction ? 141 : 60), GOLD, false);
        if (draft.multiple()) {
            int used = draft.rows();
            line(g, text("rows", used, JournalPickerDraft.SLOTS), right - 107, top + 9, 79,
                    used > JournalPickerDraft.SLOTS ? 0xFFFFA28C : 0xFFCEF0E0, true);
        }
        if (byNumber) numberPanel(g, w);
        else catalogPanel(g, w);
        details(g, w);
        super.render(g, x, y, time);
        if (tooltip != null) g.renderComponentTooltip(font, tooltip, x, y);
    }

    private void numberPanel(GuiGraphics g, int w) {
        g.fill(left + 6, top + 30, right - 6, bottom - 94, 0xFFF1D9A8);
        int y = search.getY();
        line(g, text("number_help"), left + 13, y - 23, w - 26, INK, false);
        boolean invalid = rejectedPaste || !query.isEmpty() && JournalPickerDraft.recipeId(query) == null;
        var status = invalid ? text("number_bad") : checkedId == null ? text("number_hint")
                : recipes == null ? text("loading") : choice() == null ? text("number_retry")
                : text("verified", choice().recipe().toString());
        line(g, status, left + 13, y + 32, w - 26, invalid ? RUST : TEAL, false);
    }

    private void catalogPanel(GuiGraphics g, int w) {
        g.fill(left + 6, gridTop - 2, right - 6, gridBottom, 0xFFF1D9A8);
        if (size() == 0) {
            var message = switch (source) {
                case COMMON -> text("choose");
                case ALL -> text(catalog.indexing() ? "index" : "no_items");
                case BAG -> bag == null ? text("loading")
                        : text(switch (bag.state()) {
                            case DENIED -> "bag_disabled";
                            case FAILED -> "retry";
                            default -> "bag_empty";
                        });
            };
            line(g, message, left + 10, (gridTop + gridBottom) / 2 - 5, w - 20, INK, true);
        }
        line(g, fraction(page, pages()), left + 28, bottom - 102, 62, INK, true);
        line(g, hint(), left + 116, bottom - 102, w - 125, full || draft.invalid() ? RUST : TEAL, false);
    }

    private void details(GuiGraphics g, int w) {
        g.fill(left + 6, bottom - 89, right - 6, bottom - 61, 0xFFF4DFB3);
        int end = quantity != null ? right - 190 : choices() > 1 ? right - 114 : right - 9;
        if (selected.isEmpty()) line(g, text(byNumber ? "result" : "choose"),
                left + 11, bottom - 79, end - left - 11, INK, false);
        else {
            g.renderItem(selected, left + 10, bottom - 83);
            line(g, selected.getHoverName(), left + 31, bottom - 79, end - left - 31, INK, false);
            if (over(left + 8, bottom - 87, end - left - 8, 24))
                tooltip = List.of(selected.getHoverName(), Component.literal(draft.selected().toString()));
        }
        if (choices() > 1) line(g, fraction(option, choices()), right - 90, bottom - 79, 62, TEAL, true);
        if (draft.multiple() && !selected.isEmpty()) {
            int spare = JournalPickerDraft.SLOTS - draft.rows();
            for (var tile : goals) if (!tile.visible && spare > 0) {
                int tx = tile.getX();
                g.fill(tx, bottom - 58, tx + tile.getWidth(), bottom - 38, MUTED);
                spare--;
            }
        } else {
            var note = switch (draft.mode()) {
                case RECIPE -> recipeNote();
                case PLAN, CHEST -> text("multi");
                case BAG -> text("stock_note");
                case QUOTE -> text("quote_note");
                case STALL -> text("stall_note");
            };
            boolean missing = recipes != null && choices() == 0;
            line(g, note, left + 10, bottom - 52, w - 20, missing ? RUST : TEAL, false);
            if (choice() != null && over(left + 8, bottom - 60, w - 16, 23))
                tooltip = List.of(note, Component.literal(choice().recipe().toString()));
        }
    }

    private Component hint() {
        if (full) return text("full");
        if (draft.multiple() && draft.rows() > JournalPickerDraft.SLOTS) return text("overflow");
        if (draft.invalid()) return text("range_error", draft.capacity());
        if (source == Source.ALL && catalog.indexing()) return text("index");
        if (draft.mode() == Mode.STALL) return text("stall_hint");
        if (draft.mode() == Mode.RECIPE) {
            if (recipes != null && recipes.state() == State.LIMITED) return text("partial");
            return text(choices() > 1 ? "switch" : "product");
        }
        return text(switch (draft.mode()) {
            case CHEST -> "chest_range";
            case PLAN -> "plan_range";
            default -> "range";
        }, draft.capacity());
    }

    private Component recipeNote() {
        if (byNumber && recipes == null) return text("number_note");
        if (!byNumber && selected.isEmpty()) return text("recipe_note");
        if (recipes == null) return text("loading");
        if (choice() == null) return text(switch (recipes.state()) {
            case DENIED -> "recipes_disabled";
            case FAILED -> "retry";
            case LIMITED -> byNumber ? "number_missing" : "incomplete";
            case READY -> byNumber ? "number_missing" : "no_recipe";
        });
        var route = choice();
        var label = Component.empty().append(route.method()).append(" ×" + route.amount());
        if (!route.samples().isEmpty()) {
            label.append("   ").append(text("sample"));
            for (var id : route.samples()) {
                if (!id.equals(route.samples().getFirst())) label.append(" + ");
                label.append(BuiltInRegistries.ITEM.get(id).getDescription());
            }
        }
        return label;
    }

    private static Component fraction(int index, int total) {
        return Component.literal((index + 1) + "/" + total);
    }

    private boolean over(int x, int y, int w, int h) {
        return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
    }

    private void line(GuiGraphics g, Component label, int x, int y, int width, int color, boolean center) {
        String value = label.getString();
        if (font.width(value) > width) {
            value = font.plainSubstrByWidth(value, Math.max(1, width - font.width("…"))) + "…";
            if (over(x, y - 3, width, 14)) tooltip = List.of(label);
        }
        if (center) x += (width - font.width(value)) / 2;
        g.drawString(font, value, x, y, color, false);
    }

    private Action add(int x, int y, int w, int h, Component label, Runnable action) {
        return addRenderableWidget(new Action(x, y, w, h, label, action));
    }

    private final class Action extends AbstractButton {
        private final Runnable action;
        private boolean primary, chosen;

        Action(int x, int y, int w, int h, Component label, Runnable action) {
            super(x, y, w, h, label);
            this.action = action;
        }

        @Override public void onPress() { action.run(); }
        @Override protected void updateWidgetNarration(NarrationElementOutput out) { defaultButtonNarrationText(out); }

        @Override protected void renderWidget(GuiGraphics g, int mx, int my, float time) {
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            int background = !active ? MUTED : isHoveredOrFocused() ? NIGHT : primary || chosen ? TEAL : BUTTON;
            int foreground = !active ? 0xFF776750 : isHoveredOrFocused() || primary || chosen ? PAPER : INK;
            g.fill(x, y, x + w, y + h, background);
            if (chosen) g.fill(x + 3, y + h - 2, x + w - 3, y + h, GOLD);
            line(g, getMessage(), x + 2, y + (h - 8) / 2, w - 4, foreground, true);
        }
    }

    private final class Tile extends AbstractButton {
        private final boolean goal;
        private ItemStack icon = ItemStack.EMPTY;
        private ResourceLocation id;
        private long stock;

        Tile(int x, int y, int w, boolean goal) {
            super(x, y, w, 20, Component.empty());
            this.goal = goal;
        }

        void hide() {
            visible = active = false;
            icon = ItemStack.EMPTY;
            id = null;
        }

        void show(Item item, long stock) {
            visible = active = true;
            this.stock = stock;
            if (!icon.is(item)) {
                icon = new ItemStack(item);
                id = BuiltInRegistries.ITEM.getKey(item);
                setMessage(icon.getHoverName());
            }
        }

        @Override public void onPress() {
            if (draft.select(id)) selection();
            else {
                full = true;
                controls();
            }
        }

        @Override protected void updateWidgetNarration(NarrationElementOutput out) { defaultButtonNarrationText(out); }

        @Override protected void renderWidget(GuiGraphics g, int mx, int my, float time) {
            int x = getX(), y = getY(), w = getWidth();
            boolean current = id.equals(draft.selected());
            int edge = isHoveredOrFocused() ? NIGHT : current ? TEAL : 0xFFCFAF73;
            g.fill(x, y, x + w, y + 20, edge);
            g.fill(x + 1, y + 1, x + w - 1, y + 19, current ? 0xFFC6E9CB : isHoveredOrFocused() ? GOLD : PAPER);
            g.renderItem(icon, x + 2, y + 2);
            if (goal) {
                int count = draft.amount(id);
                var amount = Component.literal(count > 0 ? "×" + count : "!");
                line(g, amount, x + 21, y + 6, w - 24, count > 0 ? TEAL : RUST, true);
            } else if (draft.contains(id)) g.fill(x + w - 5, y, x + w, y + 5, TEAL);
            if (isHovered()) {
                var tip = new ArrayList<Component>();
                tip.add(getMessage());
                if (stock > 0) tip.add(text("held", stock));
                if (goal) tip.add(text("edit"));
                tip.add(Component.literal(id.toString()));
                JournalPickerScreen.this.tooltip = tip;
            }
        }
    }
}
