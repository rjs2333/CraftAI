package ourscraft.trial;

import java.nio.file.Files;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import static ourscraft.trial.BookControls.*;
import static ourscraft.trial.Trial.*;

/** An isolated client, its real dispatcher, a portable drawing and sixteen vanilla survival debits. */
final class BlueprintStage implements Stage {
    private static final String ROOT = "relay blueprint ";
    private static final String APPROVE = "/craftai " + ROOT + "approve ";
    private int step, due, woolSlot;
    private BlockPos center, camera;
    private ItemStack previousMain, previousOff;
    private String ticket;
    private volatile String failure;
    private volatile boolean pending, submitted;
    private Screen desk;
    private int ui, cooldown;

    @Override public boolean tick(ServerPlayer p, BlockPos origin, Villager customer, int tick) throws Exception {
        check(failure == null, "blueprint UI: " + failure);
        check(tick < 800, "blueprint timeout at " + step + " / UI " + ui);
        if (tick < due) return false;
        var level = p.serverLevel();
        int delay = 10;
        switch (step) {
            case 0 -> {
                check(p.isCreative(), "new creative fixture");
                center = origin.west(5).south(4);
                camera = center.east(3).south(7).above(3);
                for (var pos : BlockPos.betweenClosed(center.offset(-4, -1, -4), center.offset(4, -1, 4)))
                    level.setBlockAndUpdate(pos, Blocks.DIRT.defaultBlockState());
                level.setBlockAndUpdate(camera.below(), Blocks.STONE.defaultBlockState());
                stand(p, center.south(2));
                delay = 18;
            }
            case 1 -> {
                aim(p, center.below());
                check(level.getServer().getCommands().getDispatcher().execute("ourscraft relay blueprint",
                        p.createCommandSourceStack()) == 1, "public workbench command");
                command(p, ROOT + "porch");
                command(p, ROOT + "export lamp_trial");
                reject(p, ROOT + "export lamp_trial");
                var file = level.getServer().getServerDirectory().resolve("ourscraft-blueprints/lamp_trial.json");
                var exported = Files.readString(file);
                check(exported.contains("minecraft:sea_lantern") && exported.contains("ourscraft:blueprint/1")
                        && !exported.contains("owner") && !exported.contains("dimension")
                        && !exported.contains("center") && !exported.contains(p.getUUID().toString()), "geometry only");
                reject(p, "relay confirm 1");
                reject(p, "relay undo");
                check(count(p) == 0, "creative preview must not build");
                command(p, ROOT + "cancel");
                check(p.setGameMode(GameType.SURVIVAL), "switch to survival before importing");
                previousMain = p.getMainHandItem();
                previousOff = p.getOffhandItem();
                p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Blocks.COBBLESTONE, 2));
                p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Blocks.OAK_PLANKS, 8));
                woolSlot = p.getInventory().getFreeSlot();
                check(woolSlot >= 0, "wool slot");
                p.getInventory().setItem(woolSlot, new ItemStack(Blocks.WHITE_WOOL, 5));
            }
            case 2 -> {
                check(suggestion(APPROVE).isEmpty() && heard("创造模式可审图"), "no creative approval button");
                level.setBlockAndUpdate(center.west(2).below(), Blocks.DEEPSLATE.defaultBlockState());
                level.setBlockAndUpdate(center.east(2), Blocks.COBBLESTONE.defaultBlockState());
                aim(p, center.below());
                command(p, ROOT + "import lamp_trial");
            }
            case 3 -> {
                if (!heard("下方是深板岩") || !heard("已有建筑，仅能比对")) return false;
                check(suggestion(APPROVE).isEmpty(), "blocked and partially prebuilt preview cannot be approved");
                command(p, ROOT + "cancel");
                level.setBlockAndUpdate(center.west(2).below(), Blocks.DIRT.defaultBlockState());
                level.setBlockAndUpdate(center.east(2), Blocks.AIR.defaultBlockState());
                aim(p, center.below());
                command(p, ROOT + "import lamp_trial");
                reject(p, "relay start fusion");
                reject(p, "relay undo");
            }
            case 4 -> {
                if (!nextTicket()) return false;
                check(heard("随身 8，缺 0") && heard("随身 0，缺 1"), "inventory, offhand and the missing lamp");
                check(count(p) == 0 && p.getMainHandItem().getCount() == 2, "no preview debit");
                // A change to the reserved passage must invalidate the approval, even outside the material list.
                level.setBlockAndUpdate(center, Blocks.OAK_STAIRS.defaultBlockState());
                reject(p, ROOT + "approve " + ticket);
                check(level.getBlockState(center).is(Blocks.OAK_STAIRS), "occupied air never overwritten");
                level.setBlockAndUpdate(center, Blocks.AIR.defaultBlockState());
                reject(p, ROOT + "approve " + ticket);
                command(p, ROOT + "refresh");
            }
            case 5 -> {
                var old = ticket;
                if (!nextTicket()) return false;
                reject(p, ROOT + "approve " + old);
                reject(p, "relay confirm " + ticket);
                check(heard("错放或占空格 1") && count(p) == 0, "conflict receipt and no creative bypass");
                freshChat();
                command(p, ROOT + "view");
            }
            case 6 -> {
                check(count(p) == 0 && p.getMainHandItem().is(Blocks.COBBLESTONE.asItem())
                        && p.getMainHandItem().getCount() == 2 && p.getOffhandItem().is(Blocks.OAK_PLANKS.asItem())
                        && p.getOffhandItem().getCount() == 8 && p.getInventory().getItem(woolSlot).is(Blocks.WHITE_WOOL.asItem())
                        && p.getInventory().getItem(woolSlot).getCount() == 5, "review, cancellation and locking never build or debit");
                if (pending) return false;
                if (!submitted) {
                    var mc = Minecraft.getInstance();
                    pending = true;
                    mc.execute(() -> {
                        try { interact(mc); }
                        catch (Throwable e) { failure = e.toString(); }
                        finally { pending = false; }
                    });
                    return false;
                }
                reject(p, ROOT + "approve " + ticket);
                reject(p, ROOT + "check " + ticket);
                check(count(p) == 0, "button and explicit approval did not build");
                // Deliberately inject another actor's matching block: correct geometry, zero owner receipts.
                level.setBlockAndUpdate(center.west(2), Blocks.COBBLESTONE.defaultBlockState());
                reject(p, ROOT + "check " + ticket);
                stand(p, camera);
                aim(p, center.above());
            }
            case 7 -> {
                if (!heard("已建 1/16，亲手 0，代填或待核实的新方块 1")) return false;
                photo("blueprint-conflict");
                delay = 15;
            }
            case 8 -> {
                stand(p, center.south(2));
                check(p.canInteractWithBlock(center.west(2), 0) && p.gameMode.destroyBlock(center.west(2)),
                        "remove only the injected fixture");
                for (var foot : new BlockPos[]{center.west(2), center.east(2)}) {
                    place(p, foot, Direction.UP, Blocks.COBBLESTONE);
                    place(p, foot.above(), Direction.UP, Blocks.OAK_PLANKS);
                }
                command(p, ROOT + "status");
                check(count(p) == 4 && p.getMainHandItem().isEmpty() && p.getOffhandItem().getCount() == 6,
                        "both footings and the first two beams debited");
            }
            case 9 -> {
                if (!heard("已建 4/16，亲手 4")) return false;
                p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Blocks.CHEST));
                place(p, center, Direction.UP, Blocks.CHEST);
                delay = 22; // Let two regular server audits see the chest in the passage.
            }
            case 10 -> {
                reject(p, ROOT + "check " + ticket);
                check(level.getBlockState(center).is(Blocks.CHEST), "verification never removes the chest");
            }
            case 11 -> {
                if (!heard("再用原编号核对") || occurrences("已建 4/16，亲手 4") < 2) return false;
                check(p.canInteractWithBlock(center, 0) && p.gameMode.destroyBlock(center)
                        && level.isEmptyBlock(center), "owner cleared temporary storage");
                command(p, ROOT + "status");
            }
            case 12 -> {
                if (occurrences("已建 4/16，亲手 4") < 3) return false;
                check(suggestion("/craftai " + ROOT + "check ").equals("craftai " + ROOT + "check " + ticket),
                        "same approval after clearing the chest");
                log("PASS blueprint temporary chest blocked two audits, four hand receipts retained after removal");
                var west = center.west(2);
                var east = center.east(2);
                stand(p, west.above(2));
                place(p, east.above(2), Direction.UP, Blocks.OAK_PLANKS);
                stand(p, east.above(3));
                place(p, west.above(2), Direction.UP, Blocks.OAK_PLANKS);
                place(p, west.above(3), Direction.UP, Blocks.OAK_PLANKS);
                stand(p, west.above(4));
                place(p, east.above(3), Direction.UP, Blocks.OAK_PLANKS);
                stand(p, center.south(2));
                place(p, center.west().above(3), Direction.EAST, Blocks.OAK_PLANKS);
                place(p, center.east().above(3), Direction.WEST, Blocks.OAK_PLANKS);
                check(p.getOffhandItem().isEmpty() && count(p) == 10, "all eight planks used");
                p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Blocks.SEA_LANTERN));
                place(p, center.above(3), Direction.EAST, Blocks.SEA_LANTERN);
                p.setItemInHand(InteractionHand.MAIN_HAND, p.getInventory().removeItemNoUpdate(woolSlot));
                for (int x = -2; x <= 2; x++) {
                    var at = center.offset(x, 3, -1);
                    stand(p, center.offset(x, 0, -3));
                    place(p, at, Direction.NORTH, Blocks.WHITE_WOOL);
                }
                check(p.getMainHandItem().isEmpty() && count(p) == 16 && level.isEmptyBlock(center), "complete clear doorway");
                command(p, ROOT + "check " + ticket);
                reject(p, ROOT + "check " + ticket);
                stand(p, camera);
                aim(p, center.above());
                delay = 20;
            }
            case 13 -> {
                if (!heard("亲手搭成 · 16 格") || !heard("门廊的灯亮了")) return false;
                check(suggestion("/craftai shop status").equals("craftai shop status"), "doorway leads back to the shop ledger");
                photo("blueprint-built");
                delay = 14;
            }
            case 14 -> {
                stand(p, center.south(2));
                aim(p, center.below());
                command(p, ROOT + "import lamp_trial");
                reject(p, ROOT + "check " + ticket);
            }
            case 15 -> {
                if (!heard("已建 16/16，亲手 0") || !heard("造型已齐")) return false;
                command(p, ROOT + "cancel");
                p.setItemInHand(InteractionHand.MAIN_HAND, previousMain);
                p.setItemInHand(InteractionHand.OFF_HAND, previousOff);
                check(p.setGameMode(GameType.CREATIVE) && count(p) == 16, "end survey without changes");
                stand(p, origin);
                log("PASS blueprint: JSON reuse, live stock, workbench clicks, stale and external fill, 16 hand debits, no double credit");
                return true;
            }
            default -> throw new AssertionError("blueprint step " + step);
        }
        step++;
        due = tick + delay;
        return false;
    }

    private boolean nextTicket() {
        String next = buttonTicket(APPROVE);
        if (next.isEmpty() || next.equals(ticket)) return false;
        ticket = next;
        return true;
    }

    static String buttonTicket(String prefix) {
        var click = suggestion(prefix);
        if (click.isEmpty()) return "";
        var number = click.substring(prefix.length() - 1); // Trial removes the leading slash.
        check(number.matches("[0-9]+"), "numeric approval");
        return number;
    }

    private void interact(Minecraft mc) {
        if (cooldown-- > 0) return;
        var screen = mc.screen;
        if (screen == null && ui == 0) return;
        if (ui <= 6 || ui == 8 || ui == 12) {
            title(screen, "BlueprintScreen", Component.translatable("craftai.command.blueprint.file", "lamp_trial.json"));
            if (ui == 0) desk = screen;
            else check(screen == desk, "return to the same drawing");
        }
        String route = ROOT + "approve " + ticket;
        switch (ui) {
            case 0 -> photo("blueprint-front");
            case 1 -> press(screen, "view.side");
            case 2 -> press(screen, "view.top");
            case 3 -> press(screen, "view.layer");
            case 4 -> photo("blueprint-cutaway");
            case 5 -> press(screen, "layer", 1);
            case 6, 8 -> press(screen, "button.approve", ticket);
            case 7 -> {
                if (!review(screen, route, "blueprint")) return;
                click(screen, ui("cancel"));
            }
            case 9 -> {
                if (!review(screen, route, "blueprint")) return;
                photo("blueprint-review");
            }
            case 10 -> {
                if (!review(screen, route, "blueprint")) return;
                click(screen, ui("confirm"));
            }
            case 11 -> {
                if (!receipt(screen, route, true, true, "blueprint.approved")) return;
                String key = "craftai.command.blueprint.approved";
                var approved = lines(screen, key);
                check(approved.size() == 1 && approved.getFirst().getString().equals(
                        Component.translatable(key, ticket).getString()), "locked exactly the reviewed sheet " + ticket);
                click(screen, ui("back"));
            }
            case 12 -> {
                press(screen, "close");
                check(mc.screen == null, "return to building in the world");
                submitted = true;
            }
            default -> throw new AssertionError("blueprint UI " + ui);
        }
        ui++;
        cooldown = 6;
    }

    private static void press(Screen screen, String key, Object... args) {
        click(screen, Component.translatable("craftai.command.blueprint." + key, args));
    }

    private int count(ServerPlayer p) {
        int n = 0;
        for (var at : BlockPos.betweenClosed(center.offset(-2, 0, -1), center.offset(2, 3, 0)))
            if (!p.serverLevel().isEmptyBlock(at)) n++;
        return n;
    }

    static void stand(ServerPlayer p, BlockPos at) {
        p.teleportTo(at.getX() + .5, at.getY(), at.getZ() + .5);
    }

    static void reject(ServerPlayer p, String command) throws Exception {
        check(attempt(p, command) == 0, "unexpected success: " + command);
    }

    static void place(ServerPlayer p, BlockPos at, Direction face, Block block) {
        var level = p.serverLevel();
        var support = at.relative(face.getOpposite());
        var point = Vec3.atCenterOf(support).add(face.getStepX() * .49, face.getStepY() * .49, face.getStepZ() * .49);
        if (face == Direction.UP && p.getEyePosition().distanceTo(point) > p.blockInteractionRange())
            point = point.add(Math.copySign(.4, p.getX() - point.x), 0, 0);
        var hit = level.clip(new ClipContext(p.getEyePosition(), point, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p));
        var hand = block == Blocks.OAK_PLANKS ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        var stack = p.getItemInHand(hand);
        int before = stack.getCount();
        check(stack.is(block.asItem()) && level.isEmptyBlock(at) && p.canInteractWithBlock(support, 0)
                && p.getEyePosition().distanceTo(point) <= p.blockInteractionRange()
                && hit.getBlockPos().equals(support) && hit.getDirection() == face, "reachable support for " + block + " at " + at);
        var action = p.gameMode.useItemOn(p, level, stack, hand, hit);
        check(action.consumesAction() && level.getBlockState(at).is(block) && p.getItemInHand(hand).getCount() == before - 1,
                "survival debit at " + at);
    }
}
