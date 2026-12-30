package ourscraft.trial;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import longlong.worksite.JournalLabels;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import static ourscraft.trial.BookControls.*;
import static ourscraft.trial.Trial.*;

/** Open both legacy entrances once. Revisit through the desk, including the actual compact English controls. */
final class GuideStage implements Stage {
    // No term: a reading. No reply: read the terms and cancel. Both: deliberately approve and inspect the reply.
    private record Example(String name, String tab, String button, String route, String term, String reply) {
        String destination() {
            return switch (name) {
                case "sample" -> "shop open minecraft:emerald 3";
                case "relay" -> route + " " + ui("station").getString().strip();
                case "skill" -> "skill teach fuel " + ui("reason.fuel").getString().strip();
                case "hunt" -> route + " Riverside";
                case "album" -> route + " 1";
                default -> route;
            };
        }
    }

    private final List<Example> examples = new ArrayList<>(List.of(
            new Example("wish", "wish", "wish.step0", "wish offer", "wish", null),
            new Example("idle-wish", null, "wish.step1", "wish", null, "wish.intro"),
            new Example("shop", "shop", "shop.step0", "shop open minecraft:iron_ingot 2", "stall", null),
            new Example("sticks", "shop", "shop.step1", "shop open minecraft:stick 3", "stall", null),
            new Example("sample", "shop", "shop.step2", "shop hand 3", "stall", null),
            new Example("stock", "shop", "shop.step3", "shop status", null, "shop.ledger"),
            new Example("relay", "relay", "relay.step0", "relay start blind", "build", null),
            new Example("timber", "relay", "relay.step1", "relay start fusion", "build", null),
            new Example("arch", "relay", "relay.step2", "relay start client gate", "build", null),
            new Example("album", "relay", "relay.step3", "relay record", null, "relay.no_record"),
            new Example("skill", "skill", "skill.step0", "skill teach fuel service", "learn", null),
            new Example("lessons", "skill", "skill.step1", "skill list", null, "skill.help"),
            new Example("hunt", "hunt", "hunt.step0", "journey remember", "draft", null),
            new Example("trip", "trip", "trip.step0", "journey plan high", "travel", null),
            new Example("idle-trip", "trip", "trip.step1", "journey", null, "journey.menu"),
            new Example("factory", "factory", "factory.step0", "factory sprint", "observe", null)));
    private final boolean standalone;

    GuideStage() throws Exception {
        standalone = !Files.readString(Path.of("scenario.txt")).strip().equals("full");
        // In full the next stage owns the very first wish. Only the isolated runs change its state.
        if (standalone) examples.addAll(List.of(
                new Example("offer", null, "wish.step0", "wish offer", "wish", "wish.title"),
                new Example("plan", "trip", "trip.step0", "journey plan high", "travel", "journey.plan"),
                new Example("resume-trip", null, "trip.step1", "journey", null, "journey.plan"),
                new Example("cancel-trip", null, "cancel", "journey cancel", "journey.cancel", "journey.cancelled"),
                new Example("resume-wish", null, "wish.step1", "wish", null, "wish.title"),
                new Example("promise", null, "wish.step1", "wish choose frame", "wish", null),
                new Example("archive", "wish", "wish.step2", "wish list", null, "wish.row")));
    }

    private enum Step { OPEN, DESK, BOOK, PHOTO, CHOOSE, FORM, REVIEW, CONFIRM, RECEIPT, RETURN }
    private Step step = Step.OPEN;
    private int page, prepared = -1, cooldown;
    private volatile boolean pending;
    private volatile String failure;
    private Screen book;
    private BlockPos target;
    private Container chest;
    private List<ItemStack> bag, stock;

    @Override public boolean tick(ServerPlayer player, BlockPos site, Villager buyer, int tick) throws Exception {
        check(tick < 1200, "guide stalled on " + page + ":" + step);
        if (pending) return false;
        check(failure == null, "guide: " + failure);
        if (bag == null) {
            var level = player.serverLevel();
            var counter = site.north(2);
            if (!standalone) level.setBlockAndUpdate(counter, Blocks.CHEST.defaultBlockState());
            chest = (Container) level.getBlockEntity(counter);
            check(chest != null && player.getInventory().countItem(Items.EMERALD) > 0, "sale and sample fixture");
            level.setBlockAndUpdate(site.west(2), Blocks.FURNACE.defaultBlockState());
            bag = snapshot(player.getInventory());
            stock = snapshot(chest);
        }
        unchanged(player.getInventory(), bag);
        unchanged(chest, stock);
        if (page == examples.size()) return true;
        var example = examples.get(page);
        if (page != prepared) {
            prepared = page;
            prepare(player, site, example);
        }
        var mc = Minecraft.getInstance();
        pending = true;
        mc.execute(() -> {
            try { run(mc, example); }
            catch (Throwable e) { failure = example.name() + " " + step + ": " + e; }
            finally { pending = false; }
        });
        return false;
    }

