package longlong.worksite;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import longlong.worksite.CrewRound.End;
import longlong.worksite.CrewRound.Step;
import longlong.worksite.WorkshopFeatures.Feature;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.TradeWithVillagerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import static longlong.worksite.WorkshopCommands.message;

/** Owner-driven relay. All movement, sales and pickups are native actions, never fabricated work ticks. */
@EventBusSubscriber(modid = WorkshopConfig.MOD_ID)
public final class Crew {
    private static final Map<MinecraftServer, CrewOrder> ACTIVE = new IdentityHashMap<>();

    private Crew() {}

    static LiteralArgumentBuilder<CommandSourceStack> command() {
        var root = Commands.literal("crew").executes(c -> run(c.getSource(), "status", 0));
        for (var action : new String[]{"status", "invite", "chest", "maid", "check", "cancel", "tales"}) {
            var sub = Commands.literal(action).executes(c -> run(c.getSource(), action, 0));
            if (action.equals("invite")) sub.then(Commands.argument("row", IntegerArgumentType.integer(1))
                    .executes(c -> run(c.getSource(), action, IntegerArgumentType.getInteger(c, "row"))));
            if (action.equals("tales")) sub.then(Commands.argument("order", LongArgumentType.longArg(1))
                    .executes(c -> run(c.getSource(), action, LongArgumentType.getLong(c, "order"))));
            root.then(sub);
        }
        return root;
    }

    static boolean enabled(ServerPlayer player) {
        return ShopCounter.authorized(player) && WorkshopConfig.enabled(Feature.COOPERATION);
    }

    /** Read only: no lease renewal, grant creation, private actor names or free-text fields. */
    static String summary(ServerPlayer player) {
        if (player == null || !enabled(player)) return "小队暂不可用。请在单人游戏里检查背包、学习与协作开关。";
        var order = ACTIVE.get(player.serverLevel().getServer());
        if (order != null && order.owner == player) {
            if (order.invalid() != null || order.lostDrop()) return "接力条件已失效。打开手账的「伙伴小队」，查看接力进度。";
            return order.summary();
        }
        return recap(CrewBook.latest(player));
    }

    static String recap(CrewBook.Story last) {
        if (last == null) return "小队还没预约。对准一位成年村民，在小队接力里选「预约村民报价」。";
        if (last.end() == End.COMPLETE) return "上次接力已核验：同伴验料" + last.stock() + "件，主人交货"
                + last.paid() + "件，村民付1颗绿宝石，"
                + (last.maid() == null ? "主人已存入单箱。" : "指定女仆已拾取。") + "点「伙伴见闻」听大家讲讲。";
        String reason = switch (last.end()) {
            case CANCELLED -> "已取消";
            case TIMEOUT -> "已超时";
            default -> "已中止";
        };
        return "上次接力" + reason + (last.paid() > 0 ? "，村民已收货" + last.paid() + "件，交接未核实。" : "。")
                + "点「伙伴见闻」核对经过。";
    }

    private static int run(CommandSourceStack source, String action, long arg) {
        if (!WorkshopCommands.localOwner(source)) return 0;
        var owner = source.getPlayer();
        var order = live(owner);
        if (!enabled(owner)) return fail(source, "disabled");
        if (action.equals("tales")) {
            var book = CrewBook.of(owner);
            var story = book.find(arg);
            if (story == null) return fail(source, "missing");
            tell(owner, book, story);
            for (long id : book.otherOrders(story.id())) JournalReply.related(owner, "crew tales " + id);
            return 1;
        }
        if (action.equals("status")) {
            if (order == null) say(owner, "start", link("invite"), link("tales"));
            else {
                hint(order);
                say(owner, "controls", link("cancel"), link("tales"));
            }
            return 1;
        }
        if (action.equals("cancel")) {
            if (order == null) return fail(source, "none");
            close(order, End.CANCELLED);
            return 1;
        }
        if (owner.containerMenu != owner.inventoryMenu || !owner.inventoryMenu.getCarried().isEmpty())
            return fail(source, "screen");
        if (action.equals("invite")) {
            if (order != null) return fail(source, "busy", order.round.id, link("cancel"));
            return invite(source, (int) arg);
        }
        if (order == null) return fail(source, "none");
        if (action.equals("check")) {
            if (order.round.step != Step.IN_BAG || order.counter == null) return fail(source, "not_ready");
            var pos = OrdinaryDeliveryApi.aimed(owner);
            if (pos == null || !(OrdinaryDeliveryApi.chestAt(owner.serverLevel(), pos) instanceof ChestBlockEntity chest)
                    || !order.deposit(chest)) return fail(source, "deposit", order.round.vault + 1);
            close(order, End.COMPLETE);
            return 1;
        }
        if (order.round.step != Step.INVITED) return fail(source, "busy", order.round.id, link("cancel"));
        if (!order.terms()) return fail(source, "quote");
        int stock = order.stock();
        if (stock < order.round.offer.price())
            return fail(source, "short", ShopCommands.itemName(order.round.offer.item()), stock, order.round.offer.price());
        int stored;
        if (action.equals("chest")) {
            var target = ShopCounter.aimed(owner);
            if (target == null || (stored = target.stock(owner, CrewOrder.EMERALD)) < 0) return fail(source, "chest");
            order.counter = target;
        } else {
            if (!CrewMaid.installed()) return fail(source, "no_tlm", link("chest"));
            if (!CooperationApi.hasHouseholdApi()) return fail(source, "api");
            try {
                var helper = CrewMaid.select(owner, aimed(owner));
                if (helper == null) return fail(source, "permission");
                stored = helper.count(true);
                if (stored < 0) return fail(source, "duty");
                order.helper = helper;
                var old = order.book.together(helper.maid.getUUID());
                if (old != null) say(owner, "familiar_maid", nickname(order.book, helper.maid.getUUID()), old.id());
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                CrewMaid.propagate(failure);
                return fail(source, "api");
            }
        }
        var maid = order.helper == null ? null : order.helper.maid.getUUID();
        if (!order.round.reserve(stock, order.cash(), stored, maid)) return fail(source, "not_ready");
        say(owner, "audit", order.round.id, ShopCommands.itemName(order.round.offer.item()), stock,
                order.round.purse, destination(order.book, maid), stored);
        hint(order);
        return 1;
    }

