package ourscraft.trial;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.block.Blocks;
import static ourscraft.trial.Trial.*;

/** Standalone no-cheats world. Give the shop supplies, never an offer or a simulated receipt. */
final class BaseStage implements Stage {
    private boolean reload;
    private int price;
    private UUID buyer;
    boolean reload() {
        boolean result = reload;
        reload = false;
        return result;
    }

    private static int count(Container box, Item item) {
        int found = 0;
        for (int i = 0; i < box.getContainerSize(); i++) {
            var stack = box.getItem(i);
            if (stack.is(item) && stack.getComponentsPatch().isEmpty()) found += stack.getCount();
        }
        return found;
    }

    private static MerchantOffer bid(Villager v) {
        return v.getOffers().stream().filter(o -> o.getCostA().is(Items.STICK)
                && o.getCostB().isEmpty() && o.getResult().is(Items.EMERALD)).findFirst().orElse(null);
    }

    @Override public boolean tick(ServerPlayer p, BlockPos start, Villager unused, int tick) throws Exception {
        var level = p.serverLevel();
        var goods = start.north(2);
        var till = start.west(2);
        var bench = start.east(2);
        var road = start.south(2).below();
        var stock = (Container)level.getBlockEntity(goods);
        var cash = (Container)level.getBlockEntity(till);
        var customer = buyer == null ? null : (Villager)level.getEntity(buyer);
        switch (tick) {
            case 0 -> {
                check(!p.isCreative() && !p.hasPermissions(2), "ordinary survival owner");
                workshop(level, start.north(5), net.minecraft.core.Direction.SOUTH);
                level.setBlockAndUpdate(goods, Blocks.CHEST.defaultBlockState());
                level.setBlockAndUpdate(till, Blocks.BARREL.defaultBlockState());
                level.setBlockAndUpdate(bench, Blocks.CRAFTING_TABLE.defaultBlockState());
                for (int i = 0; i < 12 && buyer == null; i++) {
                    var fletcher = EntityType.VILLAGER.create(level);
                    fletcher.moveTo(goods.getX() + 1.7, goods.getY(), goods.getZ() + .5, 0, 0);
                    fletcher.setVillagerData(fletcher.getVillagerData().setProfession(VillagerProfession.FLETCHER));
                    var offer = bid(fletcher);
                    if (offer == null) continue;
                    fletcher.setNoAi(true);
                    fletcher.setPersistenceRequired();
                    check(level.addFreshEntity(fletcher), "add fletcher");
                    buyer = fletcher.getUUID();
                    price = offer.getCostA().getCount();
                    log("Native fletcher: " + price + " sticks; NBT offers not edited.");
                }
                check(buyer != null, "native offer");
                p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
                aim(p, goods);
                command(p, "base goods " + (price - 1) + " 3");
                check(attempt(p, "base till") == 0, "same container refused");
                aim(p, till);
                command(p, "base till");
                stock = (Container)level.getBlockEntity(goods);
                stock.setItem(0, new ItemStack(Items.STICK, price + 3));
                stock.setChanged();
                command(p, "base open 1");
            }
            case 55 -> {
                check(bid(customer).getUses() == 0 && cash.isEmpty(), "below floor refuses customer");
                command(p, "base status");
                command(p, "base revoke");
                stock.setItem(0, new ItemStack(Items.STICK, price - 4));
                stock.setItem(1, new ItemStack(Items.OAK_PLANKS, 2));
                var treasured = new ItemStack(Items.STICK, 6);
                treasured.set(DataComponents.CUSTOM_NAME, Component.literal("Keep me"));
                stock.setItem(10, treasured);
                stock.setChanged();
                aim(p, goods);
                command(p, "base goods " + price + " 3");
                aim(p, till);
                command(p, "base till");
                aim(p, bench);
                command(p, "base bench");
                command(p, "base open 1");
                command(p, "base order 8");
                check(attempt(p, "base order 8") == 0, "no overlapping order");
            }
            case 145 -> {
                freshChat();
                aim(p, goods);
            }
            case 150 -> {
                check(count(stock, Items.STICK) == price && count(stock, Items.OAK_PLANKS) == 0, "one true batch only");
                check(bid(customer).getUses() == 0 && cash.isEmpty(), "no credit for pre-existing stock");
                command(p, "base status");
            }
            case 163 -> {
                check(heard("部分完成") && heard("4 / 8"), "partial receipt");
                photo("station-partial");
                log("PASS native price floor, shared-box refusal, 4/8 partial batch");
            }
            case 184 -> reload = true;
            case 240 -> {
                check(bid(customer).getUses() == 0 && count(stock, Items.STICK) == price, "no replay on reload");
                command(p, "base status");
                command(p, "base cancel");
                stock.setItem(1, new ItemStack(Items.OAK_PLANKS, 2));
                stock.setItem(2, new ItemStack(Items.COAL, 1));
                stock.setChanged();
            }
            case 291 -> {
                check(count(stock, Items.OAK_PLANKS) == 2 && cash.isEmpty(), "cancel pauses production");
                aim(p, road);
                command(p, "base road");
                level.setBlockAndUpdate(road.south(3).above(), Blocks.GLASS.defaultBlockState());
                for (int i = 0; i < cash.getContainerSize(); i++)
                    cash.setItem(i, new ItemStack(Items.STONE, 64));
                command(p, "base open 1");
                command(p, "base order 4");
                p.teleportTo(start.getX() + 10.5, start.getY(), start.getZ() + 10.5);
            }
            case 400 -> {
                check(count(stock, Items.STICK) == price + 4 && bid(customer).getUses() == 0, "till full: no sale");
                check(level.getBlockState(road.south(3).above()).is(Blocks.GLASS)
                        && level.getBlockState(road.above()).isAir(), "whole route preflight: no overwrite");
                cash.setItem(0, ItemStack.EMPTY);
                cash.setChanged();
            }
            case 460 -> {
                check(count(stock, Items.STICK) == 4 && count(cash, Items.EMERALD) == 1
                        && bid(customer).getUses() == 1, "exact stock payment and live offer use");
                level.setBlockAndUpdate(road.south(3).above(), Blocks.AIR.defaultBlockState());
                level.setDayTime(15200);
                log("PASS after reload cancelled 4/8, new 4/4; obstruction and full till blocked; automated native sale");
            }
            case 660 -> {
                check(count(stock, Items.STICK) == 3 && stock.getItem(10).getCount() == 6, "floor and named goods intact");
                check(count(stock, Items.COAL) == 0 && count(stock, Items.TORCH) == 1, "crafted four placed three");
                for (int i = 0; i <= 6; i += 3)
                    check(level.getBlockState(road.south(i).above()).is(Blocks.TORCH), "real light " + i);
                check(attempt(p, "base inspect") == 0, "must return to check the path");
                p.teleportTo(start.getX() + 1.5, start.getY(), start.getZ() + 10.5);
                aim(p, goods.above());
            }
            case 665 -> {
                freshChat();
            }
            case 668 -> {
                photo("night-walk");
            }
            case 678 -> {
                command(p, "base inspect");
                command(p, "base ledger");
            }
            case 691 -> {
                check(heard("钱箱收到 1 颗绿宝石") && heard("七格通行"), "sale and route receipts");
                photo("station-home");
                log("PASS lamps 3, torch left 1, sticks left 3 plus 6 named; live route checked");
            }
            case 696 -> command(p, "desk");
            case 704 -> photo("station-shift");
            case 709 -> net.minecraft.client.Minecraft.getInstance().execute(() -> {
                var screen = net.minecraft.client.Minecraft.getInstance().screen;
                if (screen != null) DeskStage.press(screen, "receipts");
            });
            case 718 -> photo("station-receipts");
            case 722 -> net.minecraft.client.Minecraft.getInstance().execute(() ->
                    net.minecraft.client.Minecraft.getInstance().setScreen(null));
            case 726 -> {
                freshChat();
                command(p, "shop first");
                command(p, "base status");
                stock.setItem(3, new ItemStack(Items.STICK, price));
                stock.setChanged();
                reload = true;
            }
            case 810 -> {
                check(bid(customer).getUses() == 1 && count(cash, Items.EMERALD) == 1, "no repeated sale above shift limit");
                command(p, "shop first");
                command(p, "base status");
                p.teleportTo(start.getX()+.5, start.getY(), start.getZ()+.5);
                command(p, "base open 2");
                level.setBlockAndUpdate(goods, Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(goods, Blocks.CHEST.defaultBlockState());
                var replacement = (Container)level.getBlockEntity(goods);
                replacement.setItem(0, new ItemStack(Items.STICK, price + 3));
                replacement.setChanged();
            }
            case 879 -> {
                check(heard("制箭师") && heard("村路已验收"), "first receipt and path saved");
                check(bid(customer).getUses() == 1 && count(stock, Items.STICK) == price + 3, "replacement cannot inherit authority");
                command(p, "base stop");
                command(p, "base revoke");
                log("PASS second reopen, retained shift cap, first-sale memory, replacement refused");
                return true;
            }
        }
        return false;
    }
}
