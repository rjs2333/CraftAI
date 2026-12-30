package longlong.worksite;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.List;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

import static longlong.worksite.WorkshopCommands.message;

/** Local, pointed grants. Reading, marking, starting and stopping are deliberately different verbs. */
final class BaseCommands {
    private BaseCommands() {}

    static LiteralArgumentBuilder<CommandSourceStack> command() {
        var base = Commands.literal("base").executes(c -> status(c.getSource()))
                .then(Commands.literal("status").executes(c -> status(c.getSource())))
                .then(Commands.literal("ledger").executes(c -> ledger(c.getSource())))
                .then(Commands.literal("goods")
                        .then(Commands.argument("price", IntegerArgumentType.integer(1, 64))
                        .then(Commands.argument("keep", IntegerArgumentType.integer(0, 1728))
                        .executes(c -> goods(c.getSource(), IntegerArgumentType.getInteger(c, "price"),
                                IntegerArgumentType.getInteger(c, "keep"))))))
                .then(Commands.literal("open").executes(c -> open(c.getSource(), 0, null))
                        .then(Commands.argument("limit", IntegerArgumentType.integer(1, 16))
                        .executes(c -> open(c.getSource(), IntegerArgumentType.getInteger(c, "limit"), null))))
                .then(Commands.literal("depart")
                        .then(Commands.argument("limit", IntegerArgumentType.integer(1, 16))
                        .executes(c -> open(c.getSource(), IntegerArgumentType.getInteger(c, "limit"), StoryBook.Route.LIGHTS))
                        .then(Commands.literal("trade").executes(c ->
                                open(c.getSource(), IntegerArgumentType.getInteger(c, "limit"), StoryBook.Route.TRADE)))))
                .then(Commands.literal("order").then(Commands.argument("count", IntegerArgumentType.integer(1, 256))
                        .executes(c -> order(c.getSource(), IntegerArgumentType.getInteger(c, "count")))));
        for (String part : List.of("till", "bench", "road", "annex", "noannex", "inspect", "cancel", "stop", "revoke"))
            base.then(Commands.literal(part).executes(c -> change(c.getSource(), part)));
        base.then(Commands.literal("ideas").executes(c -> ideas(c.getSource(), -1))
                .then(Commands.literal("off").executes(c -> ideas(c.getSource(), 0)))
                .then(Commands.literal("allow").then(Commands.argument("budget", IntegerArgumentType.integer(1, 3))
                        .executes(c -> ideas(c.getSource(), IntegerArgumentType.getInteger(c, "budget"))))));
        base.then(Commands.literal("remote")
                .then(Commands.literal("on").executes(c -> remote(c.getSource(), true)))
                .then(Commands.literal("off").executes(c -> remote(c.getSource(), false))));
        var choose = Commands.literal("focus");
        for (String focus : List.of("balance", "road", "sales"))
            choose.then(Commands.literal(focus).executes(c -> selectFocus(c.getSource(), focus)));
        return base.then(choose);
    }

    private static int fail(CommandSourceStack s, String reason) {
        s.sendFailure(message("base." + reason));
        return 0;
    }

    private static void line(CommandSourceStack s, String key, Object... args) {
        s.sendSuccess(() -> message("base." + key, args), false);
    }

    private static Component link(String key, String cmd) {
        return message("base.link." + key).copy().withStyle(style -> style.withColor(ChatFormatting.AQUA)
                .withClickEvent(JournalReply.link(ClickEvent.Action.SUGGEST_COMMAND, "/ourscraft base " + cmd)));
    }

    private static boolean enabled(ServerPlayer owner) {
        return BaseOperations.allowed(owner) && WorkshopConfig.enabled(WorkshopFeatures.Feature.MACHINES);
    }

    private static int goods(CommandSourceStack s, int price, int reserve) {
        return goods(s, price, reserve, s.getPlayer().getMainHandItem(), false);
    }

