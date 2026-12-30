package ourscraft.trial;

import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import longlong.worksite.client.CampScreen;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.HitResult;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

import static ourscraft.trial.Trial.check;
import static ourscraft.trial.Trial.log;
import static ourscraft.trial.Trial.photo;

/** Both fixtures start with an empty-handed survival player, before crafting any tools. */
final class JournalBookStage implements Stage {
    private static final String INVENTORY = "craftai.journal.ui.tab";
    private static final String HELP = "craftai.journal.do.help";
    private static final String DESK = "ourscraft.desk.";
    private static final String QUICK = "craftai.journal.guide.";
    private static final String POCKET_SCREEN = "longlong.worksite.client.JournalGuideHelp";
    private static final String BOOK_GUI = "vazkii.patchouli.client.book.gui.GuiBook";
    private static final String ENTRY_SCREEN = BOOK_GUI + "Entry";

    // A visible action distinguishes each page from the navigation tabs, which are always present.
    private record Page(String tab, String topic, String action) {}
    private static final List<Page> PAGES = List.of(
            new Page("night", "start", "stock"), new Page("shop", "shop", "bench"),
            new Page("orders", "orders", "order"), new Page("receipts", "receipts", "history"),
            new Page("village", "village", "commission"), new Page("pantry", "pantry", "hand"),
            new Page("workshop", "workshop", "look"), new Page("build", "build", "porch"),
            new Page("friends", "friends", "crew"), new Page("album", "album", "travel"));

    private enum Step {
        OPEN, INVENTORY_READY, ENTER, SELECT, QUESTION, READ, TURN, SPREAD, CONTENTS, TOPIC, BACK, RETURNED, CLOSE, CRAFT,
        WAIT_HAND, HELD, USE_BOOK, WAIT_BOOK, PHOTO_BOOK, CLOSE_BOOK, FINISH
    }
    private final String scenario;
    private final boolean book;
    private Step step = Step.OPEN;
    private CompletableFuture<Step> pending;
    private int since, next;

    // Owned by the client thread. The server receives only the next step.
    private CampScreen desk;
    private Screen reading;
    private List<String> before;
    private int index;
    private int spread, extra;
    private static final List<String> EXTRA = List.of("story", "settings", "help");
    private static final List<String> SPREADS = List.of("materials", "path", "promise", "recipe");

    JournalBookStage() throws IOException {
        scenario = Files.readString(Path.of("scenario.txt")).strip();
        book = switch (scenario) {
            case "journalbook" -> false;
            case "booknight" -> true;
            default -> throw new AssertionError("Unexpected journal book scenario: " + scenario);
        };
    }

    @Override public boolean tick(ServerPlayer player, BlockPos origin, Villager customer, int tick) {
        if (tick == 0) {
            check(player.gameMode.getGameModeForPlayer() == GameType.SURVIVAL, "expected a survival fixture");
            check(ModList.get().isLoaded("patchouli") == book, scenario + ": wrong Patchouli installation");
            JournalBookRecipes.checkEmptyStart(player, book);
            log(scenario + " survival; expected help=" + (book ? ENTRY_SCREEN : POCKET_SCREEN));
        }
        check(tick - since < 300, scenario + ": stalled at " + step);
        if (pending != null) {
            if (!pending.isDone()) return false;
            Step result = pending.join();
            pending = null;
            if (step != result) since = tick;
            step = result;
            next = tick + 5; // Let the requested screen render before the next input or photo.
        }
        if (tick < next) return false;
        if (step == Step.CRAFT) {
            JournalBookRecipes.checkEmptyStart(player, book);
            JournalBookRecipes.craftAll(player, book);
            log(scenario + ": inventory button, " + PAGES.size() + " help targets and same-page returns");
            if (!book) return true;
            JournalBookRecipes.equipGuide(player);
            Trial.aim(player, origin.above(5).north(5));
            step = Step.WAIT_HAND;
            since = tick;
            next = tick + 5;
            return false;
        }
        if (step == Step.FINISH) {
            check(JournalBookRecipes.isGuide(player.getMainHandItem()), "using the guide lost or changed the book");
            log("booknight: used crafted guide, closed to world and retained book in main hand");
            return true;
        }

        var server = player.serverLevel().getServer();
        var owner = player.getUUID();
        var dimension = player.serverLevel().dimension();
        var mc = Minecraft.getInstance();
        Step current = step;
        pending = mc.submit(() -> {
            check(mc.getSingleplayerServer() == server && mc.player != null && mc.level != null
                    && owner.equals(mc.player.getUUID()) && dimension.equals(mc.level.dimension()),
                    "journal fixture changed world or player");
            check(!(mc.screen instanceof ChatScreen), scenario + ": chat opened at " + current);
            if (mc.getOverlay() != null) return current;
            return input(mc, current);
        });
        return false;
    }

