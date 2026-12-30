package ourscraft.trial;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import longlong.worksite.CampPage;
import longlong.worksite.JournalAction;
import longlong.worksite.JournalLabels;
import longlong.worksite.LanternWalk.Step;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.item.Items;
import org.lwjgl.glfw.GLFW;

import static ourscraft.trial.Trial.*;

/** One client input at a time. Routes are expectations, never commands to execute. */
final class DeskDriver {
    enum Action {
        DESK_STOCK("stock", "base goods 32 3"), CANCEL_TILL("till", "base till"),
        STOCK("stock", "base goods 32 3"), PAPER("stock", "base goods 24 3"),
        VILLAGE_PAPER("stock", "base goods 24 3"),
        TILL("till", "base till"), BENCH("bench", "base bench"), ROAD("road", "base road"),
        PROMISE("promise", "story start"), DEPART("depart", "base depart 1"),
        TRADE("depart_trade", "base depart 1 trade"), STOP("@stop", "base stop"),
        OFFER("offer", "commission offer"), ACCEPT("commission", "commission accept 1"),
        DELIVER("commission", "commission deliver 1"),
        OLD_HANDOFF("tales", "crew tales 3"),
        SWITCH_STOCK("switch_stock", "story stock"), ORDER("order_four", "base order 4"),
        SWITCH_KILN("switch_kiln", "story kiln"), SPRINT("sprint", "factory sprint"),
        PAUSE("@more/story", "story pause"), RESUME("@more/story", "story resume"),
        RETRY("@more/story", "story retry"), CANCEL_SPRINT("@stop", "factory cancel"),
        FACTORY("@more/factory", "factory status"), STATUS("status", "base status"),
        STORY("story", "story"), MAIL("mail", "story check"), INSPECT("inspect", "base inspect"),
        SIGN("sign", "story check"), PAGE(null, null);

        final String button, route;
        Action(String button, String route) {
            this.button = button;
            this.route = route;
        }

        boolean immediate() {
            return switch (this) {
                case STOP, PAUSE, CANCEL_SPRINT, STATUS, STORY, FACTORY, OLD_HANDOFF -> true;
                default -> false;
            };
        }
    }

    private enum Phase {
        OPEN, TAB, PAGE, ACTION, GROUP, MENU, LINK, FORM, SAMPLE, VALUES, NEXT, TERMS, CONFIRM,
        RESULT, BACK, CLOSE, DONE
    }

    private Phase phase = Phase.OPEN;
    private CompletableFuture<Phase> input;
    private int next;
    private List<Component> receipt = List.of();

    boolean idle() { return phase == Phase.OPEN && input == null; }

    boolean beforeConfirm() {
        return phase.ordinal() < Phase.CONFIRM.ordinal() || phase == Phase.CONFIRM && input == null;
    }

    boolean follow(CampPage facts, int tick, Step expected, Action action) {
        return follow(facts, tick, expected, action, null, null);
    }

    boolean follow(CampPage facts, int tick, Step expected, Action action, String pagePhoto, String resultPhoto) {
        if (input != null) {
            if (!input.isDone()) return false;
            phase = input.join();
            input = null;
            if (phase == Phase.DONE) {
                phase = Phase.OPEN;
                return true;
            }
        }
        // A confirmation can change the walk before the client receives its answer.
        if (beforeConfirm())
            check(facts.walk().step() == expected, action + ": expected " + expected + ", got " + facts.walk());
        if (tick < next) return false;
        var mc = Minecraft.getInstance();
        input = mc.submit(() -> {
            check(mc.getSingleplayerServer() == facts.server() && mc.player != null
                    && mc.player.getUUID().equals(facts.owner()), "desk owner/session changed");
            return drive(mc, action, pagePhoto, resultPhoto);
        });
        next = tick + 2;
        return false;
    }

