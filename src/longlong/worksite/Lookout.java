package longlong.worksite;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import longlong.learning.LookoutRhythm;
import longlong.worksite.JournalCare.Preferences;
import longlong.worksite.JournalCare.Topic;
import longlong.worksite.WorkshopFeatures.Feature;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.Container;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import static longlong.worksite.WorkshopCommands.message;

/** Local observations only. No dialog request, remote delivery, world search or machine action. */
@EventBusSubscriber(modid = WorkshopConfig.MOD_ID)
public final class Lookout {
    static final String KEY = "key.craftai.lookout_quiet";
    // Written by the client, matched by identity on the integrated server thread.
    static volatile MinecraftServer readyServer;

    private Lookout() {}

    static LiteralArgumentBuilder<CommandSourceStack> command() {
        var root = Commands.literal("lookout").executes(c -> change(c.getSource(), "status"));
        for (String action : List.of("status", "on", "quiet", "resume", "off"))
            root.then(Commands.literal(action).executes(c -> change(c.getSource(), action)));
        return root;
    }

    private static Component link(String label, String command) {
        return message("lookout.link." + label).copy().withStyle(style -> style.withColor(ChatFormatting.AQUA)
                .withClickEvent(JournalReply.link(ClickEvent.Action.RUN_COMMAND, "/craftai " + command)));
    }

    /** Home never opens a screen or offers a new grant, even if tips are off. */
    static void quiet(MinecraftServer server, UUID id, ResourceKey<Level> dimension) {
        var owner = JournalCare.owner(server, id, dimension);
        if (owner == null) return;
        var book = LookoutBook.find(owner, false);
        silence(owner, book, false);
        JournalReply.tell(owner, JournalCare.text(book != null && book.quiet ? "home.quiet" : "home.off"));
    }

    private static void silence(ServerPlayer owner, LookoutBook book, boolean permanently) {
        BaseIdeas.revoke(BaseBook.find(owner));
        if (book != null && book.enabled) book.silence(permanently);
    }

    private static int change(CommandSourceStack source, String action) {
        if (!WorkshopCommands.localOwner(source) || !source.getServer().isSameThread()) return 0;
        var owner = source.getPlayer();
        boolean allowed = WorkshopConfig.enabled(Feature.COOPERATION);
        var book = LookoutBook.find(owner, allowed && action.equals("on"));
        boolean enabled = book != null && book.enabled;
        switch (action) {
            case "quiet", "off" -> silence(owner, book, action.equals("off"));
            case "on", "resume" -> {
                if (!allowed || !enabled && action.equals("resume")) {
                    source.sendFailure(message(allowed ? "lookout.consent" : "lookout.disabled"));
                    return 0;
                }
                book.start();
                if (owner.isAlive() && !owner.isSpectator() && !book.sampled) {
                    book.dimension = owner.level().dimension();
                    bag(owner, book, source.getServer().getTickCount());
                }
            }
        }
        if (book == null || !book.enabled) {
            JournalReply.tell(owner, message("lookout.off", allowed ? link("on", "lookout on")
                    : message("lookout.disabled")));
        } else if (book.quiet) {
            JournalReply.tell(owner, message("lookout.quiet",
                    allowed ? link("resume", "lookout resume") : message("lookout.disabled"), link("off", "lookout off")));
        } else if (!allowed) {
            JournalReply.tell(owner, message("lookout.disabled").copy().append(" ").append(link("off", "lookout off")));
        } else {
            JournalReply.tell(owner, message("lookout.on", Component.keybind(KEY),
                    link("quiet", "lookout quiet"), link("off", "lookout off")));
            var prefs = book.preferences();
            boolean materials = materialsAllowed(), machines = WorkshopConfig.enabled(Feature.MACHINES);
            if (!prefs.anyTips(materials, machines))
                JournalReply.tell(owner, JournalCare.text("none"));
            else if (!materials) JournalReply.tell(owner, message("lookout.no_bag"));
            else if (prefs.work() && !machines) JournalReply.tell(owner, message("lookout.no_work"));
        }
        return 1;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        long now = server.getTickCount();
        if (server.isDedicatedServer() || server.isPublished() || now % 5 != 0) return;
        for (ServerPlayer owner : server.getPlayerList().getPlayers()) {
            if (!server.isSingleplayerOwner(owner.getGameProfile())) continue;
            var book = LookoutBook.find(owner, false);
            if (book == null || !book.enabled || book.quiet) return;
            var prefs = book.preferences();
            if (!WorkshopConfig.enabled(Feature.COOPERATION) || !owner.isAlive() || owner.isSpectator()
                    || owner.isSleeping() || !prefs.anyTips(materialsAllowed(), WorkshopConfig.enabled(Feature.MACHINES))) {
                book.reset();
                return;
            }
            if (book.dimension != owner.level().dimension()) {
                book.reset();
                book.dimension = owner.level().dimension();
            }
            var rhythm = book.rhythm;
            boolean survival = !owner.isCreative();
            boolean fighting = owner.hurtTime > 0 || owner.fallDistance > 3 || owner.isFallFlying()
                    || owner.getLastHurtMobTimestamp() > 0 && owner.tickCount - owner.getLastHurtMobTimestamp() < 40;
            double health = (owner.getHealth() + owner.getAbsorptionAmount()) / (double)owner.getMaxHealth();
            rhythm.vitals(now, survival ? health : 1,
                    survival && owner.isUnderWater() && owner.getAirSupply() < 60,
                    survival && owner.isOnFire() && !owner.hasEffect(MobEffects.FIRE_RESISTANCE), fighting);
            rhythm.station(now, station(owner, prefs));
            bag(owner, book, now);
            boolean busy = readyServer != server || owner.isUsingItem() || owner.containerMenu != owner.inventoryMenu;
            var notice = rhythm.next(now, busy, prefs.pace(), prefs.on(Topic.DANGER));
            if (notice != null) owner.sendSystemMessage(line(notice, prefs, WorkshopConfig.enabled(Feature.RECIPES)));
            return;
        }
    }

