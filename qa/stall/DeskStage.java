package ourscraft.trial;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import longlong.worksite.CampPage;
import longlong.worksite.JournalLabels;
import longlong.worksite.LanternWalk.Step;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

import static ourscraft.trial.BookControls.*;
import static ourscraft.trial.DeskDriver.Action.*;
import static ourscraft.trial.Trial.*;

/** Both GUI scales: legacy entry, ten pages, one reviewed grant and one cancelled grant. */
final class DeskStage implements Stage {
    private static final String[] PAGES = {"night","shop","orders","receipts","village","pantry","workshop","build","friends","album"};
    private static final List<String> LESSONS = List.of("skill list", "skill show", "@more/teach", "skill review",
            "skill counter", "skill revise", "skill restore", "skill forget");
    private static final List<String> CARDS = List.of("skill demo 1 coal", "skill exam 1 coal", "skill finish",
            "skill cancel", "skill export", "skill import");
    private final DeskDriver desk = new DeskDriver();
    private CompletableFuture<Integer> input;
    private int state, next, current;
    private boolean compact;

    static void press(Screen screen, String label) {
        DeskDriver.press(screen, "ourscraft.desk." + label);
    }

    static void checkLegacyStock(Minecraft mc, String route) {
        var connection = mc.player.connection;
        var parsed = connection.getCommands().parse("ourscraft " + route, connection.getSuggestionsProvider());
        check(!parsed.getReader().canRead() && parsed.getContext().getLastChild().getCommand() != null,
                "stock grant from the form must also parse through the legacy client command");
    }

    @Override public boolean tick(ServerPlayer player, BlockPos origin, Villager v, int tick) throws IOException {
        check(tick < 450, "desk stalled on step " + state);
        if (tick == 0) {
            compact = Files.readString(Path.of("scenario.txt")).strip().equals("deskcompact");
            player.serverLevel().setBlockAndUpdate(origin.south(2), Blocks.BARREL.defaultBlockState());
            player.serverLevel().setBlockAndUpdate(origin.west(2), Blocks.BARREL.defaultBlockState());
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
            aim(player, origin.south(2));
            next = 8;
            return false;
        }
        if (tick < next) return false;
        if (input != null) {
            if (!input.isDone()) return false;
            state = input.join();
            input = null;
        }
        var facts = CampPage.current(player.getServer(), player.getUUID());
        if (state == 5) {
            if (!desk.follow(facts, tick, Step.GOODS, DESK_STOCK, null, "desk-receipt")) return false;
            desk.requireLine("base.goods", null, "32", "3");
            check(facts.configured() && facts.product() == Items.STICK && facts.price() == 32 && facts.keep() == 3,
                    "the confirmed sample and terms reached this base");
            aim(player, origin.west(2));
            state = 6;
            next = tick + 6;
            return false;
        }
        if (state == 8) {
            if (!desk.follow(facts, tick, Step.TILL, CANCEL_TILL)) return false;
            check(facts.configured() && !facts.till() && !facts.working() && facts.sales() == 0 && facts.earned() == 0,
                    "cancelling the second grant neither marks a till nor authorizes trade");
            check(player.getMainHandItem().is(Items.STICK) && player.getMainHandItem().getCount() == 1, "sample not spent");
            log("PASS desk: legacy entry and parser, ten tabs, stock form and receipt, till cancelled, no trade");
            return true;
        }
        Minecraft mc = Minecraft.getInstance();
        input = mc.submit(() -> browse(mc));
        next = tick + 6;
        return false;
    }

