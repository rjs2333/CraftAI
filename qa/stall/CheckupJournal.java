package ourscraft.trial;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import longlong.worksite.JournalLabels;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import static ourscraft.trial.BookControls.*;
import static ourscraft.trial.CheckupStage.QUOTE;
import static ourscraft.trial.CheckupStage.text;
import static ourscraft.trial.Trial.*;

/** Read the same blocked furnace or ME network as the command fixture, this time from the player's journal. */
final class CheckupJournal {
    enum Visit { FURNACE, ABSENT, READY }
    private enum Step { OPEN, DESK, WORKSHOP, CARD, DETAIL, PICK, QUOTE, ESTIMATE, BACK, CLOSE, WORLD, DONE }
    private final BlockPos target;
    private final Visit visit;
    private final DeskDriver exchange = new DeskDriver();
    private Step step = Step.OPEN;
    private CompletableFuture<Step> input;
    private int next, since;
    private Screen desk;

    CheckupJournal(BlockPos target, Visit visit) {
        this.target = target;
        this.visit = visit;
    }

    boolean tick(ServerPlayer player, int tick) {
        if (input != null) {
            if (!input.isDone()) return false;
            var completed = input.join();
            input = null;
            if (completed != step) since = tick;
            step = completed;
        }
        if (step == Step.DONE) {
            log("checkup journal: " + visit + " at " + target.toShortString() + ", back in world");
            return true;
        }
        if (since == 0) since = tick;
        check(tick - since < 260, "checkup journal stalled: " + visit + " " + step);
        if (tick < next) return false;
        var server = player.serverLevel().getServer();
        var owner = player.getUUID();
        var dimension = player.serverLevel().dimension();
        var mc = Minecraft.getInstance();
        input = mc.submit(() -> {
            check(mc.getSingleplayerServer() == server && !server.isPublished() && mc.player != null
                    && owner.equals(mc.player.getUUID()) && mc.level != null && dimension.equals(mc.level.dimension()),
                    "checkup journal owner or world changed");
            check(!(mc.screen instanceof ChatScreen), "unexpected checkup chat at " + step);
            return mc.getOverlay() == null ? drive(mc) : step;
        });
        next = tick + 4;
        return false;
    }

    private Step drive(Minecraft mc) {
        var s = mc.screen;
        switch (step) {
            case OPEN -> {
                if (s != null || !mc.isWindowActive() || !(mc.hitResult instanceof BlockHitResult hit)
                        || hit.getType() != HitResult.Type.BLOCK || !target.equals(hit.getBlockPos())
                        || hit.getDirection() != Direction.SOUTH) return step;
                KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(InputConstants.KEY_J));
                return Step.DESK;
            }
            case DESK -> {
                if (!DeskDriver.deskReady(s)) return step;
                desk = s;
                DeskDriver.press(s, "ourscraft.desk.workshop");
                return Step.WORKSHOP;
            }
            case WORKSHOP -> {
                check(s == desk, "workshop tab on original journal");
                if (visit == Visit.FURNACE) {
                    DeskDriver.press(s, "ourscraft.desk.do.look");
                    return Step.CARD;
                }
                DeskDriver.press(s, "ourscraft.desk.do.quote");
                return Step.PICK;
            }
            case CARD -> {
                if (!receipt(s, "checkup", false, true, "checkup.card")) return step;
                check(lines(s, "craftai.command.checkup.card").getFirst().getString().contains(text("result.output")),
                        "machine card identifies the blocked output");
                click(s, JournalLabels.label("checkup detail"));
                return Step.DETAIL;
            }
            case DETAIL -> {
                if (!receipt(s, "checkup detail", false, true, "checkup.stamp")) return step;
                var evidence = lines(s, "craftai.command.checkup.stamp").getFirst().getString();
                check(evidence.contains("minecraft:furnace") && evidence.contains(target.toShortString())
                        && evidence.contains(text("stack", "minecraft:cobblestone", 8))
                        && evidence.contains(text("stack", "minecraft:glass", 1))
                        && evidence.contains(text("stack", "minecraft:stone", 1))
                        && evidence.contains(text("incompatible")), "wrong furnace evidence: " + evidence);
                photo("checkup-journal-furnace");
                return Step.BACK;
            }
            case PICK -> {
                title(s, "JournalPickerScreen", picker("title.quote"));
                check(!button(s, picker("quote")).active, "no estimate without a product");
                click(s, Items.STONE.getDefaultInstance().getHoverName());
                for (int i = 1; i < 4; i++) click(s, Component.literal("+"));
                var quantity = s.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                        .filter(b -> b.visible && b.active && b.getMessage().equals(picker("quantity")))
                        .findFirst().orElseThrow();
                check(quantity.getValue().equals("4"), "four stone selected");
                return Step.QUOTE;
            }
            case QUOTE -> {
                click(s, picker("quote"));
                return Step.ESTIMATE;
            }
            case ESTIMATE -> {
                if (visit == Visit.ABSENT) {
                    if (!receipt(s, QUOTE, false, false, "checkup.quote.absent")) return step;
                    photo("checkup-journal-absent");
                } else {
                    if (!exchange.result(s, QUOTE, false) || !lines(s, "craftai.command.checkup.quote.pending").isEmpty())
                        return step;
                    if (DeskDriver.readMore(s)) return step;
                    var estimate = estimate(s);
                    check(estimate.contains(text("quote.result", "minecraft:stone", 4, text("quote.ready")))
                            && estimate.contains("ae2:pattern_provider") && estimate.contains(target.toShortString())
                            && estimate.contains(text("cpu.ready"))
                            && estimate.contains(text("quote.used", "minecraft:cobblestone" + text("unit.item", 4))),
                            "wrong read-only ME estimate: " + estimate);
                    photo("checkup-journal-ae2");
                }
                return Step.BACK;
            }
            case BACK -> {
                click(s, ui("back"));
                if (visit != Visit.FURNACE) {
                    title(mc.screen, "JournalPickerScreen", picker("title.quote"));
                    click(mc.screen, CommonComponents.GUI_CANCEL);
                }
                return Step.CLOSE;
            }
            case CLOSE -> {
                check(s == desk, "back to the same workshop");
                click(s, Component.literal("×"));
                return Step.WORLD;
            }
            case WORLD -> {
                check(s == null, "checkup journal did not close");
                return Step.DONE;
            }
            default -> throw new AssertionError("unexpected journal step " + step);
        }
    }

    private static Component picker(String key) {
        return Component.translatable("craftai.journal.picker." + key);
    }

    // Async estimates replace the pending card with a single literal component, not a translation key.
    // Read only this page's displayed body. Never ask the ME network for another calculation.
    private static String estimate(Screen screen) {
        try {
            var field = screen.getClass().getDeclaredField("body");
            field.setAccessible(true);
            var lines = (List<?>)field.get(screen);
            check(lines.size() == 1, "expected one ME response");
            return ((Component)lines.getFirst()).getString();
        } catch (ReflectiveOperationException error) {
            throw new AssertionError("cannot read JournalExchange.body", error);
        }
    }
}
