package ourscraft.trial;

import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.common.NeoForge;
import static ourscraft.trial.Trial.check;
import static ourscraft.trial.Trial.heard;

/** Real command, sampling and client feedback. Native teleports replace keyboard movement only. */
final class JourneyStage implements Stage {
    private static final String STORY = "金色阶梯上的风";
    private static final String LETTER = "下次带一盏灯";
    private static final String READING = "写给以后的我们：「" + LETTER + "」";
    private int phase, since;
    private long sealedAt;
    // Trial.heard is cumulative. Count distinct client deliveries just around the two reads.
    private volatile int readings;
    private final Consumer<ClientChatReceivedEvent> countLetters = event -> {
        if (event.getMessage().getString().contains(READING)) readings++;
    };

    @Override public boolean tick(ServerPlayer player, BlockPos origin, Villager customer, int tick) throws Exception {
        try {
            return advance(player, origin, tick);
        } catch (Exception | AssertionError failure) {
            NeoForge.EVENT_BUS.unregister(countLetters);
            throw failure;
        }
    }

    private boolean advance(ServerPlayer player, BlockPos origin, int tick) throws Exception {
        var level = player.serverLevel();
        var bend = origin.south(8);
        var peak = bend.west(8).above(8);
        int elapsed = tick - since;
        if (tick >= 2700 || phase != 22 && elapsed >= 70)
            throw new AssertionError("journey timeout phase=" + phase + " at "
                    + player.blockPosition().toShortString() + " grounded=" + player.onGround());
        if (phase != 0 && phase != 23 && elapsed < 8) return false;
        switch (phase) {
            case 0 -> {
                check(player.isCreative(), "journey creative fixture");
                Trial.workshop(level, bend.east(5), net.minecraft.core.Direction.WEST);
                level.setBlockAndUpdate(bend.east(3), Blocks.BOOKSHELF.defaultBlockState());
                level.setBlockAndUpdate(bend.east(3).above(), Blocks.LECTERN.defaultBlockState()
                        .setValue(net.minecraft.world.level.block.LecternBlock.FACING, net.minecraft.core.Direction.WEST));
                stairs(level, bend, true);
                Trial.log("journey native teleports: origin -> south 8 -> west 8 up 8; real landings and tick samples");
                Trial.aim(player, peak.below());
                Trial.command(player, "journey");
            }
            case 1 -> {
                if (!standing(player, origin) || !heard("本维度有 0 页")) return false;
                reject(player, "hunt");
                run(player, "plan edge");
                run(player, "prepare");
                run(player, "change");
                reject(player, "go"); // Changing theme invalidates preparation.
                run(player, "prepare");
            }
            case 2 -> {
                if (!heard("还没有可以出题的旧址") || !heard("一起核对行装") || !heard("风从高处来")) return false;
                run(player, "go");
                reject(player, "mark");
                reject(player, "home");
                land(player, bend);
            }
            case 3 -> {
                if (!standing(player, bend) || !(heard("第 1 枚脚印") || heard("第 1 站换了片风景"))) return false;
                land(player, peak);
                Trial.aim(player, bend.below());
            }
            case 4 -> {
                if (!standing(player, peak) || !heard("第 2 站，遇上《风从高处来》")
                        || !heard("脚下是金块，我们比出发时高了 8 格")) return false;
                Trial.photo("journey-peak");
                run(player, "back");
                reject(player, "home");
            }
            case 5 -> {
                if (!heard("返程 → 第 1 枚脚印：往东，直线约 11 格，高差 -8 格。认认路：去时那儿脚下是")) return false;
                check(!heard("去时那儿脚下是金块"), "landmark describes the target, not the player's current block");
                check(!heard("沿途留下"), "no travelogue before return");
                land(player, bend);
            }
            case 6 -> {
                if (!standing(player, bend) || !heard("返程 → 出发点：往北，直线约 8 格")) return false;
                land(player, origin);
                Trial.aim(player, peak.below());
            }
            case 7 -> {
                if (!standing(player, origin) || !heard("回到起点附近了")) return false;
                run(player, "home");
            }
            case 8 -> {
                if (!heard("沿途留下 2 枚脚印，最远离起点约 14 格") || !heard("到了第 2 站，脚下是金块")) return false;
                Trial.photo("journey-journal");
                Trial.log("journey observed two stops, +8 gold summit, reverse bearings east then north, returned");
            }
            case 9 -> {
                reject(player, "keep 3 不存在的第三站");
                String keep = Trial.suggestion("/craftai journey keep 2 ");
                check(keep.equals("craftai journey keep 2 "), "journal suggests its actual second stop");
                Trial.command(player, keep.substring("craftai ".length()) + STORY);
                run(player, "cancel");
                reject(player, "hunt");
                run(player, "keep 2 " + STORY);
                run(player, "confirm");
                run(player, "hunt");
                reject(player, "coords");
                reject(player, "list");
                reject(player, "quiz 1 金色阶梯");
            }
            case 10 -> {
                if (!heard("还记得吗？「" + STORY + "」") || !heard("领地貌线索")) return false;
                check(!heard("当时的脚印") && !heard("旧址坐标"), "story before hint or coordinates");
                run(player, "skip");
                run(player, "hunt");
                run(player, "hint");
            }
            case 11 -> {
                if (!heard("这轮先到这儿") || !heard("方位：西南，直线约 14 格")) return false;
                check(!heard("旧址坐标"), "landscape clue does not disclose XYZ");
                run(player, "coords");
                land(player, peak.below(8));
            }
            case 12 -> {
                if (!standing(player, peak.below(8)) || !heard("旧址坐标：X " + peak.getX()
                        + "，Y " + peak.getY() + "，Z " + peak.getZ())) return false;
                reject(player, "arrive"); // Identical X/Z but eight blocks below.
                land(player, peak);
                Trial.aim(player, bend.below());
            }
            case 13 -> {
                if (!standing(player, peak) || !heard("还没到。要在旧址 3 格内")) return false;
                run(player, "arrive");
                sealedAt = level.getGameTime();
                run(player, "seal 1 " + LETTER);
                reject(player, "open 1");
                reject(player, "seal 1 不能覆盖");
            }
            case 14 -> {
                if (!heard("找到了！第 1 页「" + STORY + "」") || !heard("还差 1200 个世界刻")
                        || !heard("已经有一封信了")) return false;
                Trial.photo("journey-found");
                Trial.log("journey requested XYZ matched summit; wrong height denied, arrival and sealed letter verified");
            }
            case 15 -> land(player, bend);
            case 16 -> {
                if (!standing(player, bend)) return false;
                run(player, "move 1");
                run(player, "confirm");
                reject(player, "move 1");
                reject(player, "hunt"); // Already at the relocated target.
                land(player, peak);
            }
            case 17 -> {
                if (!standing(player, peak) || !heard("已经站在现有的旧址旁")) return false;
                reject(player, "open 1");
                run(player, "hunt");
                reject(player, "arrive");
                land(player, bend);
            }
            case 18 -> {
                if (!standing(player, bend) || !heard("才能寄信或拆信")) return false;
                run(player, "arrive");
                land(player, origin);
            }
            case 19 -> {
                if (!standing(player, origin) || !heard("后来我们改过址")) return false;
                run(player, "remember 起点石头上的风");
                run(player, "confirm");
                reject(player, "quiz 1 风");
                run(player, "quiz 1 金色阶梯");
                run(player, "quiz 2 金色阶梯");
                run(player, "quiz 1 上的风");
                run(player, "quiz 1 一盏灯"); // The sealed letter must never be a clue source.
                run(player, "forget 2 confirm");
                run(player, "plan water");
                run(player, "prepare");
                run(player, "go");
                run(player, "cancel");
                reject(player, "back");
                run(player, "journal");
            }
            case 20 -> {
                if (!heard("猜对啦！这段话只在你选的那页") || !heard("我猜错了。这段话只在另一页")
                        || !heard("好几页都写过") || !heard("我在手记里没找着") || !heard("这里就是原来的寻宝点")
                        || !heard("已删去第 2 页") || !heard("现在没有对应的活动")) return false;
                check(!heard("我猜第 1 页") && !heard("我猜的是第 1 页") && !heard(LETTER),
                        "no guessed story, page number or letter disclosed");
                land(player, bend);
                Trial.aim(player, bend.east(3).above());
            }
            case 21 -> {
                if (!standing(player, bend)) return false;
                Trial.log("journey relocated; quiz right/wrong/ambiguous/absent; waiting for world tick " + (sealedAt + 1200));
            }
            case 22 -> {
                long age = level.getGameTime() - sealedAt;
                if (age < 1199) return false;
                check(age == 1199 && standing(player, bend) && !heard(READING), "letter still sealed at +1199");
                NeoForge.EVENT_BUS.addListener(ClientChatReceivedEvent.class, countLetters);
                reject(player, "open 1");
            }
            case 23 -> {
                long age = level.getGameTime() - sealedAt;
                if (age < 1200) return false;
                check(age == 1200 && readings == 0 && standing(player, bend), "first open exactly at +1200");
                readLetter(player);
                Trial.log("journey first open world tick " + level.getGameTime() + " age=" + age);
            }
            case 24 -> {
                if (!heard("还差 1 个世界刻") || !heard(READING) || readings == 0) return false;
                check(readings == 1, "one client delivery on first open");
                readLetter(player);
            }
            case 25 -> {
                if (readings < 2) return false;
                NeoForge.EVENT_BUS.unregister(countLetters);
                check(readings == 2, "one identical client delivery on reread");
                Trial.photo("journey-letter");
                Trial.log("journey same letter delivered twice, inventory unchanged on both reads");
            }
            case 26 -> {
                Trial.command(player, "wish choose cottage");
                Trial.command(player, "wish accept cottage");
            }
            case 27 -> land(player, origin);
            case 28 -> {
                if (!standing(player, origin)) return false;
                reject(player, "open 1"); // Even an expired letter still requires the relocated site.
                verifySave(player, origin, bend, peak);
                stairs(level, bend, false);
                Trial.log("journey cancelled second trip, preserved first journal, story and letter on disk");
                return true;
            }
            default -> throw new AssertionError("unexpected journey phase " + phase);
        }
        phase++;
        since = tick;
        return false;
    }

