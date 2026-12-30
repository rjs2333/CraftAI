package ourscraft.trial;

import java.util.concurrent.CompletableFuture;
import java.util.function.BiPredicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import static ourscraft.trial.Trial.*;

/** The fixture supplies the platform, six ingots and a buyer, not the first sale. */
final class ReuseStage implements Stage {
    static final String OPEN = "/ourscraft shop open minecraft:iron_ingot 2";
    static final String STATUS = "/craftai shop status";
    private static final String SOLD = "成交！卖出 4 × 铁锭，收入 1 颗绿宝石。";
    private static final int ESC = 256, ENTER = 257;
    private enum Step { TYPE, DRAFT_SHOT, ENTER_CHAT, OPEN_CHEST, SPLIT, LEAVE_CHEST,
        OPEN_TRADE, PAY, COLLECT, LEAVE_TRADE, STATUS, VERIFY }

    private Step step = Step.TYPE;
    private CompletableFuture<Boolean> input;
    private int since, chestId, tradeId;
    // Accessed on the client thread only.
    private ClientLevel world;
    private ChatScreen draft;
    private WaitCondition settle;

    @Override public boolean tick(ServerPlayer player, BlockPos origin, Villager buyer, int tick) throws Exception {
        var level = player.serverLevel();
        var counter = origin.north(2);
        var chunk = level.getChunkSource().getChunkNow(counter.getX() >> 4, counter.getZ() >> 4);
        if (chunk == null || !(chunk.getBlockEntity(counter) instanceof ChestBlockEntity chest))
            throw new AssertionError("reuse: missing counter");
        check(buyer != null && buyer.isAlive(), "reuse: missing toolsmith");
        if (tick - since >= 240) {
            if (input != null) input.cancel(false);
            throw new AssertionError("reuse timeout: " + step + ", menu=" + player.containerMenu.containerId
                    + ", stock=" + chest.countItem(Items.IRON_INGOT)
                    + ", uses=" + buyer.getOffers().getFirst().getUses());
        }
        if (input != null) {
            if (!input.isDone()) return false;
            boolean submitted = input.join();
            input = null;
            if (submitted) {
                log("reuse client " + step + " submitted @" + tick);
                step = Step.values()[step.ordinal() + 1];
                since = tick;
            }
        }
        int stock = chest.countItem(Items.IRON_INGOT);
        int held = player.getInventory().countItem(Items.IRON_INGOT);
        int gems = player.getInventory().countItem(Items.EMERALD);
        int uses = buyer.getOffers().getFirst().getUses();
        switch (step) {
            case TYPE -> {
                check(stock == 6 && chest.getItem(0).getCount() == 6 && held == 0 && gems == 0 && uses == 0,
                        "reuse must branch before the scripted first sale");
                submit(player, (mc, actions) -> {
                    if (mc.screen != null) return false;
                    var commands = mc.player.connection.getCommands();
                    for (String input : new String[]{OPEN, STATUS}) {
                        var parsed = commands.parse(input.substring(1), mc.player.connection.getSuggestionsProvider());
                        check(!parsed.getReader().canRead() && parsed.getContext().getLastChild().getCommand() != null,
                                "client suggestions did not recognize " + input);
                    }
                    draft = type(mc, actions, OPEN);
                    settle = new WaitCondition("world_ticks", null, 4, 200, mc.level.getGameTime());
                    return true;
                });
            }
            case DRAFT_SHOT, ENTER_CHAT -> {
                check(!heard("开张了") && stock == 6 && uses == 0, "typing alone must do nothing");
                boolean capture = step == Step.DRAFT_SHOT;
                submit(player, (mc, actions) -> {
                    check(mc.screen == draft && OPEN.equals(text(draft)), "shop draft changed before Enter");
                    if (!settle.matches(false, draft.getClass().getName(), false, mc.isPaused(),
                            mc.level.getGameTime())) return false;
                    if (capture) {
                        photo("reuse-draft");
                        settle = new WaitCondition("world_ticks", null, 4, 200, mc.level.getGameTime());
                    } else key(actions, ENTER);
                    return true;
                });
            }
            case OPEN_CHEST -> {
                if (!heard("现有 6 件，预留 2 件") || !heard("铁锭：成交 0 笔")) return false;
                check(stock == 6 && held == 0 && gems == 0 && uses == 0, "opening is not selling");
                submit(player, (mc, actions) -> {
                    if (mc.screen != null) return false;
                    actions.interactBlock(counter, Direction.UP, "main", false);
                    return true;
                });
            }
            case SPLIT -> {
                if (!(player.containerMenu instanceof ChestMenu box)) return false;
                chestId = box.containerId;
                submit(player, (mc, actions) -> {
                    var menu = menu(mc, chestId, ChestMenu.class);
                    if (menu == null || menu.getSlot(0).getItem().getCount() != 6) return false;
                    int bag = menu.findSlot(mc.player.getInventory(), 9).orElseThrow();
                    check(menu.getSlot(0).getItem().is(Items.IRON_INGOT) && menu.getCarried().isEmpty()
                            && !menu.getSlot(bag).hasItem(), "unexpected stock or occupied cursor/bag");
                    actions.inventoryClick(chestId, 0, 0, "PICKUP");
                    actions.inventoryClick(chestId, 0, 1, "PICKUP");
                    actions.inventoryClick(chestId, 0, 1, "PICKUP");
                    actions.inventoryClick(chestId, bag, 0, "PICKUP");
                    return true;
                });
            }
            case LEAVE_CHEST -> {
                if (stock != 2 || held != 4) return false;
                check(uses == 0 && gems == 0 && player.containerMenu.getCarried().isEmpty(), "withdrawal only");
                log("reuse server chest=2 bag=4 uses=0");
                close(player, chestId, ChestMenu.class);
            }
            case OPEN_TRADE -> {
                if (player.containerMenu != player.inventoryMenu) return false;
                int id = buyer.getId();
                submit(player, (mc, actions) -> {
                    if (mc.screen != null || mc.level.getEntity(id) == null) return false;
                    actions.interactEntity(id, "main");
                    return true;
                });
            }
            case PAY -> {
                if (!(player.containerMenu instanceof MerchantMenu trade)) return false;
                tradeId = trade.containerId;
                check(tradeId != chestId && buyer.getTradingPlayer() == player, "unexpected merchant");
                submit(player, (mc, actions) -> {
                    var menu = menu(mc, tradeId, MerchantMenu.class);
                    if (menu == null || menu.getOffers().isEmpty()) return false;
                    int bag = menu.findSlot(mc.player.getInventory(), 9).orElseThrow();
                    var stack = menu.getSlot(bag).getItem();
                    if (!stack.is(Items.IRON_INGOT) || stack.getCount() != 4) return false;
                    try {
                        actions.inventoryClick(chestId, bag, 0, "PICKUP");
                        throw new AssertionError("old chest ID accepted by merchant menu");
                    } catch (IllegalStateException expected) {
                        check(expected.getMessage().contains("container ID is stale"), "wrong stale-ID failure");
                    }
                    log("reuse stale chest=" + chestId + " rejected at merchant=" + tradeId);
                    actions.inventoryClick(tradeId, bag, 0, "PICKUP");
                    actions.inventoryClick(tradeId, 0, 0, "PICKUP");
                    return true;
                });
            }
            case COLLECT -> {
                check(player.containerMenu instanceof MerchantMenu && player.containerMenu.containerId == tradeId,
                        "merchant changed before collecting");
                var payment = player.containerMenu.getSlot(0).getItem();
                if (!payment.is(Items.IRON_INGOT) || payment.getCount() != 4
                        || !player.containerMenu.getSlot(2).getItem().is(Items.EMERALD)) return false;
                check(held == 0 && gems == 0 && uses == 0 && stock == 2 && !heard(SOLD),
                        "quote or payment already recorded as a sale");
                submit(player, (mc, actions) -> {
                    var menu = menu(mc, tradeId, MerchantMenu.class);
                    if (menu == null || !menu.getSlot(2).getItem().is(Items.EMERALD)) return false;
                    actions.inventoryClick(tradeId, 2, 0, "QUICK_MOVE");
                    return true;
                });
            }
            case LEAVE_TRADE -> {
                if (gems != 1 || uses != 1 || !heard(SOLD)) return false;
                check(stock == 2 && held == 0 && player.containerMenu.getCarried().isEmpty()
                        && !player.containerMenu.getSlot(0).hasItem(), "wrong payment/reserve after trade");
                close(player, tradeId, MerchantMenu.class);
            }
            case STATUS -> {
                if (player.containerMenu != player.inventoryMenu) return false;
                submit(player, (mc, actions) -> {
                    if (mc.screen != null || mc.player.getInventory().countItem(Items.EMERALD) != 1
                            || mc.player.getInventory().countItem(Items.IRON_INGOT) != 0) return false;
                    type(mc, actions, STATUS);
                    key(actions, ENTER);
                    return true;
                });
            }
            case VERIFY -> {
                if (tick - since < 8 || !heard("现有 2 件，预留 2 件")
                        || !heard("铁锭：成交 1 笔，共收入 1 颗绿宝石")) return false;
                check(stock == 2 && held == 0 && gems == 1 && uses == 1 && occurrences(SOLD) == 1,
                        "duplicate sale or incorrect balance");
                verifyLedger(level.getServer(), player);
                photo("reuse-receipt");
                log("PASS reuse client typing, chest 6->2, stale ID refused, 4 iron -> 1 emerald, one saved sale");
                return true;
            }
        }
        return false;
    }