    static boolean materialsAllowed() {
        return WorkshopConfig.enabled(Feature.INVENTORY) && WorkshopConfig.enabled(Feature.LEARNING);
    }

    private static void bag(ServerPlayer owner, LookoutBook book, long now) {
        if (!book.preferences().on(Topic.MATERIAL) || !materialsAllowed()) {
            book.ignoreBag();
            return;
        }
        var held = materials(owner.getInventory());
        // Baseline only: don't congratulate the player for old loot, a rejoin or a stack split.
        if (!book.sampled) {
            var stats = owner.getStats();
            for (String id : LookoutBook.MATERIALS) {
                var item = BuiltInRegistries.ITEM.get(ResourceLocation.withDefaultNamespace(id));
                if (stats.getValue(Stats.ITEM_PICKED_UP, item) > 0 || stats.getValue(Stats.ITEM_CRAFTED, item) > 0)
                    held.add(id);
            }
        }
        book.observeBag(now, held);
    }

    static Set<String> materials(Container bag) {
        var held = new HashSet<String>();
        for (int i = 0; i < bag.getContainerSize(); i++) {
            var stack = bag.getItem(i);
            if (stack.isEmpty()) continue;
            var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (id.getNamespace().equals("minecraft") && LookoutBook.MATERIALS.contains(id.getPath()))
                held.add(id.getPath());
        }
        return held;
    }

    private static LookoutRhythm.Blockage station(ServerPlayer owner, Preferences prefs) {
        if (!prefs.work() || !WorkshopConfig.enabled(Feature.MACHINES) || !BaseOperations.allowed(owner)) return null;
        return blockage(BaseBook.find(owner), prefs);
    }

    static LookoutRhythm.Blockage blockage(BaseBook base) {
        return blockage(base, Preferences.DEFAULTS);
    }

    static LookoutRhythm.Blockage blockage(BaseBook base, Preferences prefs) {
        if (base == null || !base.open || base.grant == null || !prefs.on(Topic.WORK)) return null;
        var topic = switch (base.reason) {
            case "material", "supply", "torchstock", "wood" -> Topic.SHORTAGE;
            case "tillfull", "full", "bench", "nobench", "roadblocked", "annexblocked" -> Topic.TROUBLE;
            default -> null;
        };
        if (topic == null || !prefs.on(topic)) return null;
        return new LookoutRhythm.Blockage(base.revision, base.serial, base.reason, base.observed);
    }

    static Component line(LookoutRhythm.Notice notice, Preferences prefs, boolean recipesAllowed) {
        String key = notice.key();
        boolean hints = prefs.recipes() && recipesAllowed;
        Component body = switch (notice.kind()) {
            case CARE -> message("lookout.care." + key);
            case WORK -> key.equals("bench") ? JournalCare.text("bench") : message("lookout.work." + key);
            case MATERIAL -> hints ? message("lookout.material." + key) : JournalCare.text("found",
                    BuiltInRegistries.ITEM.get(ResourceLocation.withDefaultNamespace(key)).getDescription());
        };
        if (!prefs.name().isEmpty()) body = JournalCare.text("address", Component.literal(prefs.name()), body);
        var line = message("lookout.says", body).copy();
        if (notice.kind() == LookoutRhythm.Kind.WORK) {
            line.append(" ").append(link("base", "base status"));
        } else if (notice.kind() == LookoutRhythm.Kind.MATERIAL && hints) {
            String goal = goal(key);
            if (goal != null) line.append(" ").append(link("plan", "pantry plan minecraft:" + goal));
        }
        return line.append(" ").append(link("quiet", "lookout quiet"));
    }

    private static String goal(String id) {
        return switch (id) {
            case "diamond" -> "diamond_pickaxe";
            case "ancient_debris" -> "netherite_scrap";
            case "obsidian" -> "enchanting_table";
            case "iron_ingot" -> "shield";
            case "raw_iron" -> "iron_ingot";
            case "raw_gold" -> "gold_ingot";
            case "raw_copper" -> "copper_ingot";
            case "gold_ingot" -> "golden_apple";
            case "redstone" -> "compass";
            case "amethyst_shard" -> "spyglass";
            case "quartz" -> "comparator";
            case "coal" -> "torch";
            default -> null;
        };
    }
}