    private static void readLetter(ServerPlayer player) throws Exception {
        var bag = player.getInventory();
        var before = new ItemStack[bag.getContainerSize()];
        for (int i = 0; i < before.length; i++) before[i] = bag.getItem(i).copy();
        run(player, "open 1");
        for (int i = 0; i < before.length; i++)
            check(ItemStack.matches(before[i], bag.getItem(i)), "reading changed inventory slot " + i);
    }

    private static void run(ServerPlayer player, String command) throws Exception {
        Trial.command(player, "journey " + command);
    }

    private static void reject(ServerPlayer player, String command) throws Exception {
        check(Trial.attempt(player, "journey " + command) == 0, "expected rejection: journey " + command);
        Trial.log("denied journey " + command);
    }

    private static void land(ServerPlayer player, BlockPos feet) {
        // The product's sampling callback can run later in this same post tick.
        player.teleportTo(feet.getX() + .5, feet.getY(), feet.getZ() + .5);
    }

    private static boolean standing(ServerPlayer player, BlockPos feet) {
        return player.onGround() && player.blockPosition().equals(feet) && Math.abs(player.getY() - feet.getY()) < .001;
    }

    private static void stairs(ServerLevel level, BlockPos bend, boolean build) {
        for (int step = 1; step <= 9; step++) for (int side = -1; side <= 1; side++) {
            var at = bend.offset(-step, Math.min(step, 8) - 1, side);
            var block = step >= 8 ? Blocks.GOLD_BLOCK : Blocks.SMOOTH_STONE;
            var state = level.getBlockState(at);
            check(build ? state.isAir() : state.is(block), "journey fixture space " + at.toShortString());
            check(level.setBlockAndUpdate(at, (build ? block : Blocks.AIR).defaultBlockState()), "change journey step");
        }
    }