    static Entity aimed(ServerPlayer owner) {
        var eyes = owner.getEyePosition();
        var ray = owner.getViewVector(1).scale(Math.min(6, owner.entityInteractionRange()));
        var block = owner.serverLevel().clip(new ClipContext(eyes, eyes.add(ray), ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE, owner));
        var end = block.getType() == HitResult.Type.MISS ? eyes.add(ray) : block.getLocation();
        var hit = ProjectileUtil.getEntityHitResult(owner, eyes, end, owner.getBoundingBox().expandTowards(ray).inflate(1),
                entity -> entity.isPickable() && !entity.isSpectator(), eyes.distanceToSqr(end));
        return hit == null ? null : hit.getEntity();
    }

    private static int invite(CommandSourceStack source, int row) {
        var owner = source.getPlayer();
        if (!(aimed(owner) instanceof Villager buyer) || buyer.getType() != EntityType.VILLAGER || buyer.isBaby()
                || !buyer.isAlive() || buyer.isSleeping() || buyer.isTrading()) return fail(source, "target");
        var offer = CrewOrder.choose(owner, buyer, row);
        if (offer == null) return fail(source, "no_offer");
        var order = new CrewOrder(owner, buyer, offer);
        ACTIVE.put(source.getServer(), order);
        say(owner, "offer", order.round.id, seller(order.book, offer), offer.row(), offer.price(),
                ShopCommands.itemName(offer.item()), offer.remaining());
        var old = order.book.together(offer.buyer());
        if (old != null) say(owner, "familiar", old.id(), old.paid(), ShopCommands.itemName(old.offer().item()));
        hint(order);
        return 1;
    }

    static void say(ServerPlayer owner, String key, Object... args) {
        JournalReply.tell(owner, message("crew." + key, args));
    }

    private static int fail(CommandSourceStack source, String key, Object... args) {
        source.sendFailure(message("crew." + key, args));
        return 0;
    }

    private static Component link(String action) {
        var command = "/ourscraft crew " + action;
        return Component.literal(command).withStyle(s -> s.withColor(ChatFormatting.AQUA).withUnderlined(true)
                .withClickEvent(JournalReply.link(ClickEvent.Action.SUGGEST_COMMAND, command)));
    }

    private static Component nickname(CrewBook book, UUID id) {
        return message("crew.name." + book.nickname(id));
    }

    private static Component seller(CrewBook book, CrewRound.Offer offer) {
        var job = ResourceLocation.parse(offer.job());
        return Component.translatable(job.getNamespace().equals("minecraft")
                ? "entity.minecraft.villager." + job.getPath() : "entity.minecraft.villager")
                .append(" · ").append(nickname(book, offer.buyer())).withStyle(ChatFormatting.GOLD);
    }

    private static Component destination(CrewBook book, UUID maid) {
        return (maid == null ? message("crew.vault") : message("crew.courier", nickname(book, maid)))
                .copy().withStyle(ChatFormatting.AQUA);
    }

