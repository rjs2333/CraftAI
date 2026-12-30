package ourscraft.trial;

import com.mojang.blaze3d.platform.InputConstants;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.level.GameType;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import static ourscraft.trial.Trial.check;
import static ourscraft.trial.Trial.log;

/** Exercise both Starlight question marks from J. Reflection observes the displayed pages, never turns them. */
final class StarGuideStage extends StarActions {
    private static final String QUICK = "craftai.journal.guide.";
    private static final String GUIDE = "ourscraft.star.guide.";
    private static final String HELP = "craftai.journal.do.help";
    private static final String ENTRY = "vazkii.patchouli.client.book.gui.GuiBookEntry";
    private static final List<String> STARS = List.of("body", "dream", "trail", "ink");
    private static final List<String> LAB = List.of("body", "observe", "pair", "notes", "line");
    private String scenario;
    private boolean book;
    private Screen desk, journal;
    private String selection;

    @Override protected void setup(ServerPlayer player, BlockPos site) throws Exception {
        scenario = Files.readString(Path.of("scenario.txt")).strip();
        book = switch (scenario) {
            case "starsguide" -> false;
            case "starspages" -> true;
            default -> throw new AssertionError("Unexpected guide scenario: " + scenario);
        };
        check(player.gameMode.getGameModeForPlayer() == GameType.SURVIVAL, "guide requires survival");
        check(ModList.get().isLoaded("patchouli") == book, "wrong Patchouli fixture: " + scenario);
        JournalBookRecipes.checkEmptyStart(player, book);
        client("open journal with J", mc -> {
            if (mc.screen != null) return false;
            KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(InputConstants.KEY_J));
            return true;
        });
        client("J → Starlight", mc -> {
            if (!DeskDriver.deskReady(mc.screen)) return false;
            desk = mc.screen;
            String lang = mc.getLanguageManager().getSelected();
            check(lang.equals(book ? "zh_cn" : "en_us") && desk.width == (book ? 550 : 320)
                    && desk.height == (book ? 325 : 240), lang + " " + desk.width + "x" + desk.height);
            log(scenario + " " + lang + " " + desk.width + "x" + desk.height + " Patchouli=" + book);
            DeskDriver.press(desk, "ourscraft.star.short");
            return true;
        });
        page("TONIGHT", v -> true);
        doNext("remember Starlight screen", mc -> journal = mc.screen);
        readTopic("TONIGHT", "stars", STARS, 3);
        press("tab.work");
        readTopic("WORK", "lab", LAB, 4);

