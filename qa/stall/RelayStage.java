package ourscraft.trial;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import static ourscraft.trial.Trial.*;

/** Real dispatcher, player interactions and client-received confirmation buttons, not a product API. */
final class RelayStage implements Stage {
    private int step, due;
    private BlockPos center, camera;
    private String confirmation = "";
    private Map<BlockPos, Block> before;

    @Override public boolean tick(ServerPlayer p, BlockPos origin, Villager customer, int tick) throws Exception {
        check(tick < 580, "relay timeout at step " + step + ", last client button: " + confirmation);
        if (tick < due) return false;
        var level = p.serverLevel();
        int pause = 8;
        switch (step) {
            case 0 -> {
                check(p.isCreative(), "relay needs the creative QA owner");
                center = origin.west(6).south(6).above();
                camera = center.east(4).south(10).above(5);
                // Only the test ground and camera perch are fixture blocks. The shop stays outside.
                for (var pos : BlockPos.betweenClosed(center.offset(-4, -1, -4), center.offset(4, -1, 4)))
                    level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(camera.below(), Blocks.STONE.defaultBlockState());
                check(plot(p).isEmpty(), "relay starts in an empty 9x9x7 volume");
                stand(p, center.south());
                log("relay center " + center.toShortString() + "; native gameMode.useItemOn / destroyBlock");
                pause = 16;
            }
            case 1 -> {
                place(p, center.east(), Blocks.GLASS);
                aim(p, center.below());
                reject(p, "relay start fusion");
                remove(p, center.east(), Blocks.GLASS);
                aim(p, center.below());
                command(p, "relay start fusion");
                reject(p, "relay start client gate");
                place(p, center.east(), Blocks.BLUE_WOOL);
                reject(p, "relay preview"); // Safe to place by hand, deliberately not in the relay palette.
                remove(p, center.east(), Blocks.BLUE_WOOL);
                place(p, center, Blocks.OAK_PLANKS);
                stand(p, center.south(4));
                preview(p);
            }
            case 2 -> {
                if (!heard("我想从两侧立起来") || !newButton()) return false;
                check(plot(p).equals(before), "fusion preview must not build");
                command(p, "relay again");
            }
            case 3 -> {
                var old = confirmation;
                if (!newButton()) return false;
                reject(p, old);
                check(plot(p).equals(before), "old button after reroll cannot build");
                stand(p, center.above()); // The revised vertical design would intersect the owner.
            }
            case 4 -> {
                reject(p, confirmation);
                check(plot(p).equals(before), "entity conflict must stop the whole plan before placement");
                command(p, "relay cancel");
                stand(p, center.south());
                remove(p, center, Blocks.OAK_PLANKS);
                aim(p, center.below());
                command(p, "relay start client gate");
                place(p, center, Blocks.OAK_PLANKS);
                stand(p, center.south(4));
                preview(p);
            }
            case 5 -> {
                if (!newButton()) return false;
                build(p, 12);
                check(level.getBlockState(center.west()).is(Blocks.QUARTZ_BLOCK), "gate foot");
                var gate = plot(p);
                reject(p, confirmation);
                check(plot(p).equals(gate), "duplicate confirmation changed the gate");
                stand(p, center.west().south());
            }
            case 6 -> {
                remove(p, center.west(), Blocks.QUARTZ_BLOCK);
                place(p, center.west(), Blocks.QUARTZ_BLOCK);
                stand(p, center.south(4));
            }
            case 7 -> {
                // Another stage might have left a sword in the selected slot. Creative
                // sword breaks are forbidden; use an empty hand for all removal checks.
                var held = p.getMainHandItem();
                try {
                    p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                    command(p, "relay undo");
                } finally {
                    p.setItemInHand(InteractionHand.MAIN_HAND, held);
                }
                reject(p, "relay undo");
                check(plot(p).equals(Map.of(center, Blocks.OAK_PLANKS, center.west(), Blocks.QUARTZ_BLOCK)),
                        "undo must leave both the seed and the same-material manual replacement");
                command(p, "relay cancel");
                reject(p, "relay preview");
                stand(p, center.west().south());
                remove(p, center.west(), Blocks.QUARTZ_BLOCK);
                stand(p, center.south());
                remove(p, center, Blocks.OAK_PLANKS);
            }
            case 8 -> {
                if (!heard("已撤回 11 格，跳过 1 格") || !heard("这次没有施工")) return false;
                log("relay rejected occupied plot, reentry, blue wool, stale/duplicate clicks, player collision; undo 11/12");
                aim(p, center.below());
                command(p, "relay start blind 车站");
                for (int x = -1; x <= 1; x++) {
                    var at = center.offset(x, 0, 0);
                    stand(p, at.south());
                    place(p, at, Blocks.OAK_PLANKS);
                }
                stand(p, camera);
                aim(p, center);
                preview(p);
                pause = 18;
            }
            case 9 -> {
                if (!heard("我想再添 22 格") || !newButton()) return false;
                check(suggestion("/craftai relay preview").equals("craftai relay preview"), "chat preview button");
                check(plot(p).size() == 3 && !heard("我第一眼猜的是"), "blind preview leaked or built");
                photo("relay-preview");
                pause = 15;
            }
            case 10 -> {
                build(p, 22);
                check(level.getBlockState(center.above()).is(Blocks.LIGHT_BLUE_CONCRETE)
                        && level.getBlockState(center.east(2).above(2)).is(Blocks.WHITE_CONCRETE)
                        && level.getBlockState(center.west(4).above()).is(Blocks.WHITE_CONCRETE)
                        && level.getBlockState(center.west(4).above(2)).isAir()
                        && level.getBlockState(center.west(4).above(3)).is(Blocks.WHITE_CONCRETE), "fish body, eye and fork");
                stand(p, center.north(4));
            }
            case 11 -> {
                place(p, center.north(3), Blocks.STONE);
                place(p, center.north(3).above(), Blocks.STONE);
                stand(p, center.east(4));
                preview(p);
            }
            case 12 -> {
                if (!newButton()) return false;
                build(p, 10);
                check(level.getBlockState(center.north(2).above()).is(Blocks.LIGHT_BLUE_CONCRETE)
                        && level.getBlockState(center.north(4).west(2).above()).is(Blocks.WHITE_CONCRETE),
                        "north wing joined to the first build and swept toward its tail");
                stand(p, center.south(4));
            }
            case 13 -> {
                place(p, center.south(3), Blocks.OAK_PLANKS);
                stand(p, camera);
                aim(p, center.below(2)); // Keep the near wing above the chat panel in the 1100x650 fixture.
                preview(p);
            }
            case 14 -> {
                if (!newButton()) return false;
                build(p, 11);
                check(level.getBlockState(center.south(2).above()).is(Blocks.LIGHT_BLUE_CONCRETE)
                        && level.getBlockState(center.south(4).west(2).above()).is(Blocks.WHITE_CONCRETE),
                        "south wing joined and swept the same way");
                pause = 24;
            }
            case 15 -> {
                if (!heard("第 3 轮接好啦")) return false;
                check(heard("白边向后轻轻一扫") && heard("起名揭晓"), "linked design and finish invitation");
                check(!heard("我第一眼猜的是"), "blind reveal happened before finish");
                before = plot(p);
                check(before.size() == 49, "6 owner + 43 partner blocks");
                var joined = new java.util.HashSet<BlockPos>();
                joined.add(center);
                while (joined.addAll(before.keySet().stream().filter(c ->
                        Direction.stream().anyMatch(d -> joined.contains(c.relative(d)))).toList())) {}
                check(joined.equals(before.keySet()), "all three rounds form one face-connected build");
                photo("relay-built");
                pause = 12;
            }
            case 16 -> {
                command(p, "relay finish 鱼嘴站");
                reject(p, confirmation);
                reject(p, "relay undo");
                command(p, "relay record");
                check(plot(p).equals(before), "closed build changed");
                verifySaved(p);
                pause = 16;
            }
            case 17 -> {
                if (!heard("《鱼嘴站》· 3 轮") || !heard("你最初想搭「车站」，我第一眼猜的是「一条飞鱼」")
                        || !heard("第 3 轮 · 你放 1 格")) return false;
                photo("relay-record");
                pause = 16;
            }
            case 18 -> {
                stand(p, origin);
                log("PASS relay blind: actual moves 3+22, 2+10, 1+11; 49 connected blocks, reveal and saved album verified");
                return true;
            }
            default -> throw new AssertionError("relay step " + step);
        }
        step++;
        due = tick + pause;
        return false;
    }

