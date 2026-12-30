package longlong.worksite;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.lang.reflect.InvocationTargetException;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Map;
import longlong.worksite.FactoryChallengeRound.Step;
import longlong.worksite.FactoryChallengeRound.Subject;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import static longlong.worksite.WorkshopCommands.message;

@EventBusSubscriber(modid = WorkshopConfig.MOD_ID)
public final class FactoryChallenge {
    // There is only one real singleplayer owner. Inactive servers have no polling work.
    private static final Map<MinecraftServer, FactoryChallengeStation> ACTIVE = new IdentityHashMap<>();

    private FactoryChallenge() {}

    static LiteralArgumentBuilder<CommandSourceStack> command() {
        var root = Commands.literal("factory").executes(c -> status(c.getSource(), false))
                .then(Commands.literal("status").executes(c -> status(c.getSource(), false)))
                .then(Commands.literal("next").executes(c -> status(c.getSource(), true)))
                .then(Commands.literal("cancel").executes(c -> cancel(c.getSource())));
        for (var subject : Subject.values()) {
            var choice = Commands.literal(subject.key()).executes(c -> start(c.getSource(), subject, false));
            if (subject.electric()) choice.requires(s -> electric())
                    .then(Commands.literal("here").executes(c -> start(c.getSource(), subject, true)));
            root.then(choice);
        }
        return root;
    }

    private static boolean electric() {
        return electricBlocker() == null;
    }

    static String electricBlocker() {
        if (!FactoryChallengeStation.enabled(Subject.POWER)) return "power_settings";
        return ModList.get().isLoaded("mekanism") ? null : "power_mod";
    }

    private static int cancel(CommandSourceStack source) {
        if (!WorkshopCommands.localOwner(source)) return 0;
        boolean removed = ACTIVE.remove(source.getServer()) != null;
        source.sendSuccess(() -> message(removed ? "factory.cancelled" : "factory.idle"), false);
        return 1;
    }

    private static int fail(CommandSourceStack source, String key, Object... args) {
        source.sendFailure(message("factory." + key, args));
        return 0;
    }

    private static Component setup(Subject subject, boolean here) {
        var key = "factory.setup." + subject.key();
        return subject.electric() ? message(key, here ? " here" : "") : message(key);
    }

    private static int start(CommandSourceStack source, Subject subject, boolean here) {
        if (!WorkshopCommands.localOwner(source)) return 0;
        var player = source.getPlayer();
        if (!ShopCounter.authorized(player) || !FactoryChallengeStation.enabled(subject))
            return fail(source, "disabled");
        if (ACTIVE.containsKey(source.getServer())) return fail(source, "busy");
        if (here && !FactoryChallengeChamber.ordinary(player)) return fail(source, "here.policy");
        FactoryChallengeStation station;
        try {
            station = FactoryChallengeStation.select(player, subject, here);
            if (station == null || !station.current()) {
                if (here) return fail(source, "here.target");
                if (subject.electric() && FactoryChallengeChamber.ordinary(player))
                    return fail(source, "here.required", subject.key());
                return fail(source, subject.electric() ? "chamber" : "target." + subject.key());
            }
            station.observe(station.round.start);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            propagate(failure);
            return fail(source, "unavailable");
        }
        if (station.round.step == Step.INVALID) {
            source.sendFailure(setup(subject, here));
            return 0;
        }
        var book = FactoryChallengeBook.of(player);
        book.card = subject;
        book.last = null;
        ACTIVE.put(source.getServer(), station);
        if (subject == Subject.SPRINT) {
            var story = Story.kiln(player);
            if (story != null) story.beginKiln(station.round);
        }
        JournalReply.tell(player, progress(station.round, station.round.start));
        JournalReply.tell(player, message(here ? "factory.here.controls" : "factory.controls"));
        return 1;
    }

