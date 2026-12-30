package longlong.worksite;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;
import static longlong.worksite.JournalAction.text;

/** A quote is assembled from the server's own subject and ledger, not client display text. */
final class JournalTerms {
    private JournalTerms() {}

    private static String at(BlockPos position) {
        return position.getX() + ", " + position.getY() + ", " + position.getZ();
    }

    private static Component north(net.minecraft.core.Direction direction) {
        return text("side." + direction.getName());
    }

    static List<Component> describe(ServerPlayer owner, JournalAction.Request request, JournalSubject subject) {
        var lines = new ArrayList<Component>();
        var route = request.route();
        String key = JournalLabels.key(route);
        String[] words = route.split(" ", 5);
        var target = request.target();
        if (subject.block() != null) {
            lines.add(text("block", subject.block().getBlock().getName(), at(target.block()), north(target.face())));
        } else if (subject.person() != null) {
            lines.add(text("person", Component.literal(subject.person().getDisplayName().getString())));
        }
        if (subject.offer() != null) {
            var o = subject.offer();
            lines.add(text("offer", o.row(), ShopCommands.itemName(o.item()), o.price(), o.remaining()));
        }
        if (subject.position() != null)
            lines.add(text("here", at(subject.position())));

        if (key.startsWith("base.")) {
            if (subject.commission() != null)
                lines.add(text("site_change", subject.commission().id()));
            if (subject.sameTill()) lines.add(text("till_same"));
            else base(owner, lines, key, words, request);
        } else if (key.equals("shop.open") || key.equals("shop.hand")) {
            var stall = subject.stall();
            lines.add(text("stall", ShopCommands.itemName(stall.item()), stall.keep()));
            var reduction = stall.reduction();
            if (reduction != null) {
                String change = reduction.pause() ? "shared_pause" : stall.open() ? "shared_active" : "shared_less";
                lines.add(text(change, ShopCommands.itemName(reduction.product()), reduction.before(), reduction.after()));
            }
        } else if (key.startsWith("relay.start.") || key.startsWith("relay.client.")) {
            lines.add(text("build"));
            if (key.equals("relay.start.blind")) lines.add(text("note", route.split(" ", 4)[3]));
        } else if (key.startsWith("skill.")) {
            var lesson = subject.lessonTitle();
            if (lesson != null) lines.add(lesson);
            skill(lines, route, key, words);
        } else if (key.startsWith("journey.")) {
            if (key.equals("journey.forget")) return JournalMemory.deletionPreview(owner, route);
            if (key.equals("journey.remember")) lines.add(text("note", route.split(" ", 3)[2]));
            if (key.equals("journey.quiz") || key.equals("journey.keep") || key.equals("journey.seal"))
                lines.add(text("note", route.split(" ", 4)[3]));
            lines.add(text(switch (key) {
                case "journey.seal", "journey.cancel", "journey.move",
                     "journey.go", "journey.confirm", "journey.quiz" -> key;
                case "journey.keep", "journey.remember" -> "draft";
                default -> "travel";
            }));
        } else if (key.equals("lookout.off")) {
            lines.add(JournalCare.text("disable.detail"));
        } else if (key.startsWith("factory.")) {
            lines.add(text(key.equals("factory.next") ? "switch" : "observe"));
        } else if (key.startsWith("story.")) {
            lines.add(text(switch (key) {
                case "story.check" -> {
                    if (subject.early()) yield subject.act() == StoryBook.Act.HOME ? "story.no_inspection" : "story.no_receipt";
                    yield subject.act() == StoryBook.Act.HOME ? "story.sign" : key;
                }
                case "story.decline", "story.start" -> key;
                default -> "story";
            }));
        } else if (key.startsWith("wish.")) {
            lines.add(text(switch (key) {
                case "wish.pass", "wish.accept", "wish.move" -> key;
                default -> "wish";
            }));
        } else if (key.startsWith("commission.")) {
            if (route.equals("commission cancel") && subject.commission() != null)
                lines.add(text("commission_number", subject.commission().id()));
            lines.add(text(key.equals("commission.cancel") || key.equals("commission.decline")
                    ? "decline" : "commission"));
        } else if (key.startsWith("relay.blueprint.")) {
            if (key.equals("relay.blueprint.import") || key.equals("relay.blueprint.export"))
                lines.add(text(key, words[3] + ".json"));
            else lines.add(text("blueprint"));
        } else {
            if (key.equals("relay.finish")) lines.add(text("note", route.split(" ", 3)[2]));
            lines.add(text(switch (key) {
                case "allow-follow", "allow-delivery", "connect", "disconnect", "shop.invite",
                        "crew.invite", "crew.maid", "crew.chest", "crew.check", "crew.cancel",
                        "relay.confirm", "relay.undo", "relay.follow", "relay.cancel", "relay.pass",
                        "lookout.on", "lookout.resume" -> key;
                default -> "local";
            }));
        }
        return List.copyOf(lines);
    }