    private void preview(ServerPlayer p) throws Exception {
        before = plot(p);
        command(p, "relay preview");
    }

    private boolean newButton() {
        String click = suggestion("/craftai relay confirm ");
        if (click.isEmpty() || click.equals("craftai " + confirmation)) return false;
        check(click.matches("craftai relay confirm [0-9]+"), "invalid relay button");
        confirmation = click.substring("craftai ".length());
        return true;
    }

    private void build(ServerPlayer p, int expected) throws Exception {
        check(before.equals(plot(p)), "preview changed blocks before confirmation");
        command(p, confirmation);
        var now = plot(p);
        check(now.entrySet().containsAll(before.entrySet()) && now.size() == before.size() + expected,
                "relay step " + step + " expected +" + expected + ", got " + (now.size() - before.size()));
        log("relay confirmed +" + expected + " total=" + now.size());
    }

    private Map<BlockPos, Block> plot(ServerPlayer p) {
        var blocks = new HashMap<BlockPos, Block>();
        for (var pos : BlockPos.betweenClosed(center.offset(-4, 0, -4), center.offset(4, 6, 4))) {
            var state = p.serverLevel().getBlockState(pos);
            if (!state.isAir()) blocks.put(pos.immutable(), state.getBlock());
        }
        return blocks;
    }