    private static List<ItemStack> snapshot(Container source) {
        var stacks = new ArrayList<ItemStack>();
        for (int i = 0; i < source.getContainerSize(); i++) stacks.add(source.getItem(i).copy());
        return stacks;
    }

    private static void unchanged(Container source, List<ItemStack> before) {
        for (int i = 0; i < before.size(); i++)
            check(ItemStack.matches(source.getItem(i), before.get(i)), "guide changed stock or inventory slot " + i);
    }

    private void prepare(ServerPlayer player, BlockPos site, Example example) throws Exception {
        switch (example.name()) {
            case "timber" -> check(player.setGameMode(GameType.SURVIVAL), "switch to survival materials");
            case "arch" -> check(player.setGameMode(GameType.CREATIVE), "return to creative testing");
            case "promise" -> {
                command(player, "wish accept frame");
                command(player, "wish choose bee");
                command(player, "wish pass bee");
            }
            case "archive" -> {
                check(attempt(player, "wish move frame") == 0, "cancelled review must not change focus");
                command(player, "wish choose frame");
                command(player, "wish pass frame");
                for (String wish : new String[]{"wool", "rail"}) {
                    command(player, "wish offer");
                    command(player, "wish pass " + wish);
                }
                check(attempt(player, "wish offer") == 0, "no repeated offers");
            }
        }
        target = switch (example.name()) {
            case "shop", "sticks", "sample" -> site.north(2);
            case "relay", "timber", "arch" -> site.south().below();
            case "skill", "factory" -> site.west(2);
            default -> null;
        };
        if (target != null) aim(player, target);
    }

    private static Component label(String key) { return Component.translatable("ourscraft.book." + key); }

    private void run(Minecraft mc, Example e) {
        if (cooldown-- > 0) return;
        var screen = mc.screen;
        switch (step) {
            case OPEN -> {
                if (page < 2) {
                    if (screen != null) return;
                    mc.gui.getChat().clearMessages(false);
                    mc.player.connection.sendCommand(page == 0 ? "ourscraft" : "craftai play");
                    step = Step.BOOK;
                } else {
                    click(screen, Component.translatable("ourscraft.desk.enter"));
                    step = Step.DESK;
                }
            }
            case DESK -> {
                if (screen.getClass().getSimpleName().equals("JournalExchange")) return;
                title(screen, "CampScreen", Component.translatable("ourscraft.desk.title"));
                click(screen, Component.translatable("ourscraft.desk.guide"));
                step = Step.BOOK;
            }
            case BOOK -> {
                if (screen == null || screen.getClass().getSimpleName().equals("JournalExchange")) return;
                title(screen, "PlaybookScreen", label("title"));
                book = screen;
                if (e.name().equals("timber")) check(!mc.player.isCreative(), "show survival materials");
                if (e.tab() != null && !e.name().equals("archive")) button(book, label("wish.step0"));
                if (e.tab() != null) click(book, label(e.tab()));
                if (e.name().equals("archive"))
                    check(find(book, label("wish.step0")) == null, "no stale wish button");
                button(book, label(e.button()));
                step = Step.PHOTO;
                cooldown = 5;
            }
            case PHOTO -> {
                photo("guide-" + e.name());
                step = Step.CHOOSE;
                cooldown = 3;
            }
            case CHOOSE -> {
                if (target != null && (!(mc.hitResult instanceof BlockHitResult hit)
                        || hit.getType() != HitResult.Type.BLOCK || !target.equals(hit.getBlockPos()))) return;
                click(book, label(e.button()));
                step = switch (e.name()) {
                    case "shop", "sticks", "sample", "relay", "album", "skill", "hunt" -> Step.FORM;
                    default -> e.term() == null ? Step.RECEIPT : Step.REVIEW;
                };
            }
            case FORM -> {
                form(mc, screen, e);
                click(screen, ui("next"));
                step = e.term() == null ? Step.RECEIPT : Step.REVIEW;
            }
            case REVIEW -> {
                if (!review(screen, e.destination(), e.term())) return;
                if (target != null) {
                    String position = target.getX() + ", " + target.getY() + ", " + target.getZ();
                    check(lines(screen, "craftai.journal.action.block").stream()
                            .anyMatch(line -> line.getString().contains(position)), "reviewed block " + position);
                }
                if (e.reply() == null) {
                    click(screen, ui("cancel"));
                    step = Step.RETURN;
                } else step = Step.CONFIRM;
            }
            case CONFIRM -> {
                click(screen, ui("confirm"));
                step = Step.RECEIPT;
            }
            case RECEIPT -> {
                if (!receipt(screen, e.destination(), e.term() != null, !e.name().equals("album"), e.reply())) return;
                inspect(screen, e);
                click(screen, ui("back"));
                step = Step.RETURN;
            }
            case RETURN -> {
                // Cancellation and an unsuccessful lookup (no saved relay yet) reopen the editor.
                if (screen != book) {
                    title(screen, "JournalForm", JournalLabels.name(e.route()));
                    click(screen, ui("cancel"));
                }
                check(mc.screen == book, "back to original playbook");
                button(book, label(e.button()));
                log("guide " + e.name() + ": " + (e.reply() == null ? "cancelled" : e.reply()));
                if (page == 0 || page + 1 == examples.size()) {
                    click(book, Component.literal("×"));
                    check(mc.screen == null, "close guide to world");
                }
                page++;
                step = Step.OPEN;
            }
        }
    }