    // Never block the integrated server on a client task. False retries observation only.
    private void submit(ServerPlayer player, BiPredicate<Minecraft, McpGameActions> work) {
        var mc = Minecraft.getInstance();
        var server = player.serverLevel().getServer();
        var owner = player.getUUID();
        input = mc.submit(() -> {
            check(mc.getSingleplayerServer() == server && !server.isPublished() && mc.player != null
                    && mc.player.getUUID().equals(owner) && mc.level != null, "wrong client or owner");
            if (world == null) world = mc.level;
            check(mc.level == world, "client world changed");
            if (mc.getOverlay() != null) return false;
            return work.test(mc, new McpGameActions(mc));
        });
    }

    private void close(ServerPlayer player, int id, Class<? extends AbstractContainerMenu> expected) {
        submit(player, (mc, actions) -> {
            if (menu(mc, id, expected) == null) return false;
            key(actions, ESC);
            return true;
        });
    }

    private static <T extends AbstractContainerMenu> T menu(Minecraft mc, int id, Class<T> expected) {
        if (!(mc.screen instanceof AbstractContainerScreen<?> view)) return null;
        var menu = view.getMenu();
        if (menu != mc.player.containerMenu || menu.containerId != id || !expected.isInstance(menu)) return null;
        return expected.cast(menu);
    }

    private static ChatScreen type(Minecraft mc, McpGameActions actions, String command) {
        var chat = new ChatScreen("");
        mc.setScreen(chat);
        check(mc.screen == chat, "chat screen intercepted");
        var result = actions.guiType(command);
        check(result.get("charactersHandled").getAsInt() == command.length()
                && mc.screen == chat && command.equals(text(chat)), "client did not retain full command");
        return chat;
    }

    private static String text(ChatScreen chat) {
        return chat.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                .findFirst().orElseThrow().getValue();
    }

    private static void key(McpGameActions actions, int code) {
        check(actions.guiKey(code, 0).get("pressHandled").getAsBoolean(), "unhandled key " + code);
    }
}
