package ourscraft.trial;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import longlong.worksite.JournalLabels;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

import static ourscraft.trial.BlueprintStage.*;
import static ourscraft.trial.BookControls.*;
import static ourscraft.trial.SkillCardStage.*;
import static ourscraft.trial.Trial.*;

/** Two fresh clients. Only the confirmed text and the ordinary relay's JSON cross the process boundary. */
final class CarryStage implements Stage {
    private static final String PLAN = "relay blueprint ";
    private static final Direction[] FRONTS = {Direction.EAST, Direction.WEST, Direction.NORTH};
    private final FurnaceBlockEntity[] kilns = new FurnaceBlockEntity[3];
    private final Consumer<ClientChatReceivedEvent> listener = this::copyButton;
    private volatile String copied;
    private CarryFiles files;
    private SkillCardStage lesson;
    private JournalPreview journal;
    private int step, due;
    private ItemStack main, off;
    private BlockPos center;
    private String token, ticket;

    @Override public boolean tick(ServerPlayer p, BlockPos origin, Villager customer, int tick) throws Exception {
        if (tick == 0) {
            files = new CarryFiles(p.serverLevel().getServer().getServerDirectory());
            main = p.getMainHandItem();
            off = p.getOffhandItem();
            if (files.takeaway()) {
                lesson = new SkillCardStage();
                NeoForge.EVENT_BUS.addListener(ClientChatReceivedEvent.class, listener);
            }
        }
        check(tick < 1500, "portable timeout at step " + step);
        if (tick < due) return false;
        boolean done = lesson != null ? takeaway(p, origin, tick) : unpack(p, origin, tick);
        if (done) {
            p.setItemInHand(InteractionHand.MAIN_HAND, main);
            p.setItemInHand(InteractionHand.OFF_HAND, off);
        }
        return done;
    }

    // Read the actual button payload, never the user's system clipboard or a fabricated export.
    private void copyButton(ClientChatReceivedEvent event) {
        event.getMessage().visit((style, text) -> {
            var click = style.getClickEvent();
            if (click != null && click.getAction() == ClickEvent.Action.COPY_TO_CLIPBOARD
                    && text.equals(click.getValue()) && CARD.equals(text)) copied = click.getValue();
            return Optional.empty();
        }, Style.EMPTY);
    }

    private boolean takeaway(ServerPlayer p, BlockPos origin, int tick) throws Exception {
        switch (step) {
            case 0 -> {
                if (!lesson.teachAndConfirm(p, origin, tick)) return false;
            }
            case 1 -> {
                NeoForge.EVENT_BUS.unregister(listener);
                files.saveCard(copied);
                var page = saved(p);
                var proof = page.getCompound("proof");
                check(page.getString("reason").equals(LOCAL_REASON) && proof.getBoolean("demonstrated")
                        && proof.getList("supports", Tag.TAG_COMPOUND).size() == 2, "source still has both witnesses");
                log("takeaway: confirmed copy button captured; source proof 2/2, private lesson retained locally");
                freshChat();
                plot(p, origin.east(6).north(6));
            }
            case 2 -> {
                aim(p, center.below());
                command(p, "relay start client gate");
                place(p, center, Direction.UP, Blocks.OAK_PLANKS);
                command(p, "relay preview");
            }
            case 3 -> {
                ticket = buttonTicket("/craftai relay follow ");
                if (ticket.isEmpty()) return false;
                command(p, "relay follow " + ticket);
                place(p, center.west(), Direction.UP, Blocks.QUARTZ_BLOCK);
                reject(p, "relay check " + ticket);
                command(p, PLAN + "export carry_gate");
                var gate = files.gate();
                reject(p, PLAN + "export carry_gate");
                check(gate.equals(files.gate()), "duplicate export must not overwrite the drawing");
                frameGate(p);
            }
            case 4 -> {
                if (!heard("已带走：ourscraft-blueprints/carry_gate.json") || !heard("同名图纸已存在")) return false;
                check(heard("你起笔 1 格，图纸 12 格") && heard("还缺 11 格"), "source lock and first paid step");
                photo("takeaway-gate");
                log("takeaway: locked survival relay, 1 opening + 12 planned, 1 paid follow-up; bounded 3x5x3 JSON");
            }
            case 5 -> { return true; } // Deliberately leave the lock live until this client exits.
            default -> throw new AssertionError("bad takeaway step");
        }
        step++;
        due = tick + 14;
        return false;
    }