    private Step input(Minecraft mc, Step current) {
        Page page = PAGES.get(index);
        return switch (current) {
            case OPEN -> {
                if (mc.screen != null) yield Step.OPEN;
                KeyMapping.click(mc.options.keyInventory.getDefaultKey());
                yield Step.INVENTORY_READY;
            }
            case INVENTORY_READY -> {
                if (mc.screen == null) yield current;
                check(mc.screen instanceof InventoryScreen, "expected the survival inventory");
                var tab = button(mc.screen, INVENTORY);
                // JournalController lays out this button in renderWidget, not init.
                if (tab.getX() == 0 && tab.getY() == 0) yield current;
                photo(scenario + "-inventory");
                yield Step.ENTER;
            }
            case ENTER -> {
                check(mc.screen instanceof InventoryScreen, "inventory was replaced before the journal click");
                click(mc.screen, INVENTORY);
                yield Step.SELECT;
            }
            case SELECT -> {
                if (desk == null) {
                    if (!DeskDriver.deskReady(mc.screen)) yield current;
                    desk = (CampScreen) mc.screen;
                }
                check(mc.screen == desk, "lost the original journal before " + page.tab);
                if (index != 0) click(desk, DESK + page.tab);
                yield Step.QUESTION;
            }
            case QUESTION -> {
                check(mc.screen == desk, "page selection left the journal");
                before = actions(desk);
                check(before.contains(DESK + "do." + page.action), "wrong tab " + page.tab + ": " + before);
                if (index == 0) check(before.contains(DESK + "do.diagram"), "expected the fresh first-night page");
                click(desk, HELP);
                yield Step.READ;
            }
            case READ -> {
                reading = mc.screen;
                String expected = book ? ENTRY_SCREEN : POCKET_SCREEN;
                check(reading != null && reading.getClass().getName().equals(expected),
                        page.topic + ": expected " + expected + ", got "
                                + (reading == null ? "no screen" : reading.getClass().getName()));
                if (book) inspectBook(reading, page.topic, 0);
                else inspectPocket(reading, page.topic);
                if (index < 2 || page.topic.equals("build")
                        || !book && (page.topic.equals("orders") || page.topic.equals("pantry")))
                    photo(scenario + "-" + page.topic);
                if (index > 0) yield Step.BACK;
                yield book ? Step.TURN : Step.CONTENTS;
            }
            case TURN -> {
                check(mc.screen == reading, "lost guide before turning the page");
                forward(reading);
                yield Step.SPREAD;
            }
            case SPREAD -> {
                check(mc.screen == reading, "turn left the guide");
                inspectBook(reading, "start", ++spread);
                photo("booknight-" + SPREADS.get(spread - 1));
                yield spread < SPREADS.size() ? Step.TURN : Step.BACK;
            }
            case CONTENTS -> {
                click(reading, QUICK + "contents.title");
                yield Step.TOPIC;
            }
            case TOPIC -> {
                check(key(mc.screen.getTitle()).equals(QUICK + "contents.title"), "help contents");
                for (Page from : PAGES) button(mc.screen, QUICK + from.topic + ".title");
                for (String name : EXTRA) button(mc.screen, QUICK + name + ".title");
                String name = EXTRA.get(extra++);
                click(mc.screen, QUICK + name + ".title");
                reading = mc.screen;
                inspectPocket(reading, name);
                log("journalbook contents -> " + name);
                yield extra < EXTRA.size() ? Step.CONTENTS : Step.BACK;
            }
            case BACK -> {
                check(mc.screen == reading, "guide screen changed before returning from " + page.topic);
                if (book) escape(reading);
                else click(reading, QUICK + "back");
                yield Step.RETURNED;
            }
            case RETURNED -> {
                check(mc.screen == desk, page.topic + ": did not return to the same CampScreen");
                check(before.equals(actions(desk)), page.topic + ": visible actions changed on return");
                if (page.topic.equals("shop")) photo(scenario + "-shop-return");
                log(scenario + " question " + page.tab + " -> " + page.topic + " -> same page " + before);
                reading = null;
                if (index + 1 == PAGES.size()) yield Step.CLOSE;
                index++;
                yield Step.SELECT;
            }
            case CLOSE -> {
                check(mc.screen == desk, "desk lost before closing");
                escape(desk);
                check(mc.screen == null, "expected to return to the survival world");
                yield Step.CRAFT;
            }
            case WAIT_HAND -> {
                check(mc.screen == null, "a screen opened before using the crafted book");
                if (!JournalBookRecipes.isGuide(mc.player.getMainHandItem())) yield current;
                yield Step.HELD;
            }
            case HELD -> {
                check(mc.screen == null && JournalBookRecipes.isGuide(mc.player.getMainHandItem()),
                        "crafted book not visible in the main hand");
                photo("booknight-held");
                yield Step.USE_BOOK;
            }
            case USE_BOOK -> {
                check(mc.screen == null && JournalBookRecipes.isGuide(mc.player.getMainHandItem()),
                        "lost the held book before right-click");
                check(mc.hitResult != null && mc.hitResult.getType() == HitResult.Type.MISS,
                        "expected the player to be aiming into empty air");
                // One vanilla use input. Only Patchouli's response to using the item may open the screen.
                KeyMapping.click(mc.options.keyUse.getDefaultKey());
                yield Step.WAIT_BOOK;
            }
            case WAIT_BOOK -> {
                if (mc.screen == null) yield current;
                reading = mc.screen;
                yield Step.PHOTO_BOOK;
            }
            case PHOTO_BOOK -> {
                check(mc.screen == reading, "book screen changed after right-click");
                inspectBook(reading, null, -1);
                photo("booknight-open");
                yield Step.CLOSE_BOOK;
            }
            case CLOSE_BOOK -> {
                check(mc.screen == reading, "lost hand-held book screen before Escape");
                escape(reading);
                check(mc.screen == null, "hand-held guide should close to the world, not the journal");
                yield Step.FINISH;
            }
            case CRAFT, FINISH -> throw new AssertionError("inventory checks belong on the integrated server");
        };
    }

