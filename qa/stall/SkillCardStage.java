package ourscraft.trial;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import static ourscraft.trial.Trial.*;

/** Creative fixture supplies the materials. Only real player commands feed coal, and vanilla ticks make the stone. */
final class SkillCardStage implements Stage {
    static final String CARD = "oc1.mc1211.furnace.fuel.left.fuel.stone200";
    static final String LOCAL_REASON = "仅在本档的检修位";
    private static final Direction[] FRONTS = {Direction.SOUTH, Direction.WEST, Direction.NORTH};
    private final FurnaceBlockEntity[] furnaces = new FurnaceBlockEntity[3];
    private int step, next;
    private String receipt;
    private ItemStack held;

    private boolean ready(int tick) {
        check(tick < 1400, "skillcard timed out at step " + step);
        if (tick < next) return false;
        if (receipt != null && !heard(receipt)) {
            check(tick < next + 80, "missing skillcard receipt: " + receipt);
            return false;
        }
        receipt = null;
        next = tick + 10;
        return true;
    }

    // The two-world trial stops here, before the original test revokes the proof and forgets the page.
    boolean teachAndConfirm(ServerPlayer owner, BlockPos origin, int tick) throws Exception {
        if (!ready(tick)) return false;
        if (step == 12) {
            check(occurrences(CARD) == 1, "one explicit export only");
            return true;
        }
        var level = owner.serverLevel();
        switch (step++) {
            case 0 -> {
                check(owner.isCreative(), "isolated creative fixture required");
                held = owner.getMainHandItem();
                owner.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.COAL, 3));
                workshop(level, origin.south(10), Direction.NORTH);
                for (int i = 0; i < 3; i++) {
                    var pos = origin.offset(-6 + 6 * i, 0, 6);
                    furnaces[i] = furnace(level, pos, FRONTS[i]);
                }
                sight(owner, 0);
                var source = owner.createCommandSourceStack();
                check(source.getServer().getCommands().getDispatcher()
                        .execute("ourscraft skill teach fuel " + LOCAL_REASON, source) == 1, "ourscraft alias");
                furnaces[0].setItem(2, new ItemStack(Items.STONE));
                reject(owner, "demo 1 coal");
                check(furnaces[0].removeItem(2, 1).is(Items.STONE), "stale output rejected before transfer");
                for (int i = 1; i <= 2; i++) {
                    sight(owner, i);
                    command(owner, "skill review 1");
                    reject(owner, "exam 1 coal");
                }
                reject(owner, "export 1");
                check(owner.getMainHandItem().getCount() == 3, "review and refused attempts consume nothing");
                receipt = "还没见你实做";
            }
            case 1, 4, 7 -> {
                int i = (step - 2) / 3;
                if (i == 1) {
                    aimFrom(owner, furnaces[i], FRONTS[i]);
                    reject(owner, "exam 1 coal");
                }
                sight(owner, i);
                command(owner, i == 0 ? "skill demo 1 coal" : "skill exam 1 coal");
                check(owner.getMainHandItem().getCount() == 2 - i, "exact debit of one coal");
                var fuel = furnaces[i].getItem(1);
                check(fuel.is(Items.COAL) && fuel.getCount() == 1, "coal on actual sided path");
                reject(owner, "finish 1");
                next = tick + 94;
            }
            case 2, 5, 8 -> {
                int i = (step - 3) / 3;
                sight(owner, i);
                var tile = furnaces[i];
                check(tile.getBlockState().getValue(AbstractFurnaceBlock.LIT)
                        && tile.getItem(1).isEmpty() && tile.getItem(0).is(Items.COBBLESTONE)
                        && tile.getItem(2).isEmpty(), "vanilla burn in progress, not yet complete");
                command(owner, "skill review 1"); // A condition check must not grant or cancel production credit.
                reject(owner, "finish 1");
                next = tick + 112;
            }
            case 3, 6, 9 -> {
                int i = (step - 4) / 3;
                sight(owner, i);
                var tile = furnaces[i];
                check(tile.getItem(0).isEmpty() && tile.getItem(1).isEmpty()
                        && tile.getItem(2).is(Items.STONE) && tile.getItem(2).getCount() == 1, "one newly smelted stone");
                command(owner, "skill finish 1");
                reject(owner, "finish 1");
                reject(owner, "exam 1 coal");
                command(owner, "skill review 1");
                check(owner.getMainHandItem().getCount() == 2 - i, "replay did not consume fuel");
                var proof = saved(owner).getCompound("proof");
                var rows = proof.getList("supports", Tag.TAG_COMPOUND);
                check(proof.getBoolean("demonstrated") && rows.size() == i, "distinct cross-machine support count");
                if (i > 0) check(rows.getCompound(i - 1).getLong("pos") == tile.getBlockPos().asLong(),
                        "the new evidence belongs to the actual machine");
                if (i < 2) reject(owner, "export 1");
                log("skillcard furnace " + (i + 1) + ": front=" + FRONTS[i] + " left=" + FRONTS[i].getClockWise()
                        + ", new stone=1, independent transfers=" + i);
                receipt = "异炉新产出：" + i + "/2";
            }
            case 10 -> {
                check(occurrences("炉子多记了 1 次烧制，新出炉 1 块石头") == 3, "three native completion receipts");
                check(heard("主人实做：左侧（西）投煤") && heard("异炉实考：左侧（北）投煤")
                        && heard("异炉实考：左侧（东）投煤"), "three actual world-side receipts");
                photo("skillcard-proof");
                command(owner, "skill show 1");
                reject(owner, "export 1 confirm");
                command(owner, "skill export 1");
                receipt = "仅分享第 1 页";
                next = tick + 18;
            }
            case 11 -> {
                check(!heard(CARD), "preview must not publish a code");
                check(heard("换机复习 2") && heard("环境 mc1211"), "owner can identify both witnesses and environment");
                sight(owner, 1);
                reject(owner, "export 1 confirm");
                command(owner, "skill export 1");
                command(owner, "skill export 1 confirm");
                reject(owner, "export 1 confirm");
                receipt = CARD;
            }
            default -> throw new AssertionError("invalid skillcard export step");
        }
        return false;
    }

    @Override public boolean tick(ServerPlayer owner, BlockPos origin, Villager customer, int tick) throws Exception {
        if (step <= 12) {
            if (!teachAndConfirm(owner, origin, tick)) return false;
        } else if (!ready(tick)) return false;
        switch (step++) {
            case 12 -> {
                reject(owner, "import " + CARD);
                reject(owner, "import " + CARD.replace("left", "right"));
                reject(owner, "import " + CARD.replace("oc1", "oc2"));
                reject(owner, "import " + CARD + ".run");
                command(owner, "skill counter 1 给小车让路");
                reject(owner, "export 1");
                command(owner, "skill restore 1 1");
                reject(owner, "export 1");
                check(saved(owner).getCompound("proof").getList("supports", Tag.TAG_COMPOUND).isEmpty(),
                        "counter revoked evidence permanently");
                receipt = "技能卡格式或环境版本不兼容";
            }
            case 13 -> {
                check(heard("已有这条规则") && heard("规则冲突") && heard("卡码无效"), "visible refusal reasons");
                command(owner, "skill forget 1");
                aimFrom(owner, furnaces[2], FRONTS[2]);
                reject(owner, "import " + CARD);
                sight(owner, 2);
                command(owner, "skill import " + CARD);
                reject(owner, "export 1");
                reject(owner, "exam 1 coal");
                var imported = saved(owner);
                var proof = imported.getCompound("proof");
                check(imported.getLong("pos") == furnaces[2].getBlockPos().asLong()
                        && imported.getString("reason").equals("card") && proof.getBoolean("imported")
                        && !proof.getBoolean("demonstrated") && proof.getList("supports", Tag.TAG_COMPOUND).isEmpty(),
                        "import starts at the local sight, without old evidence or the private reason");
                receipt = "本档成绩从零开始";
            }
            case 14 -> {
                check(owner.getMainHandItem().isEmpty(), "only three coal used");
                for (var tile : furnaces) check(tile.getItem(2).is(Items.STONE)
                        && tile.getItem(2).getCount() == 1, "import did not change output");
                owner.setItemInHand(InteractionHand.MAIN_HAND, held);
                photo("skillcard-relearn");
                log("PASS skillcard: real three-furnace smelting, two transfers, one-rule confirmation, revocation and fresh re-import");
                next = tick + 18;
            }
            case 15 -> { return true; }
            default -> throw new AssertionError("invalid skillcard step");
        }
        return false;
    }

    private void sight(ServerPlayer owner, int i) {
        aimFrom(owner, furnaces[i], FRONTS[i].getClockWise());
    }

    static FurnaceBlockEntity furnace(ServerLevel level, BlockPos pos, Direction front) {
        check(level.isEmptyBlock(pos), "empty furnace site");
        level.setBlockAndUpdate(pos, Blocks.FURNACE.defaultBlockState().setValue(AbstractFurnaceBlock.FACING, front));
        var tile = (FurnaceBlockEntity)level.getBlockEntity(pos);
        check(HopperBlockEntity.addItem(null, tile, new ItemStack(Items.COBBLESTONE),
                Direction.UP).isEmpty(), "one cobblestone inserted through the top");
        check(tile.getItem(2).isEmpty(), "no initial stone");
        return tile;
    }

    static void aimFrom(ServerPlayer owner, FurnaceBlockEntity tile, Direction side) {
        var pos = tile.getBlockPos();
        check(owner.serverLevel().getBlockEntity(pos) == tile, "same furnace instance");
        var feet = pos.relative(side, 3);
        owner.teleportTo(feet.getX() + .5, feet.getY(), feet.getZ() + .5);
        aim(owner, pos);
        check(owner.pick(5, 1, false) instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                && hit.getBlockPos().equals(pos) && hit.getDirection() == side, "real crosshair face " + side);
    }

    private static void reject(ServerPlayer player, String command) throws Exception {
        check(attempt(player, "skill " + command) == 0, "unexpected skill success: " + command);
    }

    static CompoundTag saved(ServerPlayer owner) throws Exception {
        var server = owner.serverLevel().getServer();
        server.saveEverything(false, true, true);
        var file = server.getWorldPath(LevelResource.ROOT).resolve("data/craftai_skill_" + owner.getUUID() + ".dat");
        var pages = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()).getCompound("data")
                .getList("pages", Tag.TAG_COMPOUND);
        check(pages.size() == 1, "exactly one page in this isolated notebook");
        return pages.getCompound(0);
    }
}
