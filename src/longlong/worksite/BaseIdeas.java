package longlong.worksite;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import longlong.gamechat.Conversation;
import longlong.worksite.client.GameChatHttp;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import static longlong.worksite.WorkshopCommands.message;

/** Per-visit permission, not saved with the shop. A suggestion has no execution path. */
final class BaseIdeas {
    private static final long INTERVAL = java.time.Duration.ofMinutes(1).toNanos();
    private static final int TIMEOUT = 1800;
    private static final int MAX_AGE = 1200;
    private final GameChatHttp bridge = new GameChatHttp();
    private final String scope;
    private long seen;
    private int left;
    private long recheck, expires;
    private CompletableFuture<String> pairing;
    private String epoch;
    private BaseBook.Receipt receipt;
    private String ticket;
    private boolean claimed;
    private CompletableFuture<Conversation.Receipt> reply;

    BaseIdeas(String scope, long after, int budget) {
        this.scope = scope;
        seen = after;
        left = budget;
        pairing = bridge.ideaSession(scope);
    }

    static void revoke(BaseBook b) {
        if (b != null && b.ideas != null) {
            b.ideas.retire();
            b.ideas = null;
        }
    }

    private void retire() {
        if (ticket != null) bridge.retireIdea(ticket);
        if (reply != null) reply.cancel(false);
        ticket = null;
        receipt = null;
        reply = null;
        claimed = false;
    }

    static int remaining(BaseBook book) {
        return book == null || book.ideas == null || book.ideas.epoch == null ? 0 : book.ideas.left;
    }

    private boolean current(ServerPlayer p, BaseBook b) {
        return b.open && b.ideas == this && BaseOperations.allowed(p)
                && WorkshopConfig.enabled(WorkshopFeatures.Feature.MACHINES)
                && scope.equals(DesktopScopeApi.togetherScope(p.serverLevel().getServer(), p.getUUID()));
    }

    private static boolean receptive(ServerPlayer p) {
        return Lookout.readyServer == p.serverLevel().getServer() && p.containerMenu == p.inventoryMenu
                && !p.isSleeping() && !p.isUsingItem() && p.hurtTime == 0 && !p.isOnFire()
                && p.getHealth() > p.getMaxHealth() * .4F;
    }

    /** Called once via the paired companion, before World can emit an automatic event. */
    static String claim(ServerPlayer owner, String id) {
        var b = BaseBook.find(owner);
        var grant = b == null ? null : b.ideas;
        if (grant == null || id == null || !id.equals(grant.ticket) || grant.claimed
                || !grant.current(owner, b) || !receptive(owner)
                || owner.serverLevel().getGameTime() > grant.expires || !b.receipts.contains(grant.receipt)) return "";
        grant.claimed = true;
        return grant.receipt.action() + "|" + grant.receipt.number() + "|" + b.focus;
    }

    private static boolean milestone(BaseBook b, BaseBook.Receipt r) {
        return switch (r.action()) {
            case "trade", "inspect" -> true;
            case "made" -> b.requested > 0 && !b.cancelled && !b.pending();
            case "lamp" -> b.lamps() == 3 && !b.inspected;
            default -> false;
        };
    }

    // The game and World can disconnect independently. A new World pairing
    // must not inherit consent, even if both owner and companion are unchanged.
    private boolean paired(ServerPlayer p, BaseBook b, long now) {
        if (pairing == null && now >= recheck) pairing = bridge.ideaSession(scope);
        if (pairing == null) return true;
        if (!pairing.isDone()) return false;
        var live = pairing.handle((value, error) -> value).join();
        pairing = null;
        if (live == null || epoch != null && !epoch.equals(live)) {
            revoke(b);
            p.sendSystemMessage(message("base.ideas.disconnected"));
            return false;
        }
        if (epoch == null) p.sendSystemMessage(message("base.ideas.on", left,
                message("base.link.noideas").copy().withStyle(style -> style.withColor(ChatFormatting.AQUA)
                        .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/ourscraft base ideas off")))));
        epoch = live;
        recheck = now + 200;
        return true;
    }

    void tick(ServerPlayer p, BaseBook b) {
        if (!current(p, b)) {
            revoke(b);
            return;
        }
        long now = p.serverLevel().getGameTime();
        if (!paired(p, b, now)) return;
        if (ticket != null) {
            readReply(p, b, now);
            return;
        }
        if (left <= 0) {
            revoke(b);
            return;
        }
        if (seen != b.serial) {
            for (var r : b.receipts) if (r.number() > seen && milestone(b, r)) {
                receipt = r;
                expires = now + MAX_AGE;
            }
            seen = b.serial;
        }
        if (receipt == null || now > expires || !receptive(p)
                || b.nextIdeaAt != 0 && System.nanoTime() - b.nextIdeaAt < 0
                || b.observed < 0 || !b.receipts.contains(receipt)) return;
        // Debit on dispatch, never retry an ambiguous POST. Only the opaque ID
        // goes to loopback; World must claim it in this game before delivery.
        ticket = UUID.randomUUID().toString();
        left--;
        b.nextIdeaAt = System.nanoTime() + INTERVAL;
        expires = now + TIMEOUT;
        reply = bridge.idea(ticket, epoch);
    }

    private void readReply(ServerPlayer p, BaseBook b, long now) {
        if (now > expires || !b.receipts.contains(receipt)) {
            retire();
            return;
        }
        if (!reply.isDone()) return;
        Conversation.Receipt answer = reply.handle((value, error) -> value).join();
        if (answer != null && ticket.equals(answer.id()) && !answer.state().terminal()) {
            reply = bridge.poll(ticket);
            return;
        }
        if (!receptive(p)) return;
        if (answer != null && ticket.equals(answer.id()) && !claimed && answer.state() == Conversation.State.STOPPED) {
            if ("shop_pair_changed".equals(answer.error())) {
                revoke(b);
                p.sendSystemMessage(message("base.ideas.disconnected"));
                return;
            }
            if ("shop_busy".equals(answer.error())) {
                left++;
                b.nextIdeaAt = 0;
                retire();
                p.sendSystemMessage(message("base.ideas.deferred", left));
                return;
            }
        }
        if (answer != null && ticket.equals(answer.id()) && claimed
                && answer.state() == Conversation.State.COMPLETED && !answer.reply().isBlank()) {
            String line = answer.reply().replaceAll("[\\p{C}§]+", " ").strip();
            if (line.codePointCount(0, line.length()) > 140)
                line = line.substring(0, line.offsetByCodePoints(0, 139)) + "…";
            var desk = message("base.ideas.desk").copy().withStyle(style -> style.withColor(ChatFormatting.AQUA)
                    .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/ourscraft desk")));
            p.sendSystemMessage(message("base.ideas.reply", receipt.number(), Component.literal(line), desk));
        } else {
            p.sendSystemMessage(message("base.ideas.failed", left));
        }
        retire();
        if (left == 0) revoke(b);
    }
}