    private int browse(Minecraft mc) {
        Screen screen = mc.screen;
        switch (state) {
            case 0, 6 -> {
                if (screen != null || mc.getOverlay() != null) return state;
                mc.getToasts().clear();
                mc.player.connection.sendCommand("ourscraft"); // Root differs before and after registration.
                return state + 1;
            }
            case 1 -> {
                if (screen == null) return state;
                DeskDriver.expect(screen, "PlaybookScreen");
                photo("desk-entry");
                return 2;
            }
            case 2 -> {
                press(screen, "enter");
                return 3;
            }
            case 3 -> {
                if (!DeskDriver.deskReady(screen)) return state;
                press(screen, PAGES[current]);
                return 4;
            }
            case 4 -> {
                DeskDriver.expect(screen, "CampScreen");
                for (var child : screen.children()) if (child instanceof AbstractButton b && b.visible) {
                    String caption = b.getMessage().getString();
                    check(!caption.startsWith("ourscraft.") && !caption.startsWith("craftai.")
                            && b.getX() >= 0 && b.getY() >= 0 && b.getRight() <= screen.width
                            && b.getBottom() <= screen.height, "desk bounds: " + caption);
                    // The gear and question mark draw icons, not their accessibility labels.
                    if (!b.getClass().getSimpleName().equals("JournalTab"))
                        check(mc.font.width(caption) <= b.getWidth() - 2, "desk clipping: " + caption);
                }
                photo("desk-" + PAGES[current]);
                if (compact && PAGES[current].equals("workshop")) return 9;
                return ++current < PAGES.length ? 3 : 5;
            }
            case 7 -> {
                return DeskDriver.deskReady(screen) ? 8 : state;
            }
            case 9 -> {
                check(screen.width == 320 && screen.height == 240 && mc.getLanguageManager().getSelected().equals("en_us"),
                        "deskcompact requires the 320x240 English window");
                click(screen, ui("more"));
                return 10;
            }
            case 10 -> {
                title(screen, "JournalMenu", JournalLabels.name("@more/workshop"));
                click(screen, JournalLabels.name("@more/skill"));
                return 11;
            }
            case 11, 13 -> {
                checkLessons(mc, screen, state == 13);
                photo(state == 11 ? "desk-lessons" : "desk-cards");
                return state + 1;
            }
            case 12, 14 -> { // Leave the photographed page visible until the next input.
                click(screen, Component.literal(state == 12 ? "›" : "‹"));
                return state + 1;
            }
            case 15 -> {
                checkLessons(mc, screen, false);
                click(screen, ui("back"));
                return 16;
            }
            case 16 -> {
                title(screen, "JournalMenu", JournalLabels.name("@more/workshop"));
                check(button(screen, JournalLabels.name("@more/skill")).active, "lost lessons on return");
                click(screen, ui("back"));
                return 17;
            }
            case 17 -> {
                DeskDriver.expect(screen, "CampScreen");
                check(DeskDriver.control(screen, "ourscraft.desk.do.skills") != null, "lost workshop tab on return");
                log("deskcompact: lessons 8 + 6, cards together, returned to workshop");
                current++;
                return 3;
            }
            default -> throw new AssertionError("unexpected desk step " + state);
        }
    }

    private static void checkLessons(Minecraft mc, Screen screen, boolean second) {
        title(screen, "JournalMenu", JournalLabels.name("@more/skill"));
        var back = button(screen, ui("back"));
        var prev = button(screen, Component.literal("‹"));
        var next = button(screen, Component.literal("›"));
        check(prev.active == second && next.active != second && back.active, "lesson page boundaries");
        check(prev.getX() > screen.width / 2 && prev.getRight() <= next.getX() && next.getRight() <= screen.width
                && prev.getY() == back.getY() && next.getY() == back.getY() && back.getY() > screen.height / 2
                && prev.getWidth() == 29 && next.getWidth() == 32 && prev.getHeight() == 19 && next.getHeight() == 19
                && next.getBottom() <= screen.height, "lesson arrows at lower right");

        // Compare visible rows, not registration order or the menu's private route list.
        var help = button(screen, JournalLabels.name("@help"));
        var navigation = Set.of(back, prev, next, button(screen, Component.literal("×")), help);
        var actions = screen.children().stream().filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
                .filter(b -> b.visible && !navigation.contains(b))
                .sorted(Comparator.comparingInt(AbstractButton::getY).thenComparingInt(AbstractButton::getX)).toList();
        var expected = second ? CARDS : LESSONS;
        check(actions.size() == expected.size(), "expected " + expected.size() + " lesson actions, got " + actions.size());
        for (int i = 0; i < actions.size(); i++) {
            var b = actions.get(i);
            String route = expected.get(i), caption = b.getMessage().getString();
            check(b.active && b.getMessage().equals(JournalLabels.name(route)), "expected " + route + ", got " + caption);
            check(b.getWidth() == 142 && b.getHeight() == 22 && b.getX() >= 0 && b.getRight() <= screen.width
                    && b.getY() >= help.getBottom() && b.getBottom() <= back.getY() - 16, "lesson bounds: " + caption);
            int icon = route.startsWith("@more/") ? 20 : 0;
            check(!caption.isBlank() && !caption.startsWith("craftai.") && mc.font.width(caption) <= b.getWidth() - 6 - icon,
                    "lesson clipping: " + caption);
            if (i % 2 == 1) {
                var left = actions.get(i - 1);
                check(left.getY() == b.getY() && left.getRight() <= b.getX(), "lesson pair: " + caption);
            } else if (i > 0) {
                check(actions.get(i - 1).getBottom() <= b.getY(), "lesson row overlap: " + caption);
            }
        }
    }
}