    static int goods(CommandSourceStack s, int price, int reserve, net.minecraft.world.item.ItemStack sample,
                     boolean countOnce) {
        var owner = s.getPlayer();
        if (!enabled(owner)) return fail(s, "disabled");
        if (sample.isEmpty() || sample.is(Items.EMERALD) || !sample.getComponentsPatch().isEmpty())
            return fail(s, "sample");
        var pos = OrdinaryDeliveryApi.aimed(owner);
        var box = BaseOperations.box(owner.serverLevel(), owner, pos, null);
        if (box == null) return fail(s, "box");
        var b = BaseBook.of(owner);
        if (b.grant != null) return fail(s, "already");
        b.pause();
        b.grant = UUID.randomUUID();
        BaseOperations.mark(box, b.grant);
        b.goods = pos;
        b.dimension = BaseOperations.dimension(owner);
        b.price = price;
        b.reserve = reserve;
        b.product = BuiltInRegistries.ITEM.getKey(sample.getItem()).toString();
        BaseOperations.syncStall(owner);
        line(s, "goods", ShopCommands.itemName(b.product), price, reserve, link("till", "till"));
        if (countOnce) {
            int count = BaseStock.count(box, sample.getItem());
            int floor = b.keep(sample.getItem());
            line(s, "stock_once", count, floor, Math.max(0, count - floor));
        }
        return 1;
    }

    private static int change(CommandSourceStack s, String action) {
        var owner = s.getPlayer();
        var b = BaseBook.find(owner);
        if (b == null || b.grant == null) return fail(s, "none");
        // A player can always stop or revoke, even while away or after features are disabled.
        if (action.equals("stop")) {
            b.pause();
            line(s, "stopped");
            return 1;
        }
        if (action.equals("revoke")) {
            b.revoke();
            line(s, "revoked");
            return 1;
        }
        if (action.equals("noannex")) {
            b.annex = null;
            b.setDirty();
            line(s, "annex.off");
            return 1;
        }
        if (action.equals("cancel")) {
            if (!b.pending()) return fail(s, "noorder");
            b.cancelled = true;
            b.pause();
            line(s, "cancelled", b.orderNumber, b.delivered, b.requested);
            return 1;
        }
        if (!enabled(owner)) return fail(s, "disabled");
        if (!b.dimension.equals(BaseOperations.dimension(owner))) return fail(s, "elsewhere");
        var level = owner.serverLevel();
        if (action.equals("inspect")) {
            if (b.road == null || !b.tile(3).closerToCenterThan(owner.position(), 9)
                    || !VillageRoad.ready(level, b)) return fail(s, "notlit");
            if (b.inspected) return fail(s, "done");
            if (Commission.awaitingLamps(owner, b)) return fail(s, "handlamp");
            // Each path has a single inspection. Don't spend it before the story can use it.
            if (LanternWalk.needsLetter(owner, b)) {
                s.sendFailure(message("base.mail_first", StoryPage.story("status"), StoryPage.story("decline")));
                return 0;
            }
            b.inspected = true;
            b.record(BaseOperations.day(level), "inspect", "minecraft:torch", 3, 0, "");
            VillageRoad.mark(owner, b);
            if (LanternWalk.read(owner, b).step() == LanternWalk.Step.SIGN)
                JournalReply.related(owner, "story check");
            line(s, "welcome", b.lamps(), b.earnings, link("ledger", "ledger"));
            return 1;
        }
        var pos = OrdinaryDeliveryApi.aimed(owner);
        if (pos == null || !BaseOperations.inYard(b, pos) || !BaseOperations.ticking(level, pos)) return fail(s, "yard");
        if (action.equals("till")) {
            var till = BaseOperations.box(level, owner, pos, null);
            if (till == null || b.goods.equals(pos)) return fail(s, "tillbox");
            if (BaseOperations.sameTill(owner, b, pos)) {
                s.sendSuccess(() -> JournalAction.text("till_same"), false);
                return 1;
            }
            b.pause();
            b.till = pos;
            b.siteVersion++;
            BaseOperations.mark(till, b.grant);
            line(s, "till", link("bench", "bench"), link("road", "road"), link("open", "open"));
        } else if (action.equals("bench")) {
            if (!level.getBlockState(pos).is(Blocks.CRAFTING_TABLE) || !level.mayInteract(owner, pos))
                return fail(s, "table");
            b.pause();
            b.bench = pos;
            line(s, "bench", message("base.inputs." + inputs(b)), link("road", "road"), link("open", "open"));
        } else if (action.equals("annex")) {
            if (b.annex != null) return fail(s, "annex.exists");
            if (!BaseAnnex.mark(owner, b, pos)) return fail(s, "annex.space");
            line(s, "annex.mark", link("open", "open"), link("noannex", "noannex"));
        } else {
            if (!VillageRoad.preview(owner, b, pos, owner.getDirection())) return fail(s, "strip");
            line(s, "stripmarked", StoryPage.link("walk", "desk"), link("open", "open"));
        }
        return 1;
    }

