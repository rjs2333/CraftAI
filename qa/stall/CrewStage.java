package ourscraft.trial;

import com.dwinovo.numen.entity.NumenPlayer;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import static ourscraft.trial.Trial.*;

/** Two isolated scenarios. The trade, deposit, Q toss and native TLM pickup must all really happen. */
final class CrewStage implements Stage {
    private int step, next, oldCash, oldUses;
    private boolean withMaid;
    private ChestBlockEntity vault;
    private NumenPlayer body;
    private TamableAnimal runner;
    private Object duty;
    private final DeskDriver desk = new DeskDriver();

    @Override public boolean tick(ServerPlayer player, BlockPos origin, Villager buyer, int tick) throws Exception {
        check(tick < 700, "crew timeout at step " + step);
        if (step == 5 || step == 11) {
            faceCamera(buyer, player);
            if (withMaid) faceCamera(runner, player);
        }
        if (tick < next) return false;
        next = tick + 10;
        var level = player.serverLevel();
        var bag = player.getInventory();
        var till = origin.south(2);
        switch (step++) {
            case 0 -> {
                withMaid = Files.readString(Path.of("scenario.txt")).trim().equals("crewmaid");
                workshop(level, origin.south(5), Direction.NORTH);
                workshop(level, origin.east(5), Direction.WEST);
                stand(player, origin);
                oldUses = buyer.getOffers().getFirst().getUses();
                oldCash = bag.countItem(Items.EMERALD);
                check(oldCash > 0 && bag.countItem(Items.IRON_INGOT) == 0, "old payment, no fresh material");
                // Two blocks west, one south: both the owner and the wild maid are in reach.
                if (withMaid) body = CompanionSetup.prepare(player, origin.south(), false);
                else {
                    check(level.isEmptyBlock(till), "empty till site");
                    level.setBlockAndUpdate(till, Blocks.CHEST.defaultBlockState());
                    vault = (ChestBlockEntity)level.getBlockEntity(till);
                    vault.setItem(0, new ItemStack(Items.EMERALD, 7));
                }
                log("crew: initial uses=" + oldUses + " old emeralds=" + oldCash + " TLM=" + withMaid);
                next = tick + 25;
            }
            case 1 -> {
                face(player, buyer);
                reject(player, "invite 2");
                command(player, "crew invite");
                reject(player, "invite");
                reject(player, withMaid ? "maid" : "chest");
                reject(player, "check");
                command(player, "crew cancel");
                check(bag.add(new ItemStack(Items.IRON_INGOT, 8)), "brought iron");
                face(player, buyer);
                command(player, "crew invite 1");
                if (withMaid) {
                    CompanionSetup.connect(player, body);
                    var personal = spawnWild(player, till);
                    personal.tame(player); // Player-owned decoy only.
                    personal.setOrderedToSit(false);
                    face(player, personal);
                    reject(player, "maid");
                    check(personal.isOwnedBy(player), "player's own maid is never reassigned");
                    personal.discard();
                    runner = spawnWild(player, till);
                    feedCake(body, runner);
                    duty = runner.getClass().getMethod("getTask").invoke(runner);
                    check(!runner.isOrderedToSit() && (boolean)runner.getClass().getMethod("isPickup").invoke(runner),
                            "newly tamed maid is standing with pickup enabled");
                    runner.getClass().getMethod("setPickup", boolean.class).invoke(runner, false);
                    face(player, runner);
                    reject(player, "maid");
                    check(!(boolean)runner.getClass().getMethod("isPickup").invoke(runner), "pickup left disabled");
                    runner.getClass().getMethod("setPickup", boolean.class).invoke(runner, true);
                    check(ItemHandlerHelper.insertItemStacked(inventory(), new ItemStack(Items.EMERALD, 3), false).isEmpty(),
                            "seed the test maid with three old emeralds");
                    command(player, "crew maid");
                    command(player, "disconnect");
                } else {
                    reject(player, "maid");
                    aim(player, till);
                    command(player, "crew chest");
                    var other = EntityType.VILLAGER.create(level);
                    other.setVillagerData(buyer.getVillagerData());
                    other.setNoAi(true);
                    other.moveTo(origin.getX() - 1.5, origin.getY(), origin.getZ() + .5, 0, 0);
                    var offers = new MerchantOffers();
                    offers.add(new MerchantOffer(new ItemCost(Items.IRON_INGOT, 4), new ItemStack(Items.EMERALD), 8, 1, .05f));
                    other.setOffers(offers);
                    check(level.addFreshEntity(other), "second toolsmith");
                    sale(player, other);
                    other.discard();
                }
            }
            case 2 -> {
                reject(player, "check");
                if (withMaid) {
                    reject(player, "cancel");
                    check(maidCash() == 3, "revocation did not move old cash");
                    check(heard("不能指派玩家的女仆") && heard("不替她改岗位或设置"), "ownership and disabled pickup refused");
                    CompanionSetup.connect(player, body);
                } else {
                    check(heard("这个存档没有车万女仆"), "optional dependency refusal");
                    check(bag.countItem(Items.EMERALD) == oldCash + 1 && buyer.getOffers().getFirst().getUses() == oldUses,
                            "other merchant's real payment is not attributed to the reserved buyer");
                    oldCash++;
                    command(player, "crew cancel");
                }
                face(player, buyer);
                command(player, "crew invite");
            }
            case 3 -> freshScreen();
            case 4 -> {
                if (withMaid) {
                    face(player, runner);
                    command(player, "crew maid");
                } else {
                    aim(player, till);
                    command(player, "crew chest");
                }
                frame(player, origin, buyer);
                next = tick + 18;
            }
            case 5 -> {
                check(heard("大肥鱼验料") && heard("按第 1 行只卖一次"), "reservation and input check");
                check(heard("工具匠 · 松果") && (!withMaid || heard("女仆 · 铃兰")), "localized crew names");
                photo(withMaid ? "crewmaid-plan" : "crew-plan");
                next = tick + 16;
            }
            case 6 -> {
                stand(player, origin);
                reject(player, "chest");
                reject(player, "check");
                command(player, "crew status");
                face(player, buyer);
                sale(player, buyer);
                check(buyer.getOffers().getFirst().getUses() == oldUses + 1 && bag.countItem(Items.EMERALD) == oldCash + 1,
                        "exactly one new sale and one new emerald");
            }
            case 7 -> {
                check(heard("收进背包，关窗核对到账"), "observed the real sale");
                reject(player, "check");
                if (withMaid) {
                    check(maidCash() == 3, "old balance alone never finishes a handoff");
                    var slot = bag.findSlotMatchingItem(new ItemStack(Items.EMERALD));
                    check(slot >= 0 && slot < 9, "payout accessible from hotbar");
                    bag.selected = slot;
                    player.lookAt(EntityAnchorArgument.Anchor.EYES, runner.position());
                    check(player.drop(false), "real Q toss");
                } else {
                    aim(player, till);
                    // A matching numerical change without the chest menu is not a handoff.
                    var coin = bag.removeItem(bag.findSlotMatchingItem(new ItemStack(Items.EMERALD)), 1);
                    vault.getItem(0).grow(1);
                    reject(player, "check");
                    vault.getItem(0).shrink(1);
                    check(bag.add(coin), "restore staged coin");
                    player.openMenu(vault);
                    var menu = (ChestMenu)player.containerMenu;
                    int slot = menu.findSlot(bag, bag.findSlotMatchingItem(new ItemStack(Items.EMERALD))).orElseThrow();
                    menu.clicked(slot, 0, ClickType.PICKUP, player);
                    menu.clicked(0, 1, ClickType.PICKUP, player);
                    menu.clicked(slot, 0, ClickType.PICKUP, player);
                    menu.broadcastChanges();
                    check(menu.getCarried().isEmpty() && vault.getItem(0).getCount() == 8, "one coin stored in real chest menu");
                    player.closeContainer();
                    aim(player, till);
                    command(player, "crew check");
                }
            }
            case 8 -> {
                if (withMaid && !heard("接力完成") && tick < 350) {
                    step--;
                    return false;
                }
                check(heard("接力完成") && heard("主人交货") && heard("成交次数"), "three distinct accounts");
                if (withMaid) {
                    check(heard("亲手拾取了这笔货款") && maidCash() == 4, "native maid pickup +1");
                    check(runner.isOwnedBy(body) && runner.getClass().getMethod("getTask").invoke(runner) == duty,
                            "companion's maid keeps ownership and original duty");
                } else check(heard("收款箱 7 → 8"), "normal chest +1");
                check(bag.countItem(Items.EMERALD) == oldCash, "one payment delivered, no old stock consumed");
                reject(player, "check");
                frame(player, origin, buyer);
            }
            case 9 -> freshScreen();
            case 10 -> command(player, "crew tales 3");
            case 11 -> {
                check(occurrences("接力完成") == 2, "one completion plus one requested replay");
                photo(withMaid ? "crewmaid-receipt" : "crew-receipt");
                next = tick + 18;
            }
            case 12 -> {
                stand(player, origin);
                var server = level.getServer();
                server.saveEverything(false, true, true);
                var path = server.getWorldPath(LevelResource.ROOT).resolve("data/ourscraft_crew_" + player.getUUID() + ".dat");
                var data = NbtIo.readCompressed(path, NbtAccounter.unlimitedHeap()).getCompound("data");
                var rows = data.getList("stories", Tag.TAG_COMPOUND);
                check(rows.size() == 3 && rows.getCompound(0).getString("end").equals("COMPLETE")
                        && rows.getCompound(1).getString("end").equals(withMaid ? "LOST" : "CANCELLED")
                        && rows.getCompound(2).getString("end").equals("CANCELLED"), "one completion and two stopped orders");
                var last = rows.getCompound(0);
                check(last.getUUID("buyer").equals(buyer.getUUID()) && last.getInt("paid") == 4
                        && last.getInt("vault") == (withMaid ? 3 : 7) && last.getBoolean("collected"), "disk evidence");
                if (withMaid) check(last.getUUID("maid").equals(runner.getUUID()), "right maid on disk");
                face(player, buyer);
                command(player, "crew invite");
                command(player, "crew cancel");
            }
            case 13 -> {
                check(heard("这位是熟客") && heard("第 3 单确实买过"), "introduce returning partner by evidence");
            }
            case 14 -> {
                var facts = longlong.worksite.CampPage.current(level.getServer(), player.getUUID());
                if (!desk.follow(facts, tick, facts.walk().step(), DeskDriver.Action.OLD_HANDOFF, null, "crew-history")) {
                    step--;
                    next = tick + 2;
                    return false;
                }
                desk.requireLine("crew.story", "3");
                check(bag.countItem(Items.EMERALD) == oldCash, "replaying a handoff cannot issue the cash twice");
                log("PASS history: from cancelled #4, selected completed #3 by its number, one payment");
                log("PASS crew: checked actual offer, owner payment, receipt, old-stock rejection, cancellation and "
                        + (withMaid ? "revocation, native maid pickup and unchanged task" : "same-job decoy and real chest handoff"));
                return true;
            }
            default -> throw new AssertionError("invalid crew stage");
        }
        return false;
    }