    private static void base(ServerPlayer owner, List<Component> lines, String key, String[] words,
                             JournalAction.Request request) {
        var b = BaseBook.find(owner);
        boolean current = b != null && b.grant != null && ShopCounter.authorized(owner);
        var target = request.target();
        switch (key) {
            case "base.goods" -> {
                lines.add(text("goods", request.sample().getDescription(), words[2], words[3]));
                lines.add(text("sample_only"));
            }
            case "base.road" -> {
                lines.add(text("path", north(target.forward()), at(target.block().relative(target.forward(), 6))));
                lines.add(text("path_cost"));
            }
            case "base.annex" -> {
                var across = target.forward().getClockWise();
                lines.add(text("land", at(target.block().relative(across, -1).above()),
                        at(target.block().relative(across).above(3))));
                lines.add(text("annex_cost"));
            }
            case "base.open", "base.depart", "base.depart.trade" -> {
                if (current) {
                    int limit = words.length > 2 ? Integer.parseInt(words[2]) : b.limit;
                    lines.add(text("business", b.item().getDescription(), b.price, b.keep(b.item()), limit));
                    lines.add(text("chests", at(b.goods), b.till == null ? text("unset") : at(b.till)));
                    if (b.bench != null) lines.add(text("bench", at(b.bench)));
                    if (b.road != null && b.lamps() < 3 && !b.inspected)
                        lines.add(text("lamps", at(b.road), at(b.tile(6)), 3 - b.lamps()));
                    lines.add(JournalBusiness.terms(owner, limit));
                } else lines.add(text("need_stock"));
                lines.add(text(key));
            }
            case "base.order" -> {
                if (current && b.item() != Items.AIR) {
                    int quantity = Integer.parseInt(words[2]);
                    lines.add(text("order", b.item().getDescription(), quantity, at(b.goods)));
                    lines.add(BaseWorkshop.orderCost(owner, b.item(), quantity));
                } else lines.add(text("need_stock"));
            }
            case "base.ideas.allow" -> lines.add(text("budget", words[3]));
            case "base.cancel" -> {
                if (current && b.pending()) lines.add(text("partial", b.orderNumber, b.delivered, b.requested));
                lines.add(text(key));
            }
            case "base.revoke" -> {
                if (current) lines.add(text("chests", at(b.goods), b.till == null ? text("unset") : at(b.till)));
                lines.add(text(key));
            }
            case "base.focus.balance", "base.focus.road", "base.focus.sales" -> lines.add(text("priority"));
            case "base.till", "base.inspect", "base.bench", "base.remote.on" -> lines.add(text(key));
            default -> lines.add(text("local"));
        }
    }

    private static void skill(List<Component> lines, String route, String key, String[] words) {
        if (key.startsWith("skill.teach.") || key.equals("skill.counter") || key.equals("skill.revise"))
            lines.add(text("note", route.split(" ", 4)[3]));
        if (key.equals("skill.restore")) lines.add(text("exception", words[3]));
        lines.add(text(switch (key) {
            case "skill.exam", "skill.demo" -> "coal";
            case "skill.import" -> "skill.import";
            case "skill.share", "skill.export" -> "share";
            case "skill.forget", "skill.cancel", "skill.finish" -> key;
            default -> "learn";
        }));
    }
}