    private static String inputs(BaseBook b) {
        if (b.item() == Items.PAPER) return "paper";
        if (b.item() == Items.STICK) return "stick";
        if (b.item() == Items.BREAD) return "bread";
        return b.item() == Items.TORCH ? "torch" : "none";
    }

    private static int selectFocus(CommandSourceStack s, String action) {
        if (!enabled(s.getPlayer())) return fail(s, "disabled");
        BaseBook b = BaseBook.find(s.getPlayer());
        if (b == null || b.grant == null) return fail(s, "none");
        b.focus = action;
        b.setDirty();
        line(s, "focus", message("base.focus." + action));
        return 1;
    }

    private static int ideas(CommandSourceStack s, int budget) {
        var owner = s.getPlayer();
        var b = BaseBook.find(owner);
        if (budget == 0) {
            BaseIdeas.revoke(b);
            line(s, "ideas.off");
        } else if (budget < 0) {
            line(s, "ideas.hint");
            line(s, "ideas.budget", BaseIdeas.remaining(b), link("allow", "ideas allow 1"), link("noideas", "ideas off"));
        } else {
            if (!enabled(owner) || b == null || !b.open) return fail(s, "closed");
            var scope = DesktopScopeApi.togetherScope(s.getServer(), owner.getUUID());
            if (scope == null) return fail(s, "pair");
            if (b.ideas != null) return fail(s, "ideas.busy");
            b.ideas = new BaseIdeas(scope, b.serial, budget);
            line(s, "ideas.checking", link("noideas", "ideas off"));
        }
        return 1;
    }

    private static int remote(CommandSourceStack s, boolean enable) {
        var owner = s.getPlayer();
        BaseBook b = BaseBook.find(owner);
        if (b == null || b.grant == null) return fail(s, "none");
        if (enable && (!enabled(owner) || DesktopScopeApi.togetherScope(s.getServer(), owner.getUUID()) == null))
            return fail(s, "pair");
        b.qq = enable;
        b.revision = UUID.randomUUID();
        b.setDirty();
        line(s, enable ? "remote_on" : "remote_off");
        return 1;
    }

    private static int open(CommandSourceStack s, int limit, StoryBook.Route departure) {
        var owner = s.getPlayer();
        if (!enabled(owner)) return fail(s, "disabled");
        var b = BaseBook.find(owner);
        if (b == null || b.grant == null) return fail(s, "none");
        if (!b.dimension.equals(BaseOperations.dimension(owner))) return fail(s, "elsewhere");
        if (b.till == null) return fail(s, "tillbox");
        if (!b.goods.closerToCenterThan(owner.position(), 12)) return fail(s, "yard");
        var level = owner.serverLevel();
        if (BaseOperations.box(level, owner, b.goods, b.grant) == null
                || BaseOperations.box(level, owner, b.till, b.grant) == null) return fail(s, "reason.recheck");
        if (b.bench != null && (!BaseOperations.ticking(level, b.bench)
                || !level.getBlockState(b.bench).is(Blocks.CRAFTING_TABLE))) return fail(s, "reason.nobench");
        if (departure != null && (b.open || !LanternWalk.canDepart(owner, b))) return fail(s, "cannot_depart");
        if (limit > 0) b.limit = limit;
        b.open = true;
        b.departure = departure;
        b.revision = UUID.randomUUID();
        b.reason = departure == null ? "check" : "departure";
        b.setDirty();
        ShopBook.of(owner).rememberCounter(b.product, b.reserve);
        String notice = departure == null ? "opened" : departure == StoryBook.Route.TRADE ? "depart_trade" : "departing";
        line(s, notice, ShopCommands.itemName(b.product), b.limit, link("stop", "stop"));
        return status(s);
    }