    private static int status(CommandSourceStack source, boolean next) {
        if (!WorkshopCommands.localOwner(source)) return 0;
        var player = source.getPlayer();
        if (!ShopCounter.authorized(player)) return fail(source, "disabled");
        var active = ACTIVE.get(source.getServer());
        if (active != null && !next) {
            long now = player.serverLevel().getGameTime();
            if (active.owner != player || active.round.expired(now) || !active.current()) {
                ACTIVE.remove(source.getServer());
                return fail(source, "lost");
            }
            JournalReply.tell(player, progress(active.round, now));
            JournalReply.tell(player, message(active.here() ? "factory.here.controls" : "factory.controls"));
            return 1;
        }
        var book = FactoryChallengeBook.of(player);
        if (next) {
            if (ACTIVE.remove(source.getServer()) != null) JournalReply.tell(player, message("factory.cancelled"));
            book.last = null;
            book.card = FactoryChallengeStation.enabled(Subject.SPRINT) ? book.card.next(electric()) : Subject.STOCK;
        }
        if (book.last != null && FactoryChallengeStation.enabled(book.last.subject()))
            JournalReply.tell(player, result(book));
        var card = FactoryChallengeStation.enabled(book.card) ? book.card : Subject.STOCK;
        boolean electric = electric();
        boolean offerHere = electric && FactoryChallengeChamber.ordinary(player);
        JournalReply.tell(player, setup(card, offerHere));
        if (!FactoryChallengeStation.enabled(Subject.SPRINT)) {
            JournalReply.tell(player, message("factory.machines"));
            return 1;
        }
        JournalReply.tell(player, message("factory.choices"));
        if (electric) JournalReply.tell(player, message(offerHere ? "factory.here.choices" : "factory.electric"));
        if (book.sprint > 0)
            JournalReply.tell(player, message("factory.best.sprint", seconds(book.sprint)));
        if (book.energy > 0 && electric) JournalReply.tell(player, message("factory.best.energy", book.energy));
        return 1;
    }

    static Component progress(FactoryChallengeRound round, long now) {
        var reading = round.reading();
        Component hint;
        if (round.step == Step.COOK) {
            hint = message("factory.step.cook", round.made, round.subject == Subject.JAM ? 1 : 3, round.progress());
        } else if (reading != null) {
            hint = message("factory.reading", message("factory.step." + round.step.key()), reading.stored(),
                    reading.rate(), reading.progress(), reading.required());
        } else if (round.subject == Subject.STOCK) {
            hint = message("factory.count", round.stock, message("factory.step." + round.step.key()));
        } else hint = message("factory.step." + round.step.key());
        return message("factory.progress", message("factory.title." + round.subject.key()), round.secondsLeft(now), hint);
    }

    static String seconds(int ticks) { return String.format(Locale.ROOT, "%.2f", ticks / 20.0); }

    private static Component result(FactoryChallengeBook book) {
        var last = book.last;
        return switch (last.subject()) {
            case STOCK -> message("factory.pass.stock");
            case JAM -> message("factory.pass.jam");
            case POWER -> message("factory.pass.power");
            case SPRINT -> message("factory.pass.sprint", seconds(last.ticks()), seconds(book.sprint));
            case ENERGY -> message("factory.pass.energy", last.energy(), book.energy);
        };
    }

    static boolean inProgress(ServerPlayer player) {
        return activeRound(player) != null;
    }

    static FactoryChallengeRound activeRound(ServerPlayer player) {
        var active = ACTIVE.get(player.serverLevel().getServer());
        return active != null && active.owner == player ? active.round : null;
    }