        // A second way into lab: leave the article via an actual link, then return to Skills.
        press("tab.notes");
        question("NOTES");
        if (book) {
            inspect("lab", LAB, 4, 0);
            turn(false);
            inspect("lab", LAB, 4, 1);
            doNext("click 一起动手 in lab", mc -> link(mc.screen));
            doNext("linked article: ink", mc -> spread(mc.screen, "ink", 2, 0));
            shot(scenario + "-ink-1");
            turn(false);
            doNext("same-session revisions", mc -> spread(mc.screen, "ink", 2, 1));
            shot(scenario + "-ink-2");
        } else {
            inspect("lab", LAB, 4, 0);
            contents("stars");
            inspect("stars", STARS, 3, 0);
            contents("lab");
            inspect("lab", LAB, 4, 0);
        }
        back("NOTES");
        doNext("return to J", mc -> {
            escape(mc.screen);
            check(mc.screen == desk, "lost original journal");
        });
        doNext("return to survival", mc -> {
            escape(mc.screen);
            check(mc.screen == null, "J did not close to the world");
        });
        server("empty-handed guide complete", p -> {
            JournalBookRecipes.checkEmptyStart(p, book);
            return true;
        });
    }

    private void question(String tab) {
        page(tab, v -> true);
        doNext(tab + " question mark", mc -> {
            check(mc.screen == journal, "replaced Starlight before " + tab);
            selection = (String) field(journal, "selected");
            DeskDriver.press(journal, HELP);
        });
    }

    private void readTopic(String tab, String topic, List<String> sections, int spreads) {
        question(tab);
        int count = book ? spreads : sections.size();
        for (int i = 0; i < count; i++) {
            if (i > 0) turn(false);
            inspect(topic, sections, spreads, i);
            shot(scenario + "-" + topic + "-" + (i + 1));
        }
        turn(true);
        inspect(topic, sections, spreads, count - 2);
        turn(false);
        inspect(topic, sections, spreads, count - 1);
        back(tab);
        shot(scenario + "-" + topic + "-return");
    }

    private void inspect(String topic, List<String> sections, int spreads, int index) {
        doNext(topic + " " + (book ? "spread " : "page ") + (index + 1), mc -> {
            if (book) spread(mc.screen, topic, spreads, index);
            else pocket(mc, topic, sections, index);
        });
    }

    private void back(String tab) {
        doNext("Esc from help", mc -> escape(mc.screen));
        page(tab, v -> {
            check(Minecraft.getInstance().screen == journal, "Esc did not restore the same Starlight screen");
            check(selection.equals(field(journal, "selected")), "lost selection on " + tab);
            log(scenario + " Esc → same " + tab + ", selected=" + selection);
            return true;
        });
    }

    private static void escape(Screen screen) {
        int key = InputConstants.KEY_ESCAPE;
        var event = new ScreenEvent.KeyPressed.Pre(screen, key, 0, 0);
        NeoForge.EVENT_BUS.post(event);
        if (!event.isCanceled()) screen.keyPressed(key, 0, 0);
    }

    private void turn(boolean left) {
        doNext(left ? "previous" : "next", mc -> {
            var screen = mc.screen;
            if (!book) {
                DeskDriver.press(screen, QUICK + (left ? "prev" : "next"));
                return;
            }
            for (var child : screen.children()) {
                if (child instanceof AbstractButton b && b.visible && b.active
                        && b.getClass().getSimpleName().equals("GuiButtonBookArrow")
                        && field(b, "left").equals(left)) {
                    bookClick(screen, b.getX() + b.getWidth() * .5, b.getY() + b.getHeight() * .5);
                    return;
                }
            }
            throw new AssertionError("missing Patchouli arrow: left=" + left);
        });
    }

    private void contents(String topic) {
        doNext("open pocket index", mc -> DeskDriver.press(mc.screen, QUICK + "contents.title"));
        doNext("check bottom row", mc -> {
            var screen = mc.screen;
            BookControls.title(screen, "JournalGuideHelp", Component.translatable(QUICK + "contents.title"));
            var stars = control(screen, GUIDE + "stars.title", true);
            var lab = control(screen, GUIDE + "lab.title", true);
            var help = control(screen, QUICK + "help.title", true);
            var back = control(screen, QUICK + "back", true);
            check(stars.getY() == lab.getY() && stars.getRight() < lab.getX()
                    && help.getBottom() < stars.getY() && lab.getBottom() < back.getY(), "overlapping last row");
        });
        if (topic.equals("stars")) shot(scenario + "-contents");
        doNext("bottom row → " + topic, mc -> DeskDriver.press(mc.screen, GUIDE + topic + ".title"));
    }

    private static AbstractButton control(Screen screen, String key, boolean active) {
        var b = DeskDriver.control(screen, key);
        check(b != null && b.active == active && b.getX() >= 0 && b.getY() >= 0
                && b.getRight() <= screen.width && b.getBottom() <= screen.height, "control: " + key);
        check(!b.getMessage().getString().equals(key) && Minecraft.getInstance().font.width(b.getMessage()) <= b.getWidth() - 6,
                "missing or clipped label: " + key);
        return b;
    }

    private static void pocket(Minecraft mc, String topic, List<String> sections, int index) {
        var s = mc.screen;
        String prefix = GUIDE + topic + ".";
        BookControls.title(s, "JournalGuideHelp", Component.translatable(prefix + "title"));
        check(s.getTitle().getContents() instanceof TranslatableContents title && title.getKey().equals(prefix + "title")
                && !s.getTitle().getString().equals(title.getKey()), "wrong quick title: " + s.getTitle());
        var pages = (List<?>) field(s, "pages");
        check(pages.size() == sections.size() && field(s, "page").equals(index), topic + ": page " + index);
        var current = pages.get(index);
        String part = sections.get(index), key = prefix + part;
        check(part.equals(field(current, "section")), "wrong section: " + key);
        var lines = (List<?>) field(current, "lines");
        check(!lines.isEmpty() && lines.size() <= 11, "clipped quick page: " + key);
        var visible = new StringBuilder();
        for (Object line : lines) {
            var text = (FormattedCharSequence) line;
            check(mc.font.width(text) <= 272, "line too wide: " + key);
            text.accept((i, style, cp) -> { visible.appendCodePoint(cp); return true; });
        }
        String raw = Component.translatable(key).getString();
        check(!raw.isBlank() && !raw.equals(key) && raw.replaceAll("\\s", "").equals(visible.toString().replaceAll("\\s", "")),
                "missing or truncated quick text: " + key);
        control(s, QUICK + "prev", index > 0);
        control(s, QUICK + "next", index + 1 < pages.size());
        control(s, QUICK + "contents.title", true);
        control(s, QUICK + "back", true);
        log("pocket " + key + " " + (index + 1) + "/" + pages.size() + ", lines=" + lines.size());
    }

    private static void spread(Screen screen, String topic, int count, int index) {
        check(screen != null && screen.getClass().getName().equals(ENTRY), "expected Patchouli " + topic + ", got " + screen);
        check(JournalBookRecipes.GUIDE.equals(field(field(screen, "book"), "id")), "wrong book");
        try {
            var entry = screen.getClass().getMethod("getEntry").invoke(screen);
            var id = entry.getClass().getMethod("getId").invoke(entry);
            var pages = (List<?>) entry.getClass().getMethod("getPages").invoke(entry);
            int actual = (int) screen.getClass().getMethod("getSpread").invoke(screen);
            check(id.equals(JournalBookRecipes.id(topic)) && pages.size() == 2 * count && actual == index,
                    "expected " + topic + " spread " + index + ", got " + id + " spread " + actual + ", pages=" + pages.size());
            check(field(screen, "leftPage") == pages.get(2 * index)
                    && field(screen, "rightPage") == pages.get(2 * index + 1), "wrong visible spread: " + topic);
            log("Patchouli " + id + " spread " + (actual + 1) + "/" + count);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("Patchouli 88 entry: " + topic, failure);
        }
    }

    // Patchouli 88 scales the book, then scales overflowing text around its first word.
    // Read the actual link's hit box and send one ordinary mouse click through the screen.
    private static void link(Screen screen) {
        var page = field(screen, "leftPage");
        var renderer = field(page, "textRender");
        var words = (List<?>) field(renderer, "words");
        var first = words.getFirst();
        double scale = (float) field(renderer, "scale");
        for (var word : words) {
            // A CJK link can span several Word objects; its last glyph is still a clickable hit target.
            if (field(word, "onClick") == null || !((Component) field(word, "text")).getString().contains("手")) continue;
            double x = (int) field(first, "x"), y = (int) field(first, "y");
            double cx = (int) field(screen, "bookLeft") + (int) field(word, "x") + (int) field(word, "width") * .5;
            double cy = (int) field(screen, "bookTop") + (int) field(word, "y") + (int) field(word, "height") * .5;
            bookClick(screen, (int) field(page, "left") + x + (cx - x) * scale,
                    (int) field(page, "top") + y + (cy - y) * scale);
            return;
        }
        throw new AssertionError("lab page 3: 一起动手 link is missing");
    }

    private static void bookClick(Screen screen, double x, double y) {
        double scale = (float) field(screen, "scaleFactor");
        x *= scale;
        y *= scale;
        check(x > 0 && x < screen.width && y > 0 && y < screen.height && screen.mouseClicked(x, y, 0),
                "unreachable Patchouli control: " + x + "," + y);
        if (Minecraft.getInstance().screen == screen) screen.mouseReleased(x, y, 0);
    }

    private static Object field(Object target, String name) {
        for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) {
            try {
                var field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(target);
            } catch (NoSuchFieldException inherited) {
                // Book and page geometry live on GuiBook and BookPage, respectively.
            } catch (IllegalAccessException failure) {
                throw new AssertionError(name, failure);
            }
        }
        throw new AssertionError("missing " + target.getClass().getName() + "." + name);
    }
}
