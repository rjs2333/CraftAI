package ourscraft.trial;

import java.util.List;
import longlong.worksite.JournalLabels;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import static ourscraft.trial.Trial.check;

/** Client-thread controls for the playbook and blueprint desk. Never invoke an action handler directly. */
final class BookControls {
    private BookControls() {}

    static Component ui(String key, Object... args) {
        return Component.translatable("craftai.journal.ui." + key, args);
    }

    static void title(Screen screen, String type, Component expected) {
        check(screen != null && screen.getClass().getSimpleName().equals(type)
                && screen.getTitle().getString().equals(expected.getString()), "expected " + type + ": "
                + expected.getString() + ", got " + (screen == null ? "world" : screen.getClass().getSimpleName()
                + ": " + screen.getTitle().getString()));
    }

    static AbstractButton find(Screen screen, Component name) {
        return screen.children().stream().filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
                .filter(b -> b.visible && b.getMessage().getString().equals(name.getString()))
                .filter(b -> !(name.getContents() instanceof TranslatableContents key)
                        || b.getMessage().getContents() instanceof TranslatableContents actual
                        && actual.getKey().equals(key.getKey())).findFirst().orElse(null);
    }

    static AbstractButton button(Screen screen, Component name) {
        var control = find(screen, name);
        check(control != null, "missing control " + name.getString() + " on " + screen.getTitle().getString());
        return control;
    }

    static void click(Screen screen, Component name) {
        click(screen, button(screen, name));
    }

    static void click(Screen screen, AbstractButton control) {
        double x = control.getX() + control.getWidth() / 2., y = control.getY() + control.getHeight() / 2.;
        check(Minecraft.getInstance().screen == screen && control.visible && control.active
                && x >= 0 && x < screen.width && y >= 0 && y < screen.height
                && screen.mouseClicked(x, y, 0), "click " + control.getMessage().getString());
    }

    // JournalExchange draws its response as text, not child widgets. Observe only the current
    // page's real response; do not manufacture a review, submit a ticket, or consult old chat.
    private static Object read(Screen screen, String field) {
        try {
            var member = screen.getClass().getDeclaredField(field);
            member.setAccessible(true);
            return member.get(screen);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("JournalExchange." + field, e);
        }
    }

    private static boolean waiting(Screen screen, String route, Component readyTitle) {
        boolean busy = Boolean.TRUE.equals(read(screen, "busy"));
        title(screen, "JournalExchange", busy ? JournalLabels.label(route) : readyTitle);
        check(route.equals(read(screen, "route")), "journal destination: " + route);
        return busy;
    }

    static List<Component> lines(Screen screen, String key) {
        return ((List<?>) read(screen, "body")).stream().map(Component.class::cast)
                .filter(line -> line.getContents() instanceof TranslatableContents t && t.getKey().equals(key))
                .toList();
    }

    private static boolean readPage(Screen screen, AbstractButton approval) {
        var down = find(screen, Component.literal("↓"));
        if (down == null || !down.active) return true;
        check(approval == null || !approval.active, "unread terms must block approval");
        click(screen, down);
        return false;
    }

    static boolean review(Screen screen, String route, String term) {
        var expected = switch (term) {
            case "story.check" -> Component.translatable("ourscraft.desk.do.mail");
            case "story.sign" -> Component.translatable("ourscraft.desk.do.sign");
            default -> JournalLabels.label(route);
        };
        if (waiting(screen, route, expected)) return false;
        var approval = button(screen, ui("confirm"));
        check(button(screen, ui("cancel")).active && !Boolean.TRUE.equals(read(screen, "submitted"))
                && !lines(screen, "craftai.journal.action." + term).isEmpty(), "review before execution: " + route);
        if (!readPage(screen, approval)) return false;
        check(approval.active, "approval after reading terms: " + route);
        return true;
    }

    static boolean receipt(Screen screen, String route, boolean submitted, boolean success, String key) {
        if (waiting(screen, route, JournalLabels.label(route))) return false;
        check(find(screen, ui("confirm")) == null && button(screen, ui("back")).active
                && Boolean.valueOf(submitted).equals(read(screen, "submitted"))
                && Boolean.valueOf(success).equals(read(screen, "success"))
                && !lines(screen, "craftai.command." + key).isEmpty(), "expected " + key + " for " + route
                + ", got " + read(screen, "body"));
        return readPage(screen, null);
    }
}