    private Phase drive(Minecraft mc, Action action, String pagePhoto, String resultPhoto) {
        Screen screen = mc.screen;
        switch (phase) {
            case OPEN -> {
                receipt = List.of();
                if (action == Action.DESK_STOCK || action == Action.CANCEL_TILL) {
                    expect(screen, "CampScreen"); // Entered through the legacy root in DeskStage.
                } else {
                    if (screen != null || mc.getOverlay() != null || !mc.isWindowActive()) return phase;
                    mc.getToasts().clear();
                    KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_J));
                }
                return Phase.TAB;
            }
            case TAB -> {
                if (!deskReady(screen)) return phase;
                String tab = switch (action) {
                    case OLD_HANDOFF -> "friends";
                    case DESK_STOCK, CANCEL_TILL, STATUS -> "shop";
                    case FACTORY -> "workshop";
                    default -> "night";
                };
                DeskStage.press(screen, tab); // Never depend on a bookmark, including after a reload.
                return Phase.PAGE;
            }
            case PAGE -> {
                expect(screen, "CampScreen");
                if (pagePhoto != null) photo(pagePhoto);
                return action == Action.PAGE ? Phase.CLOSE : Phase.ACTION;
            }
            case ACTION -> {
                expect(screen, "CampScreen");
                if (action.button.startsWith("@")) {
                    press(screen, "craftai.journal.ui.more");
                    return Phase.GROUP;
                }
                DeskStage.press(screen, "do." + action.button);
                return switch (action) {
                    case DESK_STOCK, STOCK, PAPER, VILLAGE_PAPER, DEPART, TRADE, ORDER -> Phase.FORM;
                    case ACCEPT, DELIVER, OLD_HANDOFF -> Phase.LINK;
                    default -> action.immediate() ? Phase.RESULT : Phase.TERMS;
                };
            }
            case GROUP, MENU -> {
                expect(screen, "JournalMenu");
                String destination = phase == Phase.GROUP ? action.button : action.route;
                var button = named(screen, JournalLabels.name(destination));
                if (button == null) {
                    click(screen, named(screen, Component.literal("›")), "next menu page for " + destination);
                    return phase;
                }
                click(screen, button, destination);
                if (phase == Phase.GROUP) return Phase.MENU;
                return action.immediate() ? Phase.RESULT : Phase.TERMS;
            }
            case LINK -> {
                boolean history = action == Action.OLD_HANDOFF;
                if (!result(screen, history ? "crew tales" : "commission status", false)) return phase;
                if (readMore(screen)) return phase;
                if (history) {
                    requireLine("crew.story", "4");
                    for (int i=1; i<4; i++)
                        check(named(screen, JournalLabels.label("crew tales " + i)) != null, "missing handoff " + i);
                }
                var button = named(screen, JournalLabels.label(action.route));
                if (button == null) {
                    int first = (int) field(screen, "first");
                    check(first + 4 < ((List<?>) field(screen, "links")).size(), "missing " + action.route);
                    press(screen, "craftai.journal.ui.others");
                    return phase;
                }
                click(screen, button, action.route);
                return history ? Phase.RESULT : Phase.TERMS;
            }
            case FORM -> {
                expect(screen, "JournalForm");
                if (action == Action.DESK_STOCK) {
                    check(mc.player.getMainHandItem().is(Items.STICK)
                            && named(screen, Component.translatableEscape("craftai.journal.ui.sample",
                                    Items.STICK.getDescription())) != null, "prefilled from the held stick");
                    return Phase.VALUES;
                }
                if (action == Action.STOCK || action == Action.PAPER || action == Action.VILLAGE_PAPER) {
                    var pick = control(screen, "craftai.journal.ui.sample");
                    if (pick == null) pick = control(screen, "craftai.journal.ui.pick_sample");
                    click(screen, pick, "pick stock sample");
                    return Phase.SAMPLE;
                }
                return Phase.VALUES;
            }
            case SAMPLE -> {
                expect(screen, "Samples");
                var bag = mc.player.getInventory();
                var item = action == Action.PAPER || action == Action.VILLAGE_PAPER ? Items.PAPER : Items.STICK;
                var slots = screen.children().stream().filter(AbstractButton.class::isInstance)
                        .map(AbstractButton.class::cast).filter(b -> b.visible && b.getMessage().getString().isEmpty())
                        .toList();
                check(slots.size() == 36, "36 inventory sample controls");
                // The picker displays the main inventory first and the hotbar last.
                for (int i = 0; i < slots.size(); i++) {
                    if (bag.items.get((i + 9) % 36).is(item) && slots.get(i).active) {
                        click(screen, slots.get(i), "stock sample " + item);
                        return Phase.VALUES;
                    }
                }
                throw new AssertionError("missing sample " + item);
            }
            case VALUES -> {
                expect(screen, "JournalForm");
                var values = screen.children().stream().filter(EditBox.class::isInstance)
                        .map(EditBox.class::cast).map(EditBox::getValue).toList();
                var expected = switch (action) {
                    case DESK_STOCK, STOCK -> List.of("32", "3");
                    case PAPER, VILLAGE_PAPER -> List.of("24", "3");
                    case DEPART, TRADE -> List.of("1");
                    case ORDER -> List.of("4");
                    default -> throw new AssertionError("unexpected form " + action);
                };
                check(values.equals(expected), action + " form: " + values);
                if (action == Action.VILLAGE_PAPER) {
                    typeNumber(screen, "price", "24");
                    typeNumber(screen, "reserve", "3");
                }
                if (action == Action.DESK_STOCK) photo("desk-draft");
                return Phase.NEXT;
            }
            case NEXT -> {
                expect(screen, "JournalForm");
                press(screen, "craftai.journal.ui.next");
                return Phase.TERMS;
            }
            case TERMS -> {
                if (!ready(screen, action.route)) return phase;
                check(field(screen, "review") instanceof JournalAction.Review review && !review.details().isEmpty()
                        && !(boolean) field(screen, "submitted"), "expected terms for " + action.route + ": " + body(screen));
                var confirm = control(screen, "craftai.journal.ui.confirm");
                check(confirm != null, "review must have a confirmation button");
                var down = named(screen, Component.literal("↓"));
                if (down != null && down.active) {
                    check(!confirm.active, "confirmation enabled before the last page: " + action.route);
                    click(screen, down, "read more terms");
                    return phase;
                }
                check(confirm.active, "confirmation disabled after reading " + action.route);
                if (action == Action.DESK_STOCK) {
                    DeskStage.checkLegacyStock(mc, (String) field(screen, "route"));
                    photo("desk-review");
                }
                return Phase.CONFIRM;
            }
            case CONFIRM -> {
                if (!ready(screen, action.route)) return phase;
                var down = named(screen, Component.literal("↓"));
                if (down != null && down.active) return Phase.TERMS; // Reflow after a GUI scale change.
                if (action == Action.CANCEL_TILL) {
                    press(screen, "craftai.journal.ui.cancel");
                    return Phase.CLOSE;
                }
                press(screen, "craftai.journal.ui.confirm");
                return Phase.RESULT;
            }
            case RESULT -> {
                if (!result(screen, action.route, !action.immediate())) return phase;
                if (action == Action.DELIVER)
                    check(named(screen, JournalLabels.label("souvenir lamps")) != null, "receipt links the lamp ticket");
                if (action == Action.SIGN)
                    check(named(screen, JournalLabels.label("souvenir lamps")) != null, "story links the lamp ticket");
                if (resultPhoto != null) photo(resultPhoto);
                log("journal: " + action.route + " accepted, " + receipt.size() + " lines");
                return Phase.BACK;
            }
            case BACK -> {
                expect(screen, "JournalExchange");
                if (readMore(screen)) return phase;
                press(screen, "craftai.journal.ui.back");
                return Phase.CLOSE;
            }
            case CLOSE -> {
                if (screen == null) return Phase.DONE;
                if (!screen.getClass().getSimpleName().equals("JournalMenu")) expect(screen, "CampScreen");
                click(screen, named(screen, Component.literal("×")), "close to world");
                return phase;
            }
            default -> throw new AssertionError("unexpected desk phase " + phase);
        }
    }

    private static void typeNumber(Screen screen, String key, String digits) {
        var label = Component.translatableEscape("craftai.journal.ui." + key);
        var box = screen.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                .filter(b -> b.visible && b.active && b.getMessage().equals(label)).findFirst().orElseThrow();
        check(screen.mouseClicked(box.getX() + 6, box.getY() + 6, 0) && box.isFocused(), "focus " + key);
        screen.mouseReleased(box.getX() + 6, box.getY() + 6, 0);
        screen.keyPressed(InputConstants.KEY_END, 0, 0);
        for (int i = box.getValue().length(); i > 0; i--)
            check(screen.keyPressed(InputConstants.KEY_BACKSPACE, 0, 0), "erase " + key);
        check(box.getValue().isEmpty() && !control(screen, "craftai.journal.ui.next").active, "blank " + key);
        for (char digit : digits.toCharArray()) check(screen.charTyped(digit, 0), "type " + key);
        check(box.getValue().equals(digits), "entered " + key + "=" + digits);
    }

    static boolean deskReady(Screen screen) {
        if (screen == null) return false;
        if (screen.getClass().getSimpleName().equals("JournalExchange")) {
            if (!ready(screen, "desk")) return false;
            throw new AssertionError("desk did not open: " + body(screen));
        }
        expect(screen, "CampScreen");
        return true;
    }

    static boolean ready(Screen screen, String route) {
        expect(screen, "JournalExchange");
        Object actual = field(screen, "route");
        check(route.equals(actual), "expected " + route + ", got " + actual);
        return !(boolean) field(screen, "busy");
    }

    boolean result(Screen screen, String route, boolean reviewed) {
        if (!ready(screen, route)) return false;
        receipt = body(screen);
        check(field(screen, "review") == null && (boolean) field(screen, "submitted") == reviewed
                && (boolean) field(screen, "success") && !receipt.isEmpty(), route + " refused: " + receipt);
        return true;
    }

    static boolean readMore(Screen screen) {
        var down = named(screen, Component.literal("↓"));
        if (down == null || !down.active) return false;
        click(screen, down, "read receipt");
        return true;
    }

    void requireLine(String key, String... values) {
        for (var line : receipt) {
            if (!(line.getContents() instanceof TranslatableContents t)
                    || !t.getKey().equals("craftai.command." + key)) continue;
            var args = t.getArgs();
            for (int i = 0; i < values.length; i++)
                if (values[i] != null) check(i < args.length && values[i].equals(String.valueOf(args[i])),
                        "wrong " + key + " argument " + i + ": " + line.getString());
            return;
        }
        throw new AssertionError("missing " + key + " in receipt: " + receipt);
    }

    private static List<Component> body(Screen screen) {
        return ((List<?>) field(screen, "body")).stream().map(Component.class::cast).toList();
    }

    // Read only the displayed exchange, never its callbacks or the server's pending ticket.
    private static Object field(Screen screen, String name) {
        try {
            var field = screen.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(screen);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError("cannot read JournalExchange." + name, error);
        }
    }

    static void expect(Screen screen, String name) {
        check(screen != null && screen.getClass().getSimpleName().equals(name), "expected " + name + ", got " + screen);
    }

    static void press(Screen screen, String key) {
        click(screen, control(screen, key), key);
    }

    static AbstractButton control(Screen screen, String key) {
        for (var child : screen.children())
            if (child instanceof AbstractButton b && b.visible
                    && b.getMessage().getContents() instanceof TranslatableContents text && key.equals(text.getKey()))
                return b;
        return null;
    }

    private static AbstractButton named(Screen screen, Component label) {
        for (var child : screen.children())
            if (child instanceof AbstractButton b && b.visible && b.getMessage().equals(label)) return b;
        return null;
    }

    private static void click(Screen screen, AbstractButton b, String label) {
        check(b != null && b.active && b.visible && b.getX() >= 0 && b.getY() >= 0
                && b.getRight() <= screen.width && b.getBottom() <= screen.height, "unavailable control: " + label);
        check(screen.mouseClicked(b.getX() + b.getWidth() * .5, b.getY() + b.getHeight() * .5, 0),
                "click " + label);
    }
}