    static void hint(CrewOrder order) {
        var r = order.round;
        long seconds = (r.deadline - order.level.getGameTime() + 19) / 20;
        var owner = order.owner;
        switch (r.step) {
            case INVITED -> {
                say(owner, "invite", r.id, seconds, r.offer.price(), ShopCommands.itemName(r.offer.item()), link("chest"));
                if (CrewMaid.installed()) say(owner, "option", link("maid"));
            }
            case RESERVED -> say(owner, "reserved", r.id, seconds, seller(order.book, r.offer), r.offer.row(),
                    r.offer.price(), ShopCommands.itemName(r.offer.item()), destination(order.book, r.maid));
            case SOLD -> say(owner, "sold", r.id, r.paid, ShopCommands.itemName(r.offer.item()));
            case IN_BAG -> {
                if (order.depositSeen()) say(owner, "verify", r.id, seconds, link("check"));
                else if (r.maid == null) say(owner, "store", r.id, seconds, r.purse, r.purse + 1, link("check"));
                else say(owner, "pass", r.id, seconds, r.purse, r.purse + 1, nickname(order.book, r.maid));
            }
            case TOSSED -> say(owner, "waiting", r.id, seconds, nickname(order.book, r.maid));
            case DELIVERED -> throw new IllegalStateException("closed order");
        }
    }

    private static void tell(ServerPlayer owner, CrewBook book, CrewBook.Story story) {
        var o = story.offer();
        var merchant = seller(book, o);
        var handoff = destination(book, story.maid());
        var result = message("crew.end." + story.end().name().toLowerCase(Locale.ROOT)).copy()
                .withStyle(story.end() == End.COMPLETE ? ChatFormatting.GREEN : ChatFormatting.YELLOW);
        say(owner, "story", story.id(), merchant, result);
        var item = ShopCommands.itemName(o.item());
        if (story.stock() < 0) say(owner, "heard", o.row(), o.price(), item, o.remaining());
        else say(owner, "audit", story.id(), item, story.stock(), story.purse(), handoff, story.vault());
        if (story.paid() > 0) say(owner, "receipt", merchant, o.uses(), o.uses() + 1, story.paid(), item);
        if (story.collected()) say(owner, "bag", item, story.stock(), story.stock() - story.paid(),
                story.purse(), story.purse() + 1);
        if (story.end() == End.COMPLETE) say(owner, story.maid() == null ? "banked" : "carried",
                handoff, story.vault(), story.vault() + 1);
    }

    static void close(CrewOrder order, End end) {
        if (!ACTIVE.remove(order.level.getServer(), order)) return;
        var story = order.book.close(order.round, end);
        if (end == End.LEFT) return;
        if (end == End.COMPLETE) tell(order.owner, order.book, story);
        else say(order.owner, "stop", order.round.id, message("crew.end." + end.name().toLowerCase(Locale.ROOT)));
    }

    private static CrewOrder live(ServerPlayer owner) {
        var order = ACTIVE.get(owner.serverLevel().getServer());
        if (order == null || order.owner != owner) return null;
        var invalid = order.invalid();
        if (invalid == null) return order;
        close(order, invalid);
        return null;
    }

    @SubscribeEvent
    public static void opened(PlayerContainerEvent.Open event) {
        if (event.getEntity() instanceof ServerPlayer owner) {
            var order = live(owner);
            if (order != null) order.opened(event.getContainer());
        }
    }

    @SubscribeEvent
    public static void closed(PlayerContainerEvent.Close event) {
        if (event.getEntity() instanceof ServerPlayer owner) {
            var order = live(owner);
            if (order != null) order.closed(event.getContainer());
        }
    }

    @SubscribeEvent
    public static void traded(TradeWithVillagerEvent event) {
        if (event.getEntity() instanceof ServerPlayer owner && event.getAbstractVillager() instanceof Villager buyer) {
            var order = live(owner);
            if (order != null) order.sold(buyer, event.getMerchantOffer());
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void tossed(ItemTossEvent event) {
        if (event.getPlayer() instanceof ServerPlayer owner) {
            var order = live(owner);
            if (order != null) order.toss(event.getEntity());
        }
    }

    static CrewOrder awaitingPickup(MinecraftServer server) {
        var order = ACTIVE.get(server);
        return order != null && order.round.step == Step.TOSSED ? live(order.owner) : null;
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        var order = ACTIVE.get(event.getServer());
        if (order == null || live(order.owner) == null) return;
        if (order.lostDrop()) close(order, End.PICKUP);
        else order.settle();
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer owner) {
            var order = ACTIVE.get(owner.serverLevel().getServer());
            if (order != null && order.owner == owner) close(order, End.LEFT);
        }
    }

    @SubscribeEvent
    public static void stopping(ServerStoppingEvent event) {
        var order = ACTIVE.get(event.getServer());
        if (order != null) close(order, End.LEFT);
    }
}