    private static String key(Component component) {
        return component.getContents() instanceof TranslatableContents text ? text.getKey() : "";
    }

    private static List<String> actions(Screen screen) {
        return screen.children().stream().filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
                .filter(b -> b.visible).map(b -> key(b.getMessage())).filter(k -> k.startsWith(DESK + "do.")).toList();
    }

    private static AbstractButton button(Screen screen, String key) {
        var matches = screen.children().stream().filter(AbstractButton.class::isInstance)
                .map(AbstractButton.class::cast).filter(b -> b.visible && key.equals(key(b.getMessage()))).toList();
        check(matches.size() == 1, "expected one visible " + key + " in " + screen.getClass().getSimpleName());
        var b = matches.getFirst();
        check(b.active && b.getX() >= 0 && b.getY() >= 0 && b.getX() + b.getWidth() <= screen.width
                && b.getY() + b.getHeight() <= screen.height, "disabled or clipped control: " + key);
        check(!key.equals(b.getMessage().getString()), "untranslated button: " + key);
        return b;
    }

    private static void click(Screen screen, String key) {
        var b = button(screen, key);
        double x = b.getX() + b.getWidth() * .5, y = b.getY() + b.getHeight() * .5;
        check(screen.mouseClicked(x, y, 0), "click did not reach " + key);
        if (Minecraft.getInstance().screen == screen) screen.mouseReleased(x, y, 0);
        check(!(Minecraft.getInstance().screen instanceof ChatScreen), "chat opened after clicking " + key);
    }

    private static void escape(Screen screen) {
        // Screen.keyPressed alone skips NeoForge's pre-event, where the book keeps its return target.
        int key = InputConstants.KEY_ESCAPE;
        var event = new ScreenEvent.KeyPressed.Pre(screen, key, 0, 0);
        NeoForge.EVENT_BUS.post(event);
        if (!event.isCanceled()) screen.keyPressed(key, 0, 0);
    }

