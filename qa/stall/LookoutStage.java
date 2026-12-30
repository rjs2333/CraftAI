package ourscraft.trial;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import static ourscraft.trial.Trial.*;

/** In a fresh local world, use real chat, pickup, key binding, orders and player health. */
final class LookoutStage implements Stage {
    private volatile boolean inChat;

    @Override public boolean tick(ServerPlayer player, BlockPos origin, Villager customer, int tick) throws Exception {
        var level = player.serverLevel();
        var mc = Minecraft.getInstance();
        var goods = origin.west(2);
        var till = origin.south(2);
        var bench = origin.west(2).south(2);
        // Peaceful regenerates health; keep the two observations equally long.
        if (tick >= 430 && tick < 510 || tick >= 1000 && tick < 1080) player.setHealth(4);
        switch (tick) {
            case 0 -> {
                check(player.setGameMode(GameType.SURVIVAL), "switch to survival for health checks");
                workshop(level, origin.north(5), Direction.SOUTH);
                player.getInventory().add(new ItemStack(Items.COAL));
                command(player, "lookout");
                check(attempt(player, "lookout resume") == 0, "resume must not grant consent");
            }
            case 45 -> {
                check(heard("本档的小提醒已关") && !heard("煤到手了"), "opt-in only");
                command(player, "lookout on");
            }
            case 135 -> {
                check(heard("本档的小提醒已开") && !heard("煤到手了"), "existing materials are baseline");
                freshChat();
                mc.execute(() -> {
                    mc.setScreen(new ChatScreen(""));
                    inChat = mc.screen instanceof ChatScreen;
                });
            }
            case 165 -> {
                check(inChat, "client opened real chat");
                var item = new ItemEntity(level, player.getX(), player.getY(), player.getZ(),
                        new ItemStack(Items.DIAMOND));
                item.setNoPickUpDelay();
                check(level.addFreshEntity(item), "drop diamond beside owner");
            }
            case 245 -> {
                check(player.getInventory().countItem(Items.DIAMOND) == 1 && !heard("三颗钻石"),
                        "pickup while typing does not interrupt chat");
                mc.execute(() -> mc.setScreen(null));
            }
            case 255, 310, 340 -> mc.execute(() -> log("lookout after typing " + tick
                    + " focused=" + mc.isWindowActive() + " screen=" + (mc.screen != null)
                    + " overlay=" + (mc.getOverlay() != null) + " hud=" + !mc.options.hideGui
                    + " attack=" + mc.options.keyAttack.isDown() + " use=" + mc.options.keyUse.isDown()));
            case 350 -> {
                check(player.getInventory().countItem(Items.DIAMOND) == 1, "diamond still carried after typing");
                check(occurrences("三颗钻石") == 1, "one discovery after typing");
                check(suggestion("/craftai pantry plan minecraft:diamond_pickaxe").length() > 0,
                        "links to material planner");
                check(suggestion("/craftai lookout quiet").length() > 0, "clickable mute");
                photo("lookout-material");
            }
            case 385 -> mc.execute(() -> KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(InputConstants.KEY_HOME)));
            case 425 -> check(heard(net.minecraft.network.chat.Component.translatable(
                    "craftai.journal.care.home.quiet").getString()), "Home silences this visit and ends suggestions");
            case 510 -> {
                player.setHealth(player.getMaxHealth());
                check(!heard("血量不多了"), "quiet suppresses even a low-health edge");
                command(player, "lookout resume");
            }
            case 535 -> {
                level.setBlockAndUpdate(goods, Blocks.BARREL.defaultBlockState());
                level.setBlockAndUpdate(till, Blocks.BARREL.defaultBlockState());
                level.setBlockAndUpdate(bench, Blocks.CRAFTING_TABLE.defaultBlockState());
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
                aim(player, goods);
                command(player, "base goods 32 0");
                aim(player, till);
                command(player, "base till");
                aim(player, bench);
                command(player, "base bench");
                command(player, "base open");
                command(player, "base order 4");
            }
            case 590 -> command(player, "base cancel");
            case 680 -> {
                check(!heard("货箱里能用的原料不够了"), "cancel retires the pending obstruction");
                command(player, "base open");
                command(player, "base order 4");
            }
            case 750 -> {
                check(!heard("货箱里能用的原料不够了"), "a new order needs fresh measurements");
                freshChat();
            }
            case 865 -> {
                check(occurrences("货箱里能用的原料不够了") == 1, "stable, measured shortage");
                check(!suggestion("/craftai base status").isEmpty(), "opens live base status");
                photo("lookout-base");
            }
            case 915 -> {
                command(player, "base cancel");
                command(player, "base revoke");
            }
            case 995 -> freshChat();
            case 1080 -> {
                check(occurrences("血量不多了") == 1, "one warning while low after resume");
                check(occurrences("货箱里能用的原料不够了") == 1 && occurrences("三颗钻石") == 1,
                        "no stale reminders");
                photo("lookout-health");
                player.setHealth(player.getMaxHealth());
            }
            case 1110 -> {
                command(player, "lookout off");
                check(attempt(player, "lookout resume") == 0, "cannot resume revoked permission");
            }
            case 1140 -> {
                check(occurrences("本档的小提醒已关") == 2, "opt-out confirmed");
                return true;
            }
        }
        return false;
    }
}