    private static void stand(ServerPlayer p, BlockPos at) {
        p.teleportTo(at.getX() + .5, at.getY(), at.getZ() + .5);
    }

    // Creative hand selection and vanilla server interaction in place of a physical mouse click.
    private static void place(ServerPlayer p, BlockPos at, Block block) {
        var level = p.serverLevel();
        var hit = level.clip(new ClipContext(p.getEyePosition(), Vec3.atBottomCenterOf(at).add(0, -.01, 0),
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p));
        check(level.getBlockState(at).isAir() && p.canInteractWithBlock(at.below(), 0)
                && hit.getBlockPos().equals(at.below()) && hit.getDirection() == Direction.UP, "clear top-face click " + at);
        var held = p.getMainHandItem();
        try {
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(block));
            var action = p.gameMode.useItemOn(p, level, p.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
            check(action.consumesAction() && level.getBlockState(at).is(block), "hand-place " + block + " at " + at);
        } finally {
            p.setItemInHand(InteractionHand.MAIN_HAND, held);
        }
    }

    private static void remove(ServerPlayer p, BlockPos pos, Block block) {
        var held = p.getMainHandItem();
        try {
            p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            check(p.canInteractWithBlock(pos, 0) && p.serverLevel().getBlockState(pos).is(block)
                    && p.gameMode.destroyBlock(pos) && p.serverLevel().getBlockState(pos).isAir(), "creative break " + pos);
        } finally {
            p.setItemInHand(InteractionHand.MAIN_HAND, held);
        }
    }

    private static void reject(ServerPlayer p, String sub) throws Exception {
        check(attempt(p, sub) == 0, "unexpected command success: " + sub);
        log("relay rejected " + sub);
    }

    private void verifySaved(ServerPlayer p) throws Exception {
        var server = p.serverLevel().getServer();
        server.saveEverything(false, true, true);
        var file = server.getWorldPath(LevelResource.ROOT).resolve("data/craftai_relay_" + p.getUUID() + ".dat");
        var works = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()).getCompound("data")
                .getList("works", Tag.TAG_COMPOUND);
        check(!works.isEmpty(), "relay album on disk");
        var work = works.getCompound(0);
        check(work.getString("title").equals("鱼嘴站") && work.getString("mode").equals("BLIND")
                && work.getString("goal").equals("车站") && work.getString("guess").equals("FISH")
                && work.getString("dimension").equals(p.serverLevel().dimension().location().toString())
                && work.getInt("x") == center.getX() && work.getInt("y") == center.getY()
                && work.getInt("z") == center.getZ(), "saved title, goal, first guess and plot");
        var turns = work.getList("turns", Tag.TAG_COMPOUND);
        check(turns.size() == 3, "three saved turns");
        int[] mine = {3, 2, 1}, placed = {22, 10, 11};
        for (int i = 0; i < turns.size(); i++) {
            var turn = turns.getCompound(i);
            check(turn.getInt("mine") == mine[i] && turn.getInt("placed") == placed[i]
                    && turn.getString("idea").equals("FISH") && turn.getInt("undone") == 0, "saved turn " + (i + 1));
        }
    }
}
