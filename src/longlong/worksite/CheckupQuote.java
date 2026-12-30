package longlong.worksite;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;
import static longlong.worksite.Checkup.line;
import static longlong.worksite.Checkup.refuse;

/** At most one outstanding estimate per local world. The result is never saved or accepted as a job. */
final class CheckupQuote {
    private CheckupQuote() {}
    private static final Map<MinecraftServer, Pending> ACTIVE = new IdentityHashMap<>();

    private record Pending(ServerPlayer owner, Checkup.Site site, ResourceLocation item, int count, Object key,
                           CheckupAe2.Network network, List<?> patterns, Future<?> calculation,
                           BooleanSupplier stillNeeded, java.util.concurrent.CompletableFuture<Component> receipt) {}

    static boolean installed() { return ModList.get().isLoaded("ae2"); }

    static int start(ServerPlayer owner, Checkup.Site site, ResourceLocation item, int count, BooleanSupplier stillNeeded)
            throws ReflectiveOperationException {
        var server = site.level().getServer();
        if (ACTIVE.containsKey(server)) return refuse(owner, "quote.busy");
        if (!CheckupAe2.supported()) return refuse(owner, "quote.version");
        if (!BuiltInRegistries.ITEM.containsKey(item)) return refuse(owner, "quote.item");
        var target = BuiltInRegistries.ITEM.get(item).getDefaultInstance();
        if (target.isEmpty() || !item.equals(BuiltInRegistries.ITEM.getKey(target.getItem())))
            return refuse(owner, "quote.item");
        try {
            var network = CheckupAe2.bind(owner, site);
            var key = CheckupAe2.item(target);
            var patterns = network.patterns(key);
            if (patterns.isEmpty()) {
                JournalReply.tell(owner, line("quote.pattern", item.toString(), count).append("\n").append(site.stamp()));
                return 0;
            }
            var calculation = CheckupAe2.calculate(owner, site, network, key, count);
            ACTIVE.put(server, new Pending(owner, site, item, count, key, network, patterns, calculation, stillNeeded,
                    JournalReply.estimate(owner)));
        } catch (CheckupAe2.Refusal problem) {
            return refuse(owner, "quote." + problem.key);
        }
        JournalReply.tell(owner, line("quote.pending", item.toString(), count)
                .append(" ").append(line("quote.cancel").withStyle(ChatFormatting.AQUA)
                        .withStyle(s -> s.withClickEvent(JournalReply.link(ClickEvent.Action.RUN_COMMAND,
                                "/ourscraft checkup cancel")))));
        return 1;
    }

    static boolean stop(ServerPlayer player) {
        var server = player.serverLevel().getServer();
        var ticket = ACTIVE.get(server);
        if (ticket == null || ticket.owner != player) return false;
        clear(server);
        return true;
    }

    static void clear(MinecraftServer server) {
        var ticket = ACTIVE.remove(server);
        if (ticket != null && !ticket.calculation.isDone()) ticket.calculation.cancel(true);
        if (ticket != null && ticket.receipt != null) ticket.receipt.complete(line("quote.cancelled"));
    }

    static boolean expired(long start, long now) {
        return start < 0 || now < start || now - start >= 200;
    }

    static void poll(MinecraftServer server) {
        var ticket = ACTIVE.get(server);
        if (ticket == null) return;
        var player = ticket.owner;
        if (server.getPlayerList().getPlayer(player.getUUID()) != player) {
            clear(server);
            return;
        }
        String reason = "expired";
        try {
            var site = ticket.site;
            if (player.serverLevel() == site.level() && Checkup.allowed(player)
                    && !expired(site.tick(), site.level().getGameTime()) && site.same(Checkup.sight(player))
                    && ticket.network.same(CheckupAe2.bind(player, site))) {
                if (!ticket.calculation.isDone()) return;
                // Linked requests revalidate the original demand once, on the server thread, before delivery.
                if (ticket.stillNeeded != null && !ticket.stillNeeded.getAsBoolean()) {
                    reason = "demand";
                } else if (!ticket.calculation.isCancelled() && ticket.patterns.equals(ticket.network.patterns(ticket.key))) {
                    // Never wait on the logical server thread, even for an unusual Future implementation.
                    var nativePlan = ticket.calculation.get(0, TimeUnit.NANOSECONDS);
                    var plan = CheckupAe2.plan(nativePlan, ticket.key, ticket.count);
                    var cpus = ticket.network.cpus();
                    var estimate = render(ticket, plan, cpu(cpus, plan.bytes()), site.level().getGameTime());
                    ACTIVE.remove(server);
                    if (ticket.receipt != null) ticket.receipt.complete(estimate);
                    else player.sendSystemMessage(estimate);
                    return;
                }
            }
        } catch (CheckupAe2.Refusal denied) {
            if (denied.key.equals("denied")) reason = "denied";
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError | ExecutionException | TimeoutException failure) {
            Checkup.propagate(failure);
            reason = "unknown";
        }
        if (ticket.receipt != null) ticket.receipt.complete(line("quote." + reason));
        else refuse(player, "quote." + reason);
        clear(server);
    }

    static String cpu(List<CheckupAe2.Cpu> cpus, long bytes) {
        if (cpus.isEmpty()) return "none";
        boolean manual = false, capacity = false;
        for (var cpu : cpus) {
            if ("MACHINE_ONLY".equals(cpu.mode())) continue;
            if (!("ANY".equals(cpu.mode()) || "PLAYER_ONLY".equals(cpu.mode())) || cpu.bytes() < 0)
                return "unknown";
            manual = true;
            if (cpu.bytes() >= bytes) {
                capacity = true;
                if (!cpu.busy()) return "ready";
            }
        }
        return !manual ? "restricted" : !capacity ? "small" : "busy";
    }

    static String result(CheckupAe2.Plan plan, String cpu) {
        if (!plan.missing().rows().isEmpty()) return "missing";
        if (plan.simulation() || plan.emitted() || "unknown".equals(cpu)) return "uncertain";
        return "ready".equals(cpu) ? "ready" : "no_cpu";
    }

    private static Component render(Pending ticket, CheckupAe2.Plan plan, String cpu, long now) {
        var report = line("quote.result", ticket.item.toString(), ticket.count,
                line("quote." + result(plan, cpu))).append("\n").append(ticket.site.stamp())
                .append("\n").append(line("quote.window", ticket.site.tick(), now, plan.bytes(), line("cpu." + cpu)));
        if (!plan.missing().rows().isEmpty()) report.append("\n").append(line("quote.short", materials(plan.missing())));
        if (!plan.used().rows().isEmpty()) report.append("\n").append(line("quote.used", materials(plan.used())));
        if (plan.emitted()) report.append("\n").append(line("quote.emitted"));
        return report;
    }

    private static Component materials(CheckupAe2.Materials materials) {
        var text = Component.empty();
        for (var row : materials.rows()) {
            if (!text.getSiblings().isEmpty()) text.append(" · ");
            text.append(row.id());
            if (row.components()) text.append(line("quote.variant"));
            text.append(line("unit." + row.unit(), row.count()));
        }
        if (materials.truncated()) text.append(line("quote.more"));
        return text;
    }
}