    private static void inspectPocket(Screen screen, String topic) {
        String title = QUICK + topic + ".title", body = QUICK + topic + ".body";
        check(title.equals(key(screen.getTitle())) && !title.equals(screen.getTitle().getString()),
                "wrong or untranslated pocket topic: " + screen.getTitle().getString());
        String text = Component.translatable(body).getString();
        check(!text.isBlank() && !text.equals(body), "missing pocket body for " + topic);
        // An unmerged caption would exceed the width budget and silently hide the whole diagram.
        List<String> labels = switch (topic) {
            case "shop" -> List.of("stock", "trade", "keep", "sample");
            case "build" -> List.of("front", "top");
            default -> List.of();
        };
        for (String label : labels) {
            String name = "craftai.journal.pocket05." + label;
            String caption = Component.translatable(name).getString();
            check(!caption.isBlank() && !caption.equals(name), "missing pocket caption " + name);
        }
        button(screen, QUICK + "contents.title");
        button(screen, QUICK + "back");
    }

    private static void forward(Screen screen) {
        // The native book scales its widgets independently from the game's GUI scale.
        try {
            var scaleField = Class.forName(BOOK_GUI).getDeclaredField("scaleFactor");
            scaleField.setAccessible(true);
            double scale = scaleField.getFloat(screen);
            for (var child : screen.children()) {
                if (!(child instanceof AbstractButton b) || !b.visible || !b.active
                        || !b.getClass().getSimpleName().equals("GuiButtonBookArrow")
                        || b.getClass().getField("left").getBoolean(b)) continue;
                double x = scale * (b.getX() + b.getWidth() * .5), y = scale * (b.getY() + b.getHeight() * .5);
                check(x > 0 && x < screen.width && y > 0 && y < screen.height
                        && screen.mouseClicked(x, y, 0), "click visible next-spread arrow");
                screen.mouseReleased(x, y, 0);
                return;
            }
            throw new AssertionError("next-spread arrow not available");
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("Patchouli 1.21-88 page controls", failure);
        }
    }

    private static void inspectBook(Screen screen, String topic, int expectedSpread) {
        // Question marks require the exact entry. A physical book (no topic) may resume a saved spread.
        try {
            var gui = screen.getClass();
            boolean entryScreen = gui.getName().equals(ENTRY_SCREEN);
            check(entryScreen || topic == null && (gui.getName().equals(BOOK_GUI + "Landing")
                    || gui.getName().equals(BOOK_GUI + "Index") || gui.getName().equals(BOOK_GUI + "Category")),
                    "unexpected Patchouli screen " + gui.getName());
            Object book = gui.getField("book").get(screen);
            Object bookId = book.getClass().getField("id").get(book);
            check(JournalBookRecipes.GUIDE.equals(bookId), "wrong Patchouli book " + bookId);
            Object contents = book.getClass().getMethod("getContents").invoke(book);
            Object table = contents.getClass().getField("entries").get(contents);
            if (!(table instanceof Map<?, ?> entries)) throw new AssertionError("missing Patchouli entry table");
            if (topic == null) {
                for (String key : List.of("contents", "start", "shop"))
                    check(entries.get(JournalBookRecipes.id(key)) != null, "hand-held book missing " + key);
                log("booknight right-click -> " + gui.getSimpleName() + " book=" + bookId);
                if (!entryScreen) return;
            }
            Object entry = gui.getMethod("getEntry").invoke(screen);
            check(entry != null, "empty Patchouli entry");
            Object expected = topic == null ? entry.getClass().getMethod("getId").invoke(entry)
                    : JournalBookRecipes.id(topic);
            check(entries.get(expected) == entry, "wrong displayed entry, expected " + expected);
            int spread = (int) gui.getMethod("getSpread").invoke(screen);
            if (topic != null) check(spread == expectedSpread, topic + ": expected " + expectedSpread + ", saw " + spread);
            Object pages = entry.getClass().getMethod("getPages").invoke(entry);
            check(pages instanceof List<?> list && list.size() >= 2 && spread >= 0 && spread * 2 < list.size(),
                    expected + ": missing spread " + spread);
            log("Patchouli " + bookId + " entry=" + expected + " spread=" + spread);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("cannot read Patchouli 1.21-88 entry " + topic + ": " + failure, failure);
        }
    }
}