    private static boolean at(CompoundTag scene, BlockPos pos) {
        return scene.getInt("x") == pos.getX() && scene.getInt("y") == pos.getY() && scene.getInt("z") == pos.getZ();
    }

    private void verifySave(ServerPlayer player, BlockPos origin, BlockPos bend, BlockPos peak) throws Exception {
        var server = player.serverLevel().getServer();
        server.saveEverything(false, true, true);
        var file = server.getWorldPath(LevelResource.ROOT).resolve("data/craftai_journey_" + player.getUUID() + ".dat");
        var data = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()).getCompound("data");
        check(data.getUUID("owner").equals(player.getUUID()) && data.getString("dimension").equals("minecraft:overworld"),
                "journey disk owner and dimension");
        var pages = data.getList("pages", Tag.TAG_COMPOUND);
        var page = pages.getCompound(0);
        check(pages.size() == 1 && page.getString("story").equals(STORY) && page.getString("letter").equals(LETTER)
                && page.getLong("due") == sealedAt + 1200, "one original letter and its unmodified deadline");
        var journal = data.getCompound("journal");
        var stops = journal.getList("stops", Tag.TAG_COMPOUND);
        check(journal.getString("theme").equals("HIGH") && stops.size() == 2
                && at(journal.getCompound("start"), origin) && at(journal.getCompound("home"), origin)
                && at(stops.getCompound(0), bend) && at(stops.getCompound(1), peak)
                && stops.getCompound(0).getString("block").equals("minecraft:smooth_stone")
                && at(page.getCompound("site"), bend)
                && stops.getCompound(1).equals(page.getCompound("original"))
                && stops.getCompound(1).getString("block").equals("minecraft:gold_block"), "saved journey and relocated page");
    }
}
