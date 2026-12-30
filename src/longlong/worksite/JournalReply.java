package longlong.worksite;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** Local return channel for a single synchronous workshop action. Never intercepts global chat. */
final class JournalReply implements CommandSource {
    private static final ThreadLocal<JournalReply> CURRENT = new ThreadLocal<>();
    private final List<Component> lines = new ArrayList<>();
    private final List<ClickEvent> shortcuts = new ArrayList<>();
    private final List<String> related = new ArrayList<>();
    private final CommandSourceStack original, local;
    private Runnable view;
    private java.util.concurrent.CompletableFuture<Component> estimate;

    private JournalReply(ServerPlayer owner) {
        original = owner.createCommandSourceStack();
        local = original.withSource(this);
    }

    static JournalAction.Result call(ServerPlayer owner, ToIntFunction<CommandSourceStack> action) {
        var active = new JournalReply(owner);
        var previous = CURRENT.get();
        CURRENT.set(active);
        try {
            int code = action.applyAsInt(active.local);
            return new JournalAction.Result(code > 0, List.copyOf(active.lines), code > 0 ? active.view : null,
                    active.estimate, List.copyOf(active.shortcuts), List.copyOf(active.related));
        } finally {
            if (previous == null) CURRENT.remove();
            else CURRENT.set(previous);
        }
    }

    /** Preserve the exact original player check for skill demonstrations and portable lesson cards. */
    static CommandSourceStack original(CommandSourceStack source) {
        var reply = CURRENT.get();
        return reply != null && source == reply.local ? reply.original : source;
    }

    /** Only links authored by these handlers are journal controls. Item names, notes and pack
     * descriptions can contain styled text too; their click or hover data is not actionable. */
    static ClickEvent link(ClickEvent.Action action, String value) {
        var event = new ClickEvent(action, value);
        var reply = CURRENT.get();
        if (reply != null) reply.shortcuts.add(event);
        return event;
    }

    static void tell(ServerPlayer player, Component message) {
        var reply = CURRENT.get();
        if (reply != null && reply.original.getPlayer() == player) reply.sendSystemMessage(message);
        else player.sendSystemMessage(message);
    }

    /** Navigation derived from records on the server, never from a player's written text. */
    static void related(ServerPlayer owner, String route) {
        var reply = CURRENT.get();
        if (reply != null && reply.original.getPlayer() == owner) reply.related.add(route);
    }

    /** Never offer an already issued letter, or a kiln letter still awaiting inspection. */
    static void offerLetter(ServerPlayer owner) {
        var reply = CURRENT.get();
        if (reply != null && reply.original.getPlayer() == owner
                && JournalItems.preview(owner, JournalItems.Kind.STORY).ok())
            reply.related.add("paper story");
    }

    /** The client opens a prepared native screen only after it rechecks the originating request. */
    static void present(ServerPlayer owner, Runnable display) {
        var reply = CURRENT.get();
        if (reply != null && reply.original.getPlayer() == owner) reply.view = display;
        else display.run();
    }

    static java.util.concurrent.CompletableFuture<Component> estimate(ServerPlayer player) {
        var reply = CURRENT.get();
        if (reply == null || reply.original.getPlayer() != player) return null;
        reply.estimate = new java.util.concurrent.CompletableFuture<>();
        return reply.estimate;
    }

    @Override public void sendSystemMessage(Component message) { lines.add(message); }
    @Override public boolean acceptsSuccess() { return true; }
    @Override public boolean acceptsFailure() { return true; }
    @Override public boolean shouldInformAdmins() { return false; }
}