    private static void form(Minecraft mc, Screen screen, Example e) {
        title(screen, "JournalForm", JournalLabels.name(e.route()));
        var box = screen.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                .filter(b -> b.visible && b.active).findFirst().orElseThrow();
        switch (e.name()) {
            case "shop", "sticks" -> {
                boolean iron = e.name().equals("shop");
                button(screen, ui("sample", (iron ? Items.IRON_INGOT : Items.STICK).getDescription()));
                check(box.getValue().equals(iron ? "2" : "3"), "preset reserve");
            }
            case "sample" -> {
                check(box.getValue().equals("3"), "sample reserve");
                var sample = ui("sample", Items.EMERALD.getDescription());
                var picker = find(screen, ui("pick_sample"));
                if (picker == null) picker = button(screen, ui("sample", mc.player.getMainHandItem().getItem().getDescription()));
                click(screen, picker);
                title(mc.screen, "Samples", ui("pick_sample"));
                var slots = mc.screen.children().stream().filter(AbstractButton.class::isInstance)
                        .map(AbstractButton.class::cast).filter(b -> b.visible && b.getMessage().getString().isEmpty()).toList();
                check(slots.size() == 36, "actual bag and hotbar");
                var bag = mc.player.getInventory().items;
                int index = 0;
                while (index < slots.size() && !bag.get((index + 9) % 36).is(Items.EMERALD)) index++;
                check(index < slots.size(), "earned emerald sample");
                click(mc.screen, slots.get(index));
                check(mc.screen == screen, "back to sample form");
                button(screen, sample);
            }
            case "album" -> check(box.getValue().equals("1"), "first saved work");
            case "relay" -> check(box.getValue().equals(ui("station").getString()), "default station theme");
            case "skill" -> check(box.getValue().equals(ui("reason.fuel").getString()), "fuel explanation");
            case "hunt" -> {
                check(box.getValue().isEmpty() && !button(screen, ui("next")).active, "blank page cannot advance");
                check(screen.mouseClicked(box.getX() + 4, box.getY() + 4, 0), "focus memory");
                for (char c : "Riverside".toCharArray()) check(screen.charTyped(c, 0), "type memory");
                check(box.getValue().equals("Riverside"), "memory text");
            }
            default -> throw new AssertionError("unexpected form " + e.name());
        }
    }

    private void inspect(Screen screen, Example e) {
        switch (e.name()) {
            case "stock" -> {
                var key = standalone ? "craftai.command.shop.stock" : "craftai.command.shop.closed_plan";
                check(lines(screen, key).getFirst().getString().contains(Items.IRON_INGOT.getDescription().getString()),
                        "cancelled sample preserves the original goods and opening state");
            }
            case "lessons" -> check(lines(screen, "craftai.command.skill.row").isEmpty(), "no premature lesson");
            case "offer", "resume-wish" -> check(lines(screen, "craftai.command.wish.title").getFirst().getString()
                    .contains(Component.translatable("craftai.command.wish.name.frame").getString()), "first-sale wish");
            case "archive" -> check(lines(screen, "craftai.command.wish.row").size() == 5, "all five wish records");
        }
    }
}