    static String summary(ServerPlayer player) {
        if (player == null || !ShopCounter.authorized(player)) return "";
        var active = ACTIVE.get(player.serverLevel().getServer());
        if (active != null) {
            var round = active.round;
            long now = player.serverLevel().getGameTime();
            if (active.owner != player || round.expired(now) || !active.current()) return "";
            return liveSummary(round, now);
        }
        var book = FactoryChallengeBook.existing(player);
        if (book != null && book.last != null && FactoryChallengeStation.enabled(book.last.subject())) {
            String proof = switch (book.last.subject()) {
                case STOCK -> "6→3→6，补货完成，不算产量";
                case JAM -> "解除玻璃堵口，已新烧出1块石头";
                case SPRINT -> "新烧出3块石头，用时" + seconds(book.last.ticks()) + "秒";
                case POWER -> "缺电停机后重新推进，未核算产量";
                case ENERGY -> "新产2份铁粉，机内储能净降" + book.last.energy();
            };
            return "工厂质检上局通过：" + proof + "。想试下一题？在「工厂攻防战」点「更多」里的「放弃并换题」。";
        }
        var card = book != null && FactoryChallengeStation.enabled(book.card) ? book.card : Subject.STOCK;
        boolean here = card.electric() && FactoryChallengeChamber.ordinary(player);
        String challenge = switch (card) {
            case STOCK -> "六块圆石补货";
            case SPRINT -> "45 秒烧石";
            case JAM -> "玻璃堵口";
            case POWER -> here ? "本机断电挑战" : "断电重启";
            case ENERGY -> here ? "本机能耗挑战" : "能耗测量";
        };
        return "工厂质检待开局：" + card.title + "。" + (here ? "先对准自己的同伴，在「伙伴小队」点「选定同伴」。" : "")
                + card.setup + "。对准目标，在「工厂攻防战」点「更多」，选「" + challenge + "」"
                + (here ? "，只授权这一台、这一局。" : "。");
    }

    static String liveSummary(FactoryChallengeRound round, long now) {
        String detail = switch (round.subject) {
            case STOCK -> "，上次读到" + round.stock + "块圆石";
            case SPRINT, JAM -> round.step == Step.COOK ? "，已出炉" + round.made + "块石头" : "";
            case POWER, ENERGY -> "，上次进度" + round.reading().progress() + "/" + round.reading().required();
        };
        return "工厂质检：" + round.subject.title + detail + "，剩" + round.secondsLeft(now)
                + "秒。" + round.step.hint + "。想停下就在「工厂攻防战」点「取消本轮」。";
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        var station = ACTIVE.get(server);
        if (station == null) return;
        var player = station.owner;
        var round = station.round;
        if (!ShopCounter.authorized(player) || player.serverLevel() != station.level
                || !FactoryChallengeStation.enabled(round.subject)) {
            ACTIVE.remove(server);
            return;
        }
        long now = station.level.getGameTime();
        if (round.expired(now)) {
            ACTIVE.remove(server);
            player.sendSystemMessage(message("factory.timeout"));
            return;
        }
        // A local grant must not survive even a brief loss of access between five-tick readings.
        boolean due = round.due(now);
        if (!due && !station.here()) return;
        Step before = round.step;
        int made = round.made;
        try {
            if (!station.current()) {
                ACTIVE.remove(server);
                player.sendSystemMessage(message("factory.lost"));
                return;
            }
            if (!due) return;
            station.observe(now);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            ACTIVE.remove(server);
            propagate(failure);
            player.sendSystemMessage(message("factory.unavailable"));
            return;
        }
        if (round.step == Step.INVALID) {
            ACTIVE.remove(server);
            player.sendSystemMessage(message("factory.invalid." + round.subject.key()));
        } else if (round.step == Step.DONE) {
            ACTIVE.remove(server);
            var book = FactoryChallengeBook.of(player);
            book.finish(round, now);
            StarEvents.emit(player, "factory", round.subject.key(), 1);
            StarEvents.first(player, "factory", round.subject.key());
            var story = round.subject == Subject.SPRINT ? Story.kiln(player) : null;
            // last was just measured by this station. sprint is a historical personal best.
            boolean recorded = story != null && story.finishKiln(round, book.last);
            player.sendSystemMessage(result(book));
            player.sendSystemMessage(recorded ? StoryPage.kilnNotice(story) : message("factory.again"));
        } else if (round.step != before || round.made != made) {
            player.sendSystemMessage(progress(round, now));
        }
    }

    private static void propagate(Throwable failure) {
        if (failure instanceof InvocationTargetException call && call.getCause() instanceof Error error
                && !(error instanceof LinkageError)) throw error;
    }

    private static void leave(ServerPlayer player) {
        var server = player.serverLevel().getServer();
        var active = ACTIVE.get(server);
        if (active != null && active.involves(player)) ACTIVE.remove(server);
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) leave(player);
    }

    @SubscribeEvent
    public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) leave(player);
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) { ACTIVE.remove(event.getServer()); }
}