    private static void stand(ServerPlayer player, BlockPos pos) {
        player.teleportTo(pos.getX() + .5, pos.getY(), pos.getZ() + .5);
    }

    private static void freshScreen() {
        freshChat();
        var mc = Minecraft.getInstance();
        mc.execute(() -> mc.getToasts().clear());
    }

    private void frame(ServerPlayer player, BlockPos origin, Villager buyer) {
        stand(player, origin.west(3).north(2));
        var other = withMaid ? runner.getBoundingBox().getCenter() : Vec3.atCenterOf(origin.south(2));
        player.lookAt(EntityAnchorArgument.Anchor.EYES, buyer.getBoundingBox().getCenter().lerp(other, .5));
    }

    // Pose only the two disposable actors during the photographs, never during the pickup.
    private static void faceCamera(Mob actor, ServerPlayer player) {
        actor.lookAt(EntityAnchorArgument.Anchor.EYES, player.getEyePosition());
        actor.setYHeadRot(actor.getYRot());
        actor.setYBodyRot(actor.getYRot());
    }

    private static void face(ServerPlayer player, net.minecraft.world.entity.Entity entity) {
        player.lookAt(EntityAnchorArgument.Anchor.EYES, entity.getBoundingBox().getCenter());
    }

    private static void reject(ServerPlayer player, String command) throws Exception {
        check(attempt(player, "crew " + command) == 0, "unexpected crew success: " + command);
    }