    private boolean unpack(ServerPlayer p, BlockPos origin, int tick) throws Exception {
        int delay = 12;
        switch (step) {
            case 0 -> {
                token = files.unpack();
                reject(p, "skill show 1");
                reject(p, "relay undo");
                reject(p, PLAN + "check 1");
                // Different Y from every source machine, even if the two fixed-seed spawns coincide.
                var row = origin.north(7).above();
                for (var pos : BlockPos.betweenClosed(row.offset(-7, -1, -3), row.offset(9, -1, 3)))
                    p.serverLevel().setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
                for (int i = 0; i < kilns.length; i++)
                    kilns[i] = furnace(p.serverLevel(), row.offset(6 * i - 6, 0, 0), FRONTS[i]);
                p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.COAL, 3));
                sight(p, 0);
                reject(p, "skill import " + token.replace("oc1.", "oc2."));
                reject(p, "skill show 1");
                command(p, "skill import " + token);
                command(p, "skill show 1");
                reject(p, "skill export 1 confirm");
                reject(p, "skill finish 1");
                sight(p, 1);
                reject(p, "skill exam 1 coal");
                var page = saved(p);
                var proof = page.getCompound("proof");
                check(page.getLong("pos") == kilns[0].getBlockPos().asLong() && page.getString("front").equals("east")
                        && page.getString("direction").equals("south") && page.getString("reason").equals("card")
                        && page.getList("exceptions", Tag.TAG_COMPOUND).isEmpty() && proof.getBoolean("imported")
                        && !proof.getBoolean("demonstrated") && proof.getList("supports", Tag.TAG_COMPOUND).isEmpty(),
                        "new local sight, no old lesson, exceptions, demonstration or witnesses");
            }
            case 1 -> {
                if (!heard("没有待验收的实做") || !heard("还没见你实做")) return false;
                check(heard("本档成绩从零开始") && !heard(LOCAL_REASON), "no private lesson text shown after import");
                check(heard("技能卡格式或环境版本不兼容") && heard("还不能导出"), "visible card refusals");
                check(p.getMainHandItem().getCount() == 3, "no implicit transfer");
                for (var tile : kilns) check(tile.getItem(0).is(Items.COBBLESTONE)
                        && tile.getItem(1).isEmpty() && tile.getItem(2).isEmpty(), "import did not operate a furnace");
                log("unpack: local east-facing example, imported proof 0/2, no demo, early exam and export rejected");
                freshChat();
            }
            case 2, 3, 4 -> {
                int i = step - 2;
                if (i > 0) finish(p, i - 1);
                sight(p, i);
                command(p, i == 0 ? "skill demo 1 coal" : "skill exam 1 coal");
                check(p.getMainHandItem().getCount() == 2 - i && kilns[i].getItem(1).is(Items.COAL),
                        "one local coal debited for furnace " + i);
                delay = 210;
            }
            case 5 -> {
                finish(p, 2);
                command(p, "skill show 1");
                command(p, "skill export 1");
            }
            case 6 -> {
                if (!heard("仅分享第 1 页")) return false;
                check(heard("已有这条规则") && heard("异炉新产出：1/2") && heard("异炉新产出：2/2")
                        && occurrences("炉子多记了 1 次烧制，新出炉 1 块石头") == 3, "three new local results");
                photo("unpack-retest");
                log("unpack: fresh demo + two local transfers, three native recipe receipts, export preview earned again");
                delay = 18;
            }
            case 7 -> {
                if (journal == null) {
                    freshChat(); // The compatibility photo has had 18 ticks. Clear only the HUD, once.
                    journal = new JournalPreview(p, kilns[2].getBlockPos(), FRONTS[2].getClockWise(), tick);
                    return false;
                }
                if (!journal.tick(p, tick)) return false;
                check(saved(p).equals(journal.page) && p.getInventory().save(new ListTag()).equals(journal.inventory),
                        "journal preview changed the imported lesson or inventory");
                for (var tile : kilns) check(tile.getItem(0).isEmpty() && tile.getItem(1).isEmpty()
                        && tile.getItem(2).is(Items.STONE) && tile.getItem(2).getCount() == 1,
                        "journal preview changed a furnace");
                check(occurrences("仅分享第 1 页") == 1 && !heard(CARD), "preview leaked to chat or issued a code");
                log("unpack journal: returned to world, same 2/2 lesson, inventory and three stones; no chat or share");
                plot(p, origin.west(6).south(6).above());
            }
            case 8 -> {
                aim(p, center.below());
                reject(p, PLAN + "import carry_future");
                command(p, PLAN + "import carry_gate");
                reject(p, PLAN + "import carry_gate");
            }
            case 9 -> {
                ticket = buttonTicket("/craftai " + PLAN + "approve ");
                String key = "craftai.command.relay.active";
                String active = Component.translatable(key).getString();
                check(!active.isBlank() && !active.equals(key), "missing duplicate-import refusal: " + key);
                if (ticket.isEmpty() || !heard(active)) return false;
                check(heard("读不到合规图纸") && heard("carry_gate.json · 已建 0/13，亲手 0"),
                        "wrong format rejected; no source occupancy or credit");
                reject(p, PLAN + "check " + ticket);
                reject(p, "relay confirm " + ticket);
                checkEmpty(p);
                command(p, PLAN + "approve " + ticket);
                reject(p, PLAN + "approve " + ticket);
                checkEmpty(p);
            }
            case 10 -> {
                if (!heard("已锁定图纸 " + ticket) || !heard("已锁图。想换图")) return false;
                check(heard("还没锁图"), "fresh local approval required even with the right number");
                place(p, center, Direction.UP, Blocks.OAK_PLANKS);
                place(p, center.west(), Direction.UP, Blocks.QUARTZ_BLOCK);
                check(p.getMainHandItem().isEmpty() && p.getOffhandItem().isEmpty(), "two survival debits");
                reject(p, PLAN + "check " + ticket);
                frameGate(p);
            }
            case 11 -> {
                if (!heard("已建 2/13，亲手 2，代填或待核实的新方块 0") || !heard("还不能记作亲手搭成")) return false;
                photo("unpack-gate");
                log("unpack: local approval only, two paid placements at the new site; 2/13, not complete");
            }
            case 12 -> {
                command(p, PLAN + "cancel");
                return true;
            }
            default -> throw new AssertionError("bad unpack step");
        }
        step++;
        due = tick + delay;
        return false;
    }

    private void sight(ServerPlayer p, int i) {
        aimFrom(p, kilns[i], FRONTS[i].getClockWise());
    }

    private void finish(ServerPlayer p, int i) throws Exception {
        sight(p, i);
        var tile = kilns[i];
        check(tile.getItem(0).isEmpty() && tile.getItem(1).isEmpty() && tile.getItem(2).is(Items.STONE)
                && tile.getItem(2).getCount() == 1, "new local stone at " + i);
        command(p, "skill finish 1");
        var page = saved(p);
        var proof = page.getCompound("proof");
        var rows = proof.getList("supports", Tag.TAG_COMPOUND);
        check(proof.getBoolean("imported") && proof.getBoolean("demonstrated") && rows.size() == i,
                "new support count after local furnace " + i);
        for (int n = 0; n < i; n++)
            check(rows.getCompound(n).getLong("pos") == kilns[n + 1].getBlockPos().asLong(), "local witness " + n);
        if (i < 2) reject(p, "skill export 1");
        if (i == 1) {
            reject(p, "skill import " + token);
            check(saved(p).equals(page), "duplicate import must preserve the newly earned 1/2");
        }
    }

    private void plot(ServerPlayer p, BlockPos at) {
        check(p.setGameMode(GameType.SURVIVAL), "original creative fixture switched to survival");
        center = at;
        for (var pos : BlockPos.betweenClosed(center.offset(-4, -1, -4), center.offset(4, -1, 4)))
            p.serverLevel().setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Blocks.QUARTZ_BLOCK));
        p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Blocks.OAK_PLANKS));
        stand(p, center.south(2));
        log("portable gate center " + center.toShortString());
    }

    private void frameGate(ServerPlayer p) {
        stand(p, center.south(4));
        aim(p, center.above(2));
    }

    private void checkEmpty(ServerPlayer p) {
        for (var pos : BlockPos.betweenClosed(center.offset(-1, 0, -1), center.offset(1, 4, 1)))
            check(p.serverLevel().isEmptyBlock(pos), "approval must not build");
        check(p.getMainHandItem().getCount() == 1 && p.getOffhandItem().getCount() == 1, "stock still in both hands");
    }

    /** Keep the third furnace in sight. Route strings identify expected controls and receipts only. */
    private static final class JournalPreview {
        private static final String PREVIEW = "skill export 1";
        private static final String SHARE = PREVIEW + " confirm";
        private enum Phase {
            OPEN, DESK, WORKSHOP, MORE, LESSONS, EXPORT, FORM, REVIEW, RESULT, PHOTO,
            BACK, LEAVE_SKILLS, LEAVE_WORKSHOP, CLOSE, WORLD, DONE
        }

        private final BlockPos target;
        private final Direction face;
        private final CompoundTag page;
        private final ListTag inventory;
        private Phase phase = Phase.OPEN;
        private CompletableFuture<Phase> input;
        private int since, next;
        private boolean chatOpened;
        private final Consumer<ScreenEvent.Opening> guard = event -> {
            if (event.getNewScreen() instanceof ChatScreen) chatOpened = true;
        };

        JournalPreview(ServerPlayer player, BlockPos target, Direction face, int tick) throws Exception {
            this.target = target;
            this.face = face;
            page = saved(player);
            inventory = player.getInventory().save(new ListTag());
            since = tick;
            next = tick + 5;
        }

        boolean tick(ServerPlayer player, int tick) {
            check(tick - since < 180, "unpack journal stalled at " + phase + " facing " + target.toShortString());
            if (input != null) {
                if (!input.isDone()) return false;
                var completed = input.join();
                input = null;
                if (completed != phase) {
                    log("unpack journal @" + tick + ": " + phase + " -> " + completed);
                    phase = completed;
                    since = tick;
                }
                next = tick + 5; // Leave a rendered frame between inputs, even after a slow client task.
                return phase == Phase.DONE;
            }
            if (tick < next) return false;
            var server = player.serverLevel().getServer();
            var owner = player.getUUID();
            var dimension = player.serverLevel().dimension();
            var mc = Minecraft.getInstance();
            input = mc.submit(() -> {
                check(mc.getSingleplayerServer() == server && !server.isPublished() && mc.player != null
                        && owner.equals(mc.player.getUUID()) && mc.level != null && dimension.equals(mc.level.dimension()),
                        "unpack journal session changed");
                check(!chatOpened && !(mc.screen instanceof ChatScreen), "unexpected chat at " + phase);
                return mc.getOverlay() == null ? drive(mc) : phase;
            });
            return false;
        }

        private boolean aimed(Minecraft mc) {
            return mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                    && target.equals(hit.getBlockPos()) && hit.getDirection() == face;
        }

        private Phase drive(Minecraft mc) {
            var s = mc.screen;
            switch (phase) {
                case OPEN -> {
                    if (s != null || !mc.isWindowActive() || !aimed(mc)) return phase;
                    mc.getToasts().clear();
                    NeoForge.EVENT_BUS.addListener(ScreenEvent.Opening.class, guard);
                    KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(InputConstants.KEY_J));
                    return Phase.DESK;
                }
                case DESK -> {
                    if (!DeskDriver.deskReady(s)) return phase;
                    DeskDriver.press(s, "ourscraft.desk.workshop");
                    return Phase.WORKSHOP;
                }
                case WORKSHOP -> {
                    DeskDriver.expect(s, "CampScreen");
                    click(s, ui("more"));
                    return Phase.MORE;
                }
                case MORE -> {
                    title(s, "JournalMenu", JournalLabels.name("@more/workshop"));
                    click(s, JournalLabels.name("@more/skill"));
                    return Phase.LESSONS;
                }
                case LESSONS -> {
                    verifyLessons(s);
                    photo("unpack-lessons");
                    return Phase.EXPORT;
                }
                case EXPORT -> {
                    check(aimed(mc), "lost the final exam furnace before choosing preview");
                    click(s, JournalLabels.name(PREVIEW));
                    return Phase.FORM;
                }
                case FORM -> {
                    title(s, "JournalForm", JournalLabels.name(PREVIEW));
                    var pages = s.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                            .filter(b -> b.visible && b.active && b.getMessage().equals(ui("page")))
                            .map(EditBox::getValue).toList();
                    check(pages.equals(List.of("1")), "expected lesson page 1, got " + pages);
                    click(s, ui("next"));
                    return Phase.REVIEW;
                }
                case REVIEW -> {
                    if (!review(s, PREVIEW, "lesson")) return phase;
                    pageOne(s.getTitle(), "预览技能卡");
                    check(lines(s, "craftai.journal.action.block").getFirst().getString().contains(target.toShortString())
                            && !lines(s, "craftai.journal.action.share").isEmpty(), "wrong furnace or sharing terms");
                    click(s, ui("confirm")); // Approve only the preview, not the next action on its receipt.
                    return Phase.RESULT;
                }
                case RESULT -> {
                    if (!receipt(s, PREVIEW, true, true, "skillcard.preview")) return phase;
                    return Phase.PHOTO;
                }
                case PHOTO -> {
                    verifyPreview(s);
                    photo("unpack-journal");
                    return Phase.BACK;
                }
                case BACK -> {
                    click(s, ui("back"));
                    return Phase.LEAVE_SKILLS;
                }
                case LEAVE_SKILLS, LEAVE_WORKSHOP -> {
                    boolean skills = phase == Phase.LEAVE_SKILLS;
                    title(s, "JournalMenu", JournalLabels.name(skills ? "@more/skill" : "@more/workshop"));
                    click(s, ui("back"));
                    return skills ? Phase.LEAVE_WORKSHOP : Phase.CLOSE;
                }
                case CLOSE -> {
                    DeskDriver.expect(s, "CampScreen");
                    click(s, Component.literal("×"));
                    return Phase.WORLD;
                }
                case WORLD -> {
                    NeoForge.EVENT_BUS.unregister(guard);
                    check(s == null, "unpack journal did not close to the world");
                    return Phase.DONE;
                }
                default -> throw new AssertionError("unexpected unpack journal phase " + phase);
            }
        }

        private static void verifyLessons(Screen s) {
            title(s, "JournalMenu", JournalLabels.name("@more/skill"));
            check(s.width == 550 && s.height == 325, "expected 550x325, got " + s.width + "x" + s.height);
            check(find(s, Component.literal("‹")) == null && find(s, Component.literal("›")) == null,
                    "normal lessons menu must not have page arrows");
            var close = button(s, Component.literal("×"));
            var help = button(s, JournalLabels.name("@help"));
            var back = button(s, ui("back"));
            check(close.getY() >= 0 && help.getY() >= 0 && back.getBottom() <= s.height,
                    "lessons header or footer outside the screen");
            long count = s.children().stream().filter(child -> child instanceof AbstractButton b && b.visible
                    && b != close && b != help && b != back).count();
            check(count == 14, "expected all 14 lesson actions at once, got " + count);

            // Check visual reading order, independently of the order in which widgets were registered.
            var grid = List.of("skill list", "skill show", "@more/teach", "skill review", "skill counter",
                    "skill revise", "skill restore", "skill forget", "skill demo 1 coal", "skill exam 1 coal",
                    "skill finish", "skill cancel", "skill export", "skill import").stream()
                    .map(route -> button(s, JournalLabels.name(route))).toList();
            // The title band extends 5 px below its controls. The help text starts 16 px above Back.
            int titleBottom = Math.max(close.getBottom(), help.getBottom()) + 5;
            int hintTop = back.getY() - 16;
            for (int i = 0; i < grid.size(); i++) {
                var b = grid.get(i);
                plain(b.getMessage());
                String label = b.getMessage().getString();
                check(b.active && b.getWidth() == 181 && b.getHeight() == 22 && b.getX() >= 0 && b.getRight() <= s.width
                        && b.getY() > titleBottom && b.getBottom() < hintTop,
                        "clipped, resized or disabled lesson action: " + label + " at " + b.getX() + "," + b.getY());
                if (i % 2 == 1) {
                    var left = grid.get(i - 1);
                    check(left.getY() == b.getY() && left.getRight() < b.getX(), "wrong column for " + label);
                }
                if (i >= 2) {
                    var above = grid.get(i - 2);
                    check(above.getX() == b.getX() && above.getBottom() < b.getY(), "wrong row for " + label);
                }
            }
            log("unpack journal: 550x325, 14 actions without paging, title ends " + titleBottom + ", grid "
                    + grid.getFirst().getY() + ".." + grid.getLast().getBottom() + ", hint starts " + hintTop);
        }

        private static void pageOne(Component component, String action) {
            String text = component.getString();
            check(text.contains(action) && text.contains("第 1 页") && !text.contains("号"),
                    "expected " + action + " with lesson page 1, got " + text);
        }

        private static void verifyPreview(Screen s) {
            title(s, "JournalExchange", JournalLabels.label(PREVIEW));
            pageOne(s.getTitle(), "预览技能卡");
            check(find(s, Component.literal("↑")) == null, "rule and deadline must fit in one teaching photo");
            var rule = lines(s, "craftai.command.skillcard.preview").getFirst().getString();
            var prompts = lines(s, "craftai.command.skillcard.confirm");
            check(prompts.size() == 1, "expected one visible skill-card deadline, got " + prompts);
            var hint = prompts.getFirst().getString();
            check(List.of("第 1 页", "minecraft:furnace", "添燃料", "左侧", "燃料槽", "mc1211", "圆石烧石头", "200 刻",
                    "异炉实考").stream().allMatch(rule::contains), "wrong skill rule: " + rule);
            var generate = button(s, JournalLabels.label(SHARE));
            pageOne(generate.getMessage(), "生成技能卡");
            check(hint.contains("保持对准") && hint.contains("30 秒") && hint.contains("生成技能卡"),
                    "missing aim, deadline or next step: " + hint);
            check(generate.active && generate.getX() >= 0 && generate.getY() >= 0 && generate.getRight() <= s.width
                    && generate.getBottom() <= s.height && find(s, ui("copy")) == null,
                    "expected an accessible generate button, never a copy button");
            // Include extra literal rows, not just the two translated lines, in the command-leak check.
            try {
                var body = s.getClass().getDeclaredField("body");
                body.setAccessible(true);
                for (var line : (List<?>) body.get(s)) plain((Component) line);
            } catch (ReflectiveOperationException error) {
                throw new AssertionError("cannot read JournalExchange.body", error);
            }
            plain(s.getTitle());
            for (var child : s.children()) if (child instanceof AbstractButton b && b.visible) plain(b.getMessage());
            log("unpack journal: " + rule + " " + hint + " [" + generate.getMessage().getString() + "]");
        }

        private static void plain(Component line) {
            String text = line.getString();
            check(!text.contains("/") && !text.contains("craftai.") && !text.contains(CARD) && !text.contains(LOCAL_REASON),
                    "unexpected command, untranslated key, card code or private note in preview: " + text);
        }
    }
}
