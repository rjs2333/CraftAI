package ourscraft.trial;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Separate test-only mod. Requires its own launch flag and a new, isolated game directory. */
@Mod("ourstrial")
public final class Trial {
    private final String scenario;
    private final String slot;
    private volatile boolean started, ready, finished, reenter, resumed;
    private static volatile String photo;
    private static final java.util.List<String> messages = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final java.util.List<String> suggestions = new java.util.concurrent.CopyOnWriteArrayList<>();
    private Stage stage;
    private JournalTitleStage title;
    private boolean enteredWorld;
    private com.dwinovo.numen.entity.NumenPlayer companion;
    private int stageTime;
    private int stageIndex;
    private int ticks, phase, until, reopen;
    private BlockPos origin, counter;
    private UUID merchantId;
    private long lastReport;

    public Trial() throws IOException {
        if (!"local-qa".equals(System.getProperty("ourscraft.fixture"))) returnOrFail();
        scenario = Files.readString(Path.of("scenario.txt")).trim();
        if (upgrade()) {
            slot = "TrialUpgrade";
            String previous = scenario.equals("journalupgrade") ? "night" : "journalfirst";
            if (!Files.readString(Path.of("upgrade.txt")).equals("OursTrial:" + previous)
                    || !Files.isRegularFile(Path.of("saves", slot, "level.dat"))
                    || Files.exists(Path.of("saves", slot, "session.lock"))) returnOrFail();
        } else {
            slot = "Trial" + System.currentTimeMillis();
            if (Files.exists(Path.of("saves", slot))) returnOrFail();
        }
        if (scenario.equals("coachftb") || scenario.equals("coachmix") || scenario.equals("starsteam"))
            PackCoachStage.prepare();
        NeoForge.EVENT_BUS.addListener(this::client);
        NeoForge.EVENT_BUS.addListener(this::server);
        NeoForge.EVENT_BUS.addListener(this::chat);
        if (scenario.startsWith("shore") || scenario.startsWith("starslens")) NeoForge.EVENT_BUS.addListener(ShoreFrames::frame);
        if (journal()) NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ScreenEvent.Opening.class, e -> {
            if (e.getNewScreen() instanceof net.minecraft.client.gui.screens.ChatScreen) {
                log("FAIL unexpected chat screen in " + scenario);
                finished = true;
            }
        });
    }

    private static void returnOrFail() { throw new IllegalStateException("Isolated QA only"); }

    static synchronized void log(String line) {
        try {
            Files.writeString(Path.of("results.txt"), line + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException failure) { throw new IllegalStateException(failure); }
    }

    private void chat(ClientChatReceivedEvent event) {
        if (!ready) return;
        var line = event.getMessage();
        log("chat " + line.getString());
        messages.add(line.getString());
        line.visit((style, text) -> {
            var click = style.getClickEvent();
            if (click != null && (click.getValue().startsWith("/craftai ")
                    || click.getValue().startsWith("/ourscraft ")
                    && click.getAction() == net.minecraft.network.chat.ClickEvent.Action.SUGGEST_COMMAND))
                suggestions.add(click.getValue());
            return java.util.Optional.empty();
        }, net.minecraft.network.chat.Style.EMPTY);
    }

    static void photo(String name) {
        check(name.matches("[A-Za-z0-9_-]{1,40}"), "invalid capture name");
        photo = name;
    }

    // Start the next illustration after a negative test. Keep every receipt in results.txt and the assertions.
    static void freshChat() {
        var mc = Minecraft.getInstance();
        mc.execute(() -> mc.gui.getChat().clearMessages(false));
    }

    static boolean heard(String text) {
        return messages.stream().anyMatch(s -> s.contains(text));
    }

    static long occurrences(String text) {
        return messages.stream().filter(s -> s.contains(text)).count();
    }

    static String suggestion(String prefix) {
        for (int i = suggestions.size() - 1; i >= 0; i--) {
            var s = suggestions.get(i);
            if (s.startsWith(prefix)) return s.substring(1);
        }
        return "";
    }

    private boolean upgrade() {
        return scenario.equals("journalupgrade") || scenario.equals("starsupgrade") || scenario.equals("shoreold");
    }

    private void client(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (++ticks > 8400 || Files.exists(Path.of("quit.flag")) || finished) {
            mc.stop();
            return;
        }
        if (scenario.equals("journaltitle")) {
            try {
                if (title == null) title = new JournalTitleStage();
                if (title.tick(mc, ticks)) {
                    log("PASS trial complete");
                    finished = true;
                }
            } catch (RuntimeException | AssertionError failure) {
                log("FAIL journaltitle " + failure);
                failure.printStackTrace();
                finished = true;
            }
            return;
        }
        if (ticks % 200 == 0) log("client tick " + ticks + " " + (mc.screen == null ? "playing" : mc.screen.getClass().getSimpleName()));
        if (started && mc.level != null && mc.player != null && mc.hasSingleplayerServer()) {
            if (!enteredWorld && mc.screen == null && mc.getOverlay() == null) {
                enteredWorld = true;
                log("client entered world; focused=" + mc.isWindowActive());
                // Ask once on entry, not after a player deliberately changes focus.
                if (!scenario.startsWith("starslens") && !mc.isWindowActive()) org.lwjgl.glfw.GLFW.glfwFocusWindow(mc.getWindow().getWindow());
            }
            if (photo != null) {
                var name = photo;
                photo = null;
                net.minecraft.client.Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), msg -> {});
            }
            if (reenter) {
                ready = false;
                enteredWorld = false;
                mc.level.disconnect();
                mc.disconnect(new TitleScreen());
                mc.setScreen(new TitleScreen());
                started = false;
                reenter = false;
                resumed = true;
                reopen = ticks + 40;
                until = 0;
            } else ready = true;
            return;
        }
        if (!started && ticks >= reopen && mc.screen instanceof TitleScreen && mc.getOverlay() == null) {
            started = true;
            if (resumed || upgrade()) {
                mc.createWorldOpenFlows().openWorld(slot, () -> mc.setScreen(new TitleScreen()));
            } else {
                boolean village = naturalVillage();
                boolean survival = village || journal() || scenario.equals("survival") || scenario.equals("base")
                        || scenario.equals("outpost") || scenario.equals("shift") || scenario.equals("night");
                var settings = new LevelSettings("OursTrial", survival ? GameType.SURVIVAL : GameType.CREATIVE, false,
                        Difficulty.PEACEFUL, !survival, new GameRules(), WorldDataConfiguration.DEFAULT);
                mc.createWorldOpenFlows().createFreshLevel(slot, settings, new WorldOptions(42814L, village || scenario.equals("shore") || scenario.equals("starsworldshore") || scenario.equals("starslens"), false),
                        WorldPresets::createNormalWorldDimensions, mc.screen);
            }
        }
    }

    private boolean journal() {
        return scenario.startsWith("journal") || scenario.startsWith("stars") || scenario.startsWith("shore")
                || scenario.equals("booknight");
    }

    private boolean naturalVillage() {
        return scenario.equals("village") || scenario.equals("door")
                || scenario.equals("lanternvillage") || scenario.equals("homecoming")
                || scenario.equals("journalvillage");
    }

    private void server(ServerTickEvent.Post event) {
        var server = event.getServer();
        if (!ready || reenter || finished || server.isDedicatedServer() || server.isPublished()
                || !server.getWorldData().getLevelName().equals("OursTrial")
                || !server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getFileName().toString().equals(slot)) return;
        var player = server.getPlayerList().getPlayerByName("OursTrial");
        if (player == null || !server.isSingleplayerOwner(player.getGameProfile()) || server.getTickCount() < until) return;
        try {
            if (server.getTickCount() - lastReport > 140) {
                lastReport = server.getTickCount();
                log("server " + lastReport + " phase " + phase);
            }
            var level = player.serverLevel();
            switch (phase) {
                case 0 -> {
                    var spawn = player.blockPosition();
                    if (naturalVillage() || upgrade()) {
                        origin = spawn;
                        phase = 10;
                        return;
                    }
                    origin = new BlockPos(spawn.getX(), 248, spawn.getZ());
                    counter = origin.north(2);
                    for (int dx = -12; dx <= 12; dx++)
                        for (int dz = -12; dz <= 12; dz++)
                            level.setBlockAndUpdate(origin.offset(dx, -1, dz), Blocks.SMOOTH_STONE.defaultBlockState());
                    level.setDayTime(2600);
                    level.setWeatherParameters(5000, 0, false, false);
                    player.teleportTo(origin.getX() + .5, origin.getY(), origin.getZ() + .5);
                    player.getAbilities().flying = false;
                    player.onUpdateAbilities();
                    log("init " + slot + " " + origin.toShortString());
                    advance(server, 24);
                    if (journal() || scenario.equals("survival") || scenario.equals("base") || scenario.equals("outpost")
                            || scenario.equals("shift") || scenario.equals("night")) phase = 10;
                }
                case 1 -> {
                    level.setBlockAndUpdate(counter, Blocks.CHEST.defaultBlockState());
                    var chest = (ChestBlockEntity)level.getBlockEntity(counter);
                    chest.setItem(0, new ItemStack(Items.IRON_INGOT, 6));
                    chest.setChanged();
                    var villager = EntityType.VILLAGER.create(level);
                    check(villager != null, "villager creation");
                    villager.setVillagerData(villager.getVillagerData().setProfession(VillagerProfession.TOOLSMITH).setLevel(2));
                    villager.setNoAi(true);
                    villager.setPersistenceRequired();
                    villager.moveTo(origin.getX() + 2.5, origin.getY(), origin.getZ() + .5, 90, 0);
                    var offers = new MerchantOffers();
                    offers.add(new MerchantOffer(new ItemCost(Items.IRON_INGOT, 4), new ItemStack(Items.EMERALD), 8, 1, .05f));
                    villager.setOffers(offers);
                    check(level.addFreshEntity(villager), "villager spawn");
                    merchantId = villager.getUUID();
                    aim(player, counter);
                    if (scenario.equals("reuse")) { phase = 10; return; }
                    command(player, "shop open minecraft:iron_ingot 3");
                    check(attempt(player, "shop first") == 0, "stock is not an opening sale");
                    command(player, "shop status");
                    advance(server, 15);
                }
                case 2 -> {
                    var villager = buyer(level);
                    open(player, villager);
                    check(villager.getOffers().getFirst().getUses() == 0, "no sale on open");
                    advance(server, 26);
                }
                case 3 -> {
                    photo = "ask";
                    advance(server, 12);
                }
                case 4 -> {
                    player.closeContainer();
                    var chest = (ChestBlockEntity)level.getBlockEntity(counter);
                    check(chest.getItem(0).getCount()==6, "quote preserves inventory");
                    aim(player, counter);
                    command(player, "shop open minecraft:iron_ingot 2");
                    var stack = chest.removeItem(0, 4);
                    check(stack.getCount()==4 && chest.getItem(0).getCount()==2, "manually withdrew four");
                    var menu = open(player, buyer(level));
                    menu.getSlot(0).setByPlayer(stack);
                    menu.broadcastChanges();
                    advance(server, 15);
                }
                case 5 -> {
                    var menu = (MerchantMenu)player.containerMenu;
                    check(menu.getSlot(2).getItem().is(Items.EMERALD), "real merchant result");
                    menu.clicked(2, 0, ClickType.QUICK_MOVE, player);
                    menu.broadcastChanges();
                    check(menu.getSlot(0).getItem().isEmpty(), "trade consumed payment");
                    check(player.getInventory().countItem(Items.EMERALD)==1, "one emerald paid once");
                    check(buyer(level).getOffers().getFirst().getUses()==1, "one actual trade");
                    player.closeContainer();
                    command(player, "shop status");
                    command(player, "shop status");
                    verifyLedger(server, player);
                    advance(server, 35);
                }
                case 6 -> {
                    photo = "sale";
                    advance(server, 15);
                }
                case 7 -> {
                    phase++;
                    reenter = true;
                }
                case 8 -> {
                    check(resumed, "reloaded");
                    verifyLedger(server, player);
                    check(player.getInventory().countItem(Items.EMERALD)==1, "one emerald after reentry");
                    command(player, "shop status");
                    aim(player, counter);
                    command(player, "shop open minecraft:iron_ingot 2");
                    open(player, buyer(level));
                    advance(server, 24);
                }
                case 9 -> {
                    player.closeContainer();
                    command(player, "shop status");
                    log("PASS first sale, no duplicate, same save, returning buyer");
                    advance(server, 30);
                }
                case 11 -> {
                    // The integrated server has been restarted, so these must come from disk, not an active session.
                    messages.clear();
                    command(player, "shop status");
                    command(player, "shop first");
                    command(player, "wish list");
                    command(player, "wish status");
                    command(player, "skill show 1");
                    command(player, "journey list");
                    command(player, "journey journal");
                    command(player, "factory status");
                    command(player, "relay record");
                    advance(server, 55);
                }
                case 12 -> {
                    check(heard("工具匠买走了铁锭 × 4，付给我们 1 颗绿宝石") &&
                            suggestion("/craftai shop first").equals("craftai shop first"), "opening sale after restart");
                    check(heard("铁锭：成交 2 笔") && heard("已打烊 · 上次卖铁锭，预留 2 个")
                            && suggestion("/craftai shop open ").equals("craftai shop open minecraft:iron_ingot 2"),
                            "saved ledger, last settings suggested, no chest grant");
                    check(heard("第一颗绿宝石") && heard("已实现") && heard("不再提起"), "saved wish choices");
                    check(heard("选址旁的手记第 1 页写着：「金色阶梯上的风」"), "recalled cottage story after restart");
                    check(heard("给检修工具留一格"), "saved reason on skill page");
                    check(heard("金色阶梯上的风") && heard("沿途留下 2 枚脚印"), "saved memory and trip");
                    check(heard("本档个人最快：3 块石头，31.00 秒"), "saved factory best");
                    check(heard("《鱼嘴站》· 3 轮"), "saved relay");
                    log("PASS reopened ledger, wishes, skill, trip, memory, factory best and named work");
                    complete(player);
                }
                default -> {
                    if (scenario.equals("shop")) complete(player);
                    else extra(server, player, level);
                }
            }
        } catch (Throwable t) {
            log("FAIL phase " + phase + " " + t.getClass().getName() + ": " + t.getMessage());
            t.printStackTrace();
            finished = true;
        }
    }

    private void extra(MinecraftServer server, ServerPlayer player, ServerLevel level) throws Exception {
        var stages = scenario.equals("full")
                ? java.util.List.of("visit", "guide", "wish", "skills", "challenge", "journey", "relay")
                : scenario.equals("machines") ? java.util.List.of("mekskill", "power")
                : scenario.equals("shoreatm") ? java.util.List.of("starsgraduate", "shoreatm")
                : java.util.List.of(scenario);
        if (stageIndex == stages.size()) {
            if (scenario.equals("full")) {
                phase = 11;
                reenter = true;
                return;
            }
            complete(player);
            return;
        }
        String current = stages.get(stageIndex);
        // Isolate each exercise spatially; all run against the same real save.
        var site = origin.offset(32 * stageIndex, 0, 0);
        if (stage == null) {
            var name = switch (current) {
                case "reuse" -> "ReuseStage";
                case "visit", "descent", "divert" -> "VisitStage";
                case "wish" -> "WishStage";
                case "wishes" -> "OtherWishesStage";
                case "survival" -> "SurvivalStage";
                case "base" -> "BaseStage";
                case "shift" -> "ShiftStage";
                case "kiln" -> "KilnStoryStage";
                case "outpost" -> "OutpostStage";
                case "desk", "deskcompact" -> "DeskStage";
                case "night" -> "NightStage";
                case "journalbook", "booknight" -> "JournalBookStage";
                case "journalfirst" -> "JournalFirstStage";
                case "journalvillage" -> "JournalVillageStage";
                case "journalsettings", "journalcompact" -> "JournalSettingsStage";
                case "journalswitch" -> "JournalSwitchStage";
                case "journalconsent" -> "JournalConsentStage";
                case "journalaccess" -> "JournalAccessStage";
                case "journalupgrade" -> "JournalUpgradeStage";
                case "starsupgrade" -> "StarUpgradeStage";
                case "shore", "shoreold", "shoreatm" -> "ShoreStage";
                case "starsforget" -> "StarForgetStage";
                case "journalpicker", "journalpocket" -> "JournalPickerStage";
                case "journalguard" -> "JournalGuardStage";
                case "starsatm" -> "StarAtmStage";
                case "starsworld" -> "StarWorldStage";
                case "starslens", "starslensworld" -> "StarLensStage";
                case "starsworldshore" -> "StarShoreWorldStage";
                case "starsfield" -> "StarFieldStage";
                case "starsteam" -> "StarTeamStage";
                case "starstravel" -> "StarTravelStage";
                case "starsrepeat" -> "StarRepeatStage";
                case "starsguide", "starspages" -> "StarGuideStage";
                case "starsbook", "starspocket" -> "StarBookStage";
                case "starslab" -> "StarLabStage";
                case "starsdream" -> "StarDreamStage";
                case "starsmek" -> "StarMekStage";
                case "starsline" -> "StarLineStage";
                case "starsaltar" -> "StarAltarStage";
                case "starsgraduate" -> "StarGraduateStage";
                case "pantry" -> "PantryStage";
                case "checkup", "checkupae" -> "CheckupStage";
                case "coach", "coachftb" -> "PackCoachStage";
                case "coachmix" -> "CoachSupplyStage";
                case "skillcard" -> "SkillCardStage";
                case "blueprint" -> "BlueprintStage";
                case "crew", "crewmaid" -> "CrewStage";
                case "album" -> "AlbumStage";
                case "story" -> "StoryStage";
                case "reroute" -> "RerouteStage";
                case "souvenir" -> "SouvenirStage";
                case "lookout" -> "LookoutStage";
                case "village", "door" -> "VillageStage";
                case "lanternvillage" -> "LanternVillageStage";
                case "homecoming" -> "HomecomingStage";
                case "takeaway", "unpack" -> "CarryStage";
                case "commission" -> "CommissionStage";
                case "skills" -> "SkillStage";
                case "challenge" -> "FactoryStage";
                case "journey" -> "JourneyStage";
                case "relay" -> "RelayStage";
                case "bridge" -> "BridgeStage";
                case "together" -> "TogetherStage";
                case "guide", "compact" -> "GuideStage";
                case "mekskill" -> "MekSkillStage";
                case "power", "powerhere" -> "PowerStage";
                default -> throw new AssertionError("Unknown QA stage");
            };
            stage = (Stage)Class.forName("ourscraft.trial." + name).getDeclaredConstructor().newInstance();
            stageTime = 0;
            messages.clear();
            suggestions.clear();
            if (stageIndex > 0 && !current.equals("shoreatm")) {
                for (int x = -12; x <= 12; x++) for (int z = -12; z <= 12; z++)
                    level.setBlockAndUpdate(site.offset(x, -1, z), Blocks.SMOOTH_STONE.defaultBlockState());
                player.teleportTo(site.getX() + .5, site.getY(), site.getZ() + .5);
            }
            if (current.equals("power") || current.equals("powerhere")
                    || current.equals("bridge") || current.equals("together") || current.equals("starsworld")
                    || current.equals("starsfield") || current.equals("starsworldshore") || current.startsWith("starslens"))
                companion = CompanionSetup.prepare(player, site, current.equals("power"));
            log("starting " + current + " at " + site.toShortString());
            until = server.getTickCount() + 25;
            return;
        }
        if (companion != null) {
            CompanionSetup.connect(player, companion);
            companion = null;
        }
        if (stage.tick(player, site, buyer(level), stageTime++)) {
            log("PASS " + current + " after " + stageTime + " ticks");
            stage = null;
            stageIndex++;
            until = server.getTickCount() + 35;
        }
        if (stage instanceof BaseStage base && base.reload()) reenter = true;
        if (stage instanceof ShiftStage shift && shift.reload()) reenter = true;
        if (stage instanceof KilnStoryStage kiln && kiln.reload()) reenter = true;
        if (stage instanceof OutpostStage outpost && outpost.reload()) reenter = true;
        if (stage instanceof NightStage night && night.reload()) reenter = true;
        if (stage instanceof JournalSettingsStage settings && settings.reload()) reenter = true;
        if (stage instanceof StarLabStage lab && lab.reload()) reenter = true;
        if (stage instanceof StarDreamStage dream && dream.reload()) reenter = true;
        if (stage instanceof StarFieldStage field && field.reload()) reenter = true;
        if (stage instanceof StarUpgradeStage upgrade && upgrade.reload()) reenter = true;
        if (stage instanceof StarLensStage lens && lens.reload()) reenter = true;
        if (stage instanceof ShoreStage shore && shore.reload()) reenter = true;
        if (stage instanceof StarForgetStage forget && forget.reload()) reenter = true;
        check(stageTime < (current.equals("homecoming") || journal() ? 4000 : 2800), "stage timed out " + current);

    }

    private void complete(ServerPlayer player) throws Exception {
        if (!journal()) command(player, "shop close");
        log("PASS trial complete");
        finished = true;
    }

    private Villager buyer(ServerLevel level) {
        return merchantId == null ? null : (Villager)level.getEntity(merchantId);
    }

    static MerchantMenu open(ServerPlayer player, Villager villager) {
        villager.setTradingPlayer(player);
        villager.openTradingScreen(player, villager.getDisplayName(), 2);
        check(player.containerMenu instanceof MerchantMenu, "real merchant menu opened");
        return (MerchantMenu)player.containerMenu;
    }

    static void verifyLedger(MinecraftServer server, ServerPlayer player) throws Exception {
        server.saveEverything(false, true, true);
        var ledger = server.getWorldPath(LevelResource.ROOT).resolve("data/craftai_shop_"
                + player.getUUID() + ".dat");
        var saved = NbtIo.readCompressed(ledger, NbtAccounter.unlimitedHeap()).getCompound("data");
        var first = saved.getCompound("opening");
        check(first.getLong("day") == 1 && first.getString("profession").equals("minecraft:toolsmith")
                && first.getString("product").equals("minecraft:iron_ingot")
                && first.getInt("cost") == 4 && first.getInt("payout") == 1, "first receipt stored");
        var data = saved.getCompound("products").getCompound("minecraft:iron_ingot");
        check(data.getLong("sales")==1 && data.getLong("earned")==1 && data.getInt("cost")==4, "saved ledger exactly one sale 4 → 1");
        log("disk sales=" + data.getLong("sales") + " earned=" + data.getLong("earned") + " price=" + data.getInt("cost"));
    }

    static void aim(ServerPlayer player, BlockPos target) {
        player.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(target));
    }

    // A backdrop for the field guide screenshots. The work area in front stays free for each test.
    static void workshop(ServerLevel level, BlockPos base, Direction front) {
        for (int i = -5; i <= 5; i++) {
            var column = base.relative(front.getClockWise(), i);
            for (int h = 0; h <= 4; h++) {
                var block = h == 4 ? Blocks.DARK_OAK_PLANKS : Math.abs(i) % 3 == 2 ? Blocks.SPRUCE_LOG
                        : (h == 1 || h == 2) && Math.abs(i) > 2 ? Blocks.GLASS
                        : h == 0 ? Blocks.STONE_BRICKS : Blocks.SPRUCE_PLANKS;
                level.setBlockAndUpdate(column.above(h), block.defaultBlockState());
            }
            if (Math.abs(i) == 2) {
                level.setBlockAndUpdate(column.relative(front), Blocks.STRIPPED_SPRUCE_LOG.defaultBlockState());
                level.setBlockAndUpdate(column.relative(front).above(), Blocks.LANTERN.defaultBlockState());
            }
        }
    }

    private void advance(MinecraftServer server, int delay) {
        phase++;
        until = server.getTickCount() + delay;
    }

    static int attempt(ServerPlayer player, String sub) throws Exception {
        var source = player.createCommandSourceStack();
        return source.getServer().getCommands().getDispatcher().execute("craftai " + sub, source);
    }

    static void command(ServerPlayer player, String sub) throws Exception {
        var result = attempt(player, sub);
        check(result > 0, "command failed: " + sub);
        log("ok " + sub);
    }

    static void check(boolean valid, String description) {
        if (!valid) throw new AssertionError(description);
    }
}