    private static void sale(ServerPlayer player, Villager buyer) {
        var menu = open(player, buyer);
        var bag = player.getInventory();
        var payment = bag.removeItem(bag.findSlotMatchingItem(new ItemStack(Items.IRON_INGOT)), 4);
        menu.getSlot(0).setByPlayer(payment);
        menu.broadcastChanges();
        check(menu.getSlot(2).getItem().is(Items.EMERALD), "one real merchant payout");
        menu.clicked(2, 0, ClickType.QUICK_MOVE, player);
        menu.broadcastChanges();
        check(menu.getSlot(0).getItem().isEmpty(), "real debit");
        player.closeContainer();
    }

    private static TamableAnimal spawnWild(ServerPlayer owner, BlockPos pos) {
        var level = owner.serverLevel();
        var type = BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.parse("touhou_little_maid:maid")).orElseThrow();
        var maid = (TamableAnimal) type.create(level);
        maid.moveTo(pos.getX() + .5, pos.getY(), pos.getZ() + .5, 145, 0);
        check(level.addFreshEntity(maid) && !maid.isTame() && maid.getOwnerUUID() == null, "spawn unowned TLM maid");
        return maid;
    }

    private static void feedCake(NumenPlayer companion, TamableAnimal maid) {
        check(companion.gameMode.getGameModeForPlayer() == GameType.SURVIVAL && !companion.getAbilities().instabuild,
                "MineAI companion must be in survival");
        face(companion, maid);
        check(companion.canInteractWithEntity(maid, 0) && companion.hasLineOfSight(maid),
                "companion must be able to reach and see the wild maid");
        var bag = companion.getInventory();
        int selected = bag.selected;
        var held = companion.getMainHandItem().copy();
        int cakes = bag.countItem(Items.CAKE);
        int free = bag.getFreeSlot(); // Searches the hotbar before the main inventory.
        check(free >= 0, "no free inventory slot for the companion's cake");
        var menu = companion.inventoryMenu;
        boolean hotbar = Inventory.isHotbarSlot(free);
        int swapSlot = hotbar ? -1 : menu.findSlot(bag, free).orElseThrow();
        bag.setItem(free, new ItemStack(Items.CAKE));
        if (hotbar) bag.selected = free;
        else menu.clicked(swapSlot, selected, ClickType.SWAP, companion);
        try {
            check(companion.getMainHandItem().is(Items.CAKE) && bag.countItem(Items.CAKE) == cakes + 1, "one cake in hand");
            var result = companion.interactOn(maid, InteractionHand.MAIN_HAND);
            check(result.consumesAction(), "TLM cake interaction failed: " + result);
            check(companion.getMainHandItem().isEmpty() && bag.countItem(Items.CAKE) == cakes, "TLM consumed one cake");
        } finally {
            if (!hotbar) menu.clicked(swapSlot, selected, ClickType.SWAP, companion);
            bag.selected = selected;
        }
        check(ItemStack.matches(held, companion.getMainHandItem()) && bag.getItem(free).isEmpty(),
                "companion's original hand and free slot restored");
        check(maid.isTame() && companion.getUUID().equals(maid.getOwnerUUID()) && maid.isOwnedBy(companion),
                "the maid belongs to the companion who fed her");
        log("crewmaid: survival MineAI interactOn, cake 1 -> 0, wild maid -> companion-owned");
    }

    private IItemHandler inventory() throws Exception {
        return (IItemHandler)runner.getClass().getMethod("getAvailableInv", boolean.class).invoke(runner, false);
    }

    private int maidCash() throws Exception {
        var inventory = inventory();
        int count = 0;
        for (int i = 0; i < inventory.getSlots(); i++) {
            var item = inventory.getStackInSlot(i);
            if (item.is(Items.EMERALD)) count += item.getCount();
        }
        return count;
    }
}
