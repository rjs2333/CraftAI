package ourscraft.trial;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import static ourscraft.trial.Trial.*;

/** No cheats, no prepared merchant offers. Only scenery, stock and simulated player input are provided. */
final class SurvivalStage implements Stage {
    private Villager fletcher;
    private MerchantOffer offer;
    private int price;
    private ChestBlockEntity box;
    private String ticket;
    private ItemStack previous;

    @Override public boolean tick(ServerPlayer p, BlockPos start, Villager unused, int tick) throws Exception {
        var level = p.serverLevel();
        var counter = start.north(2);
        var plot = start.south(7);
        var west = plot.west();
        var east = plot.east();
        var camera = plot.east(3).south(8).above(3);
        switch (tick) {
            case 0 -> {
                check(!p.isCreative() && !p.isSpectator() && !p.hasPermissions(2), "ordinary survival owner");
                // Ask the game to generate a novice fletcher's deals. Do not set or edit any offer.
                for (int n = 0; n < 12 && offer == null; n++) {
                    fletcher = EntityType.VILLAGER.create(level);
                    check(fletcher != null, "fletcher spawn");
                    fletcher.moveTo(start.getX()+2.5, start.getY(), start.getZ()+.5, 90, 0);
                    fletcher.setVillagerData(fletcher.getVillagerData().setProfession(VillagerProfession.FLETCHER));
                    offer = fletcher.getOffers().stream().filter(o -> o.getCostA().is(Items.STICK)
                            && o.getCostB().isEmpty() && o.getResult().is(Items.EMERALD)).findFirst().orElse(null);
                }
                check(offer != null && offer.getUses() == 0, "generated stick offer");
                fletcher.setNoAi(true);
                check(level.addFreshEntity(fletcher), "place natural buyer");
                price = offer.getCostA().getCount();
                level.setBlockAndUpdate(counter, Blocks.CHEST.defaultBlockState());
                box = (ChestBlockEntity)level.getBlockEntity(counter);
                box.setItem(0, new ItemStack(Items.STICK, price));
                box.setItem(1, new ItemStack(Items.STICK, 3));
                aim(p, counter);
                var custom = new ItemStack(Items.STICK);
                custom.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                        net.minecraft.network.chat.Component.literal("Keepsake"));
                p.setItemInHand(InteractionHand.MAIN_HAND, custom);
                check(attempt(p, "shop hand 3") == 0 && p.getMainHandItem() == custom, "named sample not silently mapped");
                p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                var source = p.createCommandSourceStack();
                check(source.getServer().getCommands().getDispatcher().execute("ourscraft shop open minecraft:stick 3",
                        source) == 1, "public alias is usable without cheats");
                log("survival: unmodified fletcher offer " + price + " sticks for " + offer.getResult().getCount());
            }
            case 15 -> {
                check(p.openMenu(box).isPresent(), "open survival stock chest");
                p.containerMenu.clicked(0, 0, ClickType.QUICK_MOVE, p);
                p.closeContainer();
                check(p.getInventory().countItem(Items.STICK) == price && box.countItem(Items.STICK) == 3,
                        "the owner took a single order");
                p.interactOn(fletcher, InteractionHand.MAIN_HAND);
                check(p.containerMenu instanceof MerchantMenu, "fletcher trading");
                var menu = (MerchantMenu)p.containerMenu;
                var index = menu.getOffers().indexOf(offer);
                check(index >= 0, "same generated trade");
                menu.setSelectionHint(index);
                menu.tryMoveItems(index);
                menu.broadcastChanges();
                check(menu.getSlot(2).getItem().is(Items.EMERALD), "real fletcher payment");
            }
            case 28 -> freshChat();
            case 35 -> photo("survival-trade");
            case 50 -> {
                p.containerMenu.clicked(2, 0, ClickType.QUICK_MOVE, p);
                p.closeContainer();
                check(offer.getUses() == 1 && p.getInventory().countItem(Items.STICK) == 0
                        && p.getInventory().countItem(Items.EMERALD) == offer.getResult().getCount()
                        && box.countItem(Items.STICK) == 3, "native payment exactly once");
                command(p, "shop status");
                command(p, "wish offer");
                command(p, "wish pass frame");
                command(p, "wish choose wool");
                command(p, "wish accept");
            }
            case 75 -> {
                check(heard("木棍：成交 1 笔"), "survival ledger");
                for (var at : BlockPos.betweenClosed(plot.offset(-4,-1,-4),plot.offset(4,-1,4)))
                    level.setBlockAndUpdate(at, Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(camera.below(), Blocks.STONE.defaultBlockState());
                p.teleportTo(plot.getX()+.5, plot.getY(), plot.getZ()+2.5);
            }
            case 90 -> {
                aim(p, plot.below());
                command(p, "relay start fusion");
                previous = p.getMainHandItem();
                check(p.getOffhandItem().isEmpty(), "offhand free for QA stock");
                // Seed + 7 beams, 5 accents + one deliberately misplaced cobblestone.
                p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.OAK_PLANKS, 8));
                p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.COBBLESTONE, 6));
                place(p, plot, Direction.UP, Blocks.OAK_PLANKS);
                command(p, "relay preview");
                stand(p, camera);
                aim(p, plot);
            }
            case 110 -> photo("survival-preview");
            case 119 -> {
                check(heard("生存默认只预览") && suggestion("/craftai relay confirm ").isEmpty(), "no build button");
                ticket = followTicket();
                check(attempt(p, "relay confirm " + ticket) == 0 && attempt(p, "relay undo") == 0,
                        "cannot force placement or removal");
                check(attempt(p, "relay finish 木头") == 0 && attempt(p, "relay check " + ticket) == 0,
                        "cannot count preview as built");
                check(count(p, plot) == 1 && p.getMainHandItem().getCount() == 7 && p.getOffhandItem().getCount() == 6,
                        "preview preserves blocks and inventory");
            }
            case 130 -> command(p, "relay preview simple");
            case 150 -> {
                var old = ticket;
                ticket = followTicket();
                check(!ticket.equals(old) && attempt(p, "relay follow " + old) == 0, "stale plan refused");
                command(p, "relay follow " + ticket);
                check(attempt(p, "relay confirm " + ticket) == 0 && attempt(p, "relay undo") == 0
                        && attempt(p, "relay check " + ticket) == 0 && count(p, plot) == 1,
                        "locking a drawing never constructs or completes it");
            }
            case 166 -> {
                check(heard("还缺 12 格") && heard("橡木木板 × 7") && heard("圆石 × 5"), "budget gate bill");
                stand(p, plot.south(2));
                place(p, west, Direction.UP, Blocks.COBBLESTONE);
                check(attempt(p, "relay check " + ticket) == 0, "wrong block not credited");
            }
            case 180 -> {
                check(heard("这格没核上"), "repair prompt");
                freshChat();
                breakStone(p, west);
                for (var foot : new BlockPos[]{west, east}) {
                    place(p, foot, Direction.UP, Blocks.OAK_PLANKS);
                    place(p, foot.above(), Direction.UP, Blocks.OAK_PLANKS);
                }
            }
            case 190 -> {
                stand(p, plot.above());
                place(p, west.above(2), Direction.UP, Blocks.COBBLESTONE);
                place(p, east.above(2), Direction.UP, Blocks.COBBLESTONE);
                command(p, "relay status");
                stand(p, camera);
                aim(p, plot);
            }
            case 210 -> {
                check(heard("还缺 6 格") && heard("橡木木板 × 3") && heard("圆石 × 3")
                        && count(p, plot) == 7, "corrected lower half, only six outlines left");
                photo("survival-follow");
            }
            case 225 -> {
                stand(p, east.above(3));
                place(p, west.above(3), Direction.UP, Blocks.OAK_PLANKS);
                stand(p, west.above(4));
                place(p, east.above(3), Direction.UP, Blocks.OAK_PLANKS);
            }
            case 238 -> {
                stand(p, plot.south(3));
                place(p, plot.above(3), Direction.EAST, Blocks.OAK_PLANKS);
                for (var foot : new BlockPos[]{west, east}) {
                    stand(p, foot.south(3));
                    place(p, foot.above(3).south(), Direction.SOUTH, Blocks.COBBLESTONE);
                }
                check(p.getMainHandItem().isEmpty() && p.getOffhandItem().getCount() == 1, "one accent left");
            }
            case 255 -> {
                // Negative control: a matching external edit has no player's item-use receipt.
                check(level.setBlockAndUpdate(plot.above(4), Blocks.COBBLESTONE.defaultBlockState()), "foreign cap");
                check(count(p, plot) == 13 && attempt(p, "relay check " + ticket) == 0
                        && attempt(p, "relay finish 冒名顶替") == 0, "all blocks present, no credit for a fill");
            }
            case 275 -> {
                check(heard("还缺 1 格") && heard("圆石 × 1"), "foreign cap still needs a hand-placed cobblestone");
                stand(p, west.above(4));
                breakStone(p, plot.above(4));
                place(p, plot.above(4), Direction.UP, Blocks.COBBLESTONE);
                stand(p, camera);
                aim(p, plot);
            }
            case 295 -> {
                check(heard("轮廓已搭齐") && suggestion("/craftai relay check ").equals("craftai relay check " + ticket),
                        "no outstanding outlines, matching check button");
                check(p.getMainHandItem().isEmpty() && p.getOffhandItem().isEmpty() && count(p, plot) == 13,
                        "vanilla debited all 8 planks + 6 stone including one mistake");
                command(p, "relay check " + ticket);
                check(attempt(p, "relay check " + ticket) == 0 && attempt(p, "relay undo") == 0,
                        "no double check, no survival undo");
                command(p, "relay finish 木石门");
                check(count(p, plot) == 13 && p.getMainHandItem().isEmpty() && p.getOffhandItem().isEmpty(),
                        "recording changes neither build nor materials");
                verifyAlbum(p);
            }
            case 302 -> freshChat();
            case 309 -> command(p, "relay record");
            case 320 -> {
                check(heard("第 1 轮跟搭完成！") && occurrences("《木石门》· 1 轮") >= 2
                        && occurrences("图纸亲手搭了 12 格") >= 2, "survival title and hand-built credit read back");
                photo("survival-built");
                p.setItemInHand(InteractionHand.MAIN_HAND, previous);
                log("PASS survival relay: 1 + 12 paid placements, wrong material and external matching cap refused; album persisted");
            }
            case 342 -> {
                var nether = level.getServer().getLevel(Level.NETHER);
                check(nether != null && nether.isEmptyBlock(start) && nether.isEmptyBlock(start.above()), "nether test site");
                for (int x=-2; x<=2; x++) for (int z=-2; z<=2; z++)
                    nether.setBlockAndUpdate(start.offset(x,-1,z), Blocks.STONE.defaultBlockState());
                p.teleportTo(nether, start.getX()+.5, start.getY(), start.getZ()+.5, 0, 0);
            }
            case 380 -> {
                check(level.dimension() == Level.NETHER && p.blockPosition().equals(start), "same coordinates, different dimension");
                command(p, "wish status");
                check(attempt(p, "wish check") == 0, "wrong dimension refused");
                command(p, "wish offer");
                command(p, "wish accept bee");
            }
            case 405 -> {
                String key = "craftai.command.wish.near";
                String near = net.minecraft.network.chat.Component.translatable(key).getString();
                check(!near.isBlank() && !near.equals(key), "missing translation: " + key);
                check(heard("主世界 · " + start.toShortString()) && heard(near)
                        && heard("下界 · " + start.toShortString()), "same coordinates in two named dimensions");
                log("PASS survival: natural sale, reserve three, preview then hand build, no cheats, same wish choices across dimensions");
                return true;
            }
        }
        return false;
    }

    private static String followTicket() {
        String button = suggestion("/craftai relay follow ");
        check(button.matches("craftai relay follow [0-9]+"), "client received follow button");
        return button.substring("craftai relay follow ".length());
    }

    private static int count(ServerPlayer player, BlockPos plot) {
        int n = 0;
        for (var at : BlockPos.betweenClosed(plot.offset(-4,0,-4), plot.offset(4,6,4)))
            if (!player.serverLevel().isEmptyBlock(at)) n++;
        return n;
    }

    private static void stand(ServerPlayer p, BlockPos at) {
        p.teleportTo(at.getX() + .5, at.getY(), at.getZ() + .5);
    }

    // Use a real reachable block face and the player's own stack, never write the expected result.
    private static void place(ServerPlayer p, BlockPos at, Direction face, Block block) {
        var level = p.serverLevel();
        var support = at.relative(face.getOpposite());
        var end = Vec3.atCenterOf(support).add(face.getStepX() * .49, face.getStepY() * .49, face.getStepZ() * .49);
        var hit = level.clip(new ClipContext(p.getEyePosition(), end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p));
        var hand = block == Blocks.OAK_PLANKS ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
        var held = p.getItemInHand(hand);
        int before = held.getCount();
        check(level.isEmptyBlock(at) && held.is(block.asItem()) && p.canInteractWithBlock(support, 0)
                && hit.getBlockPos().equals(support) && hit.getDirection() == face, "reachable face for " + at);
        var result = p.gameMode.useItemOn(p, level, held, hand, hit);
        check(result.consumesAction() && level.getBlockState(at).is(block) && p.getItemInHand(hand).getCount() == before - 1,
                "one native debit at " + at);
    }

    private static void breakStone(ServerPlayer p, BlockPos pos) {
        check(p.serverLevel().getBlockState(pos).is(Blocks.COBBLESTONE) && p.canInteractWithBlock(pos, 0)
                && p.gameMode.destroyBlock(pos) && p.serverLevel().isEmptyBlock(pos), "repair by player at " + pos);
    }

    private static void verifyAlbum(ServerPlayer p) throws Exception {
        var server = p.serverLevel().getServer();
        server.saveEverything(false, true, true);
        var file = server.getWorldPath(LevelResource.ROOT).resolve("data/craftai_relay_" + p.getUUID() + ".dat");
        var works = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()).getCompound("data")
                .getList("works", Tag.TAG_COMPOUND);
        check(works.size() == 1 && works.getCompound(0).getString("title").equals("木石门"), "single saved relay");
        var turns = works.getCompound(0).getList("turns", Tag.TAG_COMPOUND);
        var t = turns.getCompound(0);
        check(turns.size() == 1 && t.getInt("mine") == 1 && t.getInt("followed") == 12
                && t.getInt("placed") == 0 && t.getInt("undone") == 0, "no partner construction credited");
    }
}