    private static int order(CommandSourceStack s, int count) {
        var owner = s.getPlayer();
        if (!enabled(owner)) return fail(s, "disabled");
        BaseBook b = BaseBook.find(owner);
        if (b == null || !b.open) return fail(s, "closed");
        if (b.departure != null) return fail(s, "reason.departure");
        if (b.bench == null || !BaseWorkshop.supported(b.item())) return fail(s, "unsupported");
        if (b.pending()) return fail(s, "busy");
        b.requested = count;
        b.delivered = 0;
        b.cancelled = false;
        b.orderNumber++;
        b.revision = UUID.randomUUID();
        b.setDirty();
        line(s, "accepted", b.orderNumber, ShopCommands.itemName(b.product), count, link("cancel", "cancel"));
        return 1;
    }

    private static int status(CommandSourceStack s) {
        var owner = s.getPlayer();
        if (!ShopCounter.authorized(owner)) return fail(s, "disabled");
        BaseBook b = BaseBook.find(owner);
        if (b == null || b.grant == null) {
            line(s, "start", link("goods", "goods 24 3"));
            if (b != null && b.serial > 0) line(s, "totals", b.sold, b.earnings, b.produced, link("ledger", "ledger"));
            return 1;
        }
        line(s, "state", ShopCommands.itemName(b.product), b.price, b.reserve, b.limit);
        if (b.stallReserve > 0) line(s, "shared", ShopCommands.itemName(b.stallItem), b.stallReserve);
        if (b.open) {
            line(s, "working", BaseOperations.activity(owner, b), link("stop", "stop"));
        } else if (b.till == null) {
            line(s, "needtill", link("till", "till"));
        } else {
            var booking = StoryPage.booking(owner, b);
            line(s, "rest", booking != null ? booking : link("open", "open"), link("revoke", "revoke"));
        }
        if (b.requested > 0) {
            String phase = b.cancelled ? "cancelled" : !b.pending() ? "filled"
                    : b.delivered > 0 ? "partial" : "accepted";
            line(s, "order", b.orderNumber, message("base.phase." + phase), b.delivered, b.requested);
        }
        if (b.road != null) {
            var next = b.inspected ? message("base.done") : LanternWalk.needsLetter(owner, b)
                    ? StoryPage.link("walk", "desk") : link("inspect", "inspect");
            line(s, "road", b.lamps(), next);
        }
        if (b.annex != null) {
            var a = b.annex;
            s.sendSuccess(() -> JournalBusiness.annexTerms(a.view(), b.preferences).copy()
                    .append(" ").append(link("noannex", "noannex")), false);
        }
        if (b.ideas != null) line(s, "ideas.on", BaseIdeas.remaining(b), link("noideas", "ideas off"));
        line(s, "totals", b.sold, b.earnings, b.produced, link("ledger", "ledger"));
        return 1;
    }

    private static int ledger(CommandSourceStack s) {
        var owner = s.getPlayer();
        if (!ShopCounter.authorized(owner)) return fail(s, "disabled");
        var b = BaseBook.find(owner);
        if (b == null || b.receipts.isEmpty()) return fail(s, "empty");
        line(s, "journal");
        b.receipts.stream().skip(Math.max(0, b.receipts.size() - 6)).forEach(r -> {
            var item = ShopCommands.itemName(r.item());
            if (r.action().equals("trade")) {
                var job = Component.translatable("entity.minecraft.villager." + ResourceLocation.parse(r.witness()).getPath());
                line(s, "receipt.trade", r.number(), r.day(), job, item, r.quantity(), r.earned());
            } else {
                line(s, "receipt." + r.action(), r.number(), r.day(), item, r.quantity());
            }
        });
        return 1;
    }
}
