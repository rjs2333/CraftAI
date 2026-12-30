package ourscraft.trial;

import java.util.List;
import java.util.Set;
import longlong.worksite.StarJournal.Row;
import longlong.worksite.StarJournal.View;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhase;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.fml.ModList;
import static longlong.worksite.StarJournal.text;
import static ourscraft.trial.Trial.check;
import static ourscraft.trial.Trial.log;

/** New peaceful survival world. Only journal clicks select stories; travel and combat go through Minecraft. */
final class StarTravelStage extends StarActions {
    private enum Stop { START, NETHER, END, DRAGON }
    private static final String NETHER = "trip.nether", DRAGON = "cross.dragon";
    private static final Set<String> HOSTILES = Set.of("shop.salvage", "wish.grove", "wish.watch");
    private static final Set<String> INDUSTRY = Set.of("skill.chamber", "skill.foundry", "skill.duet",
            "cross.raw", "cross.osmium", "cross.machine", "cross.steel", "cross.steelhome",
            "cross.materials", "cross.star", "cross.ignite", "cross.loop", "cross.home");
    private EnderDragon dragon;
    private int hits;

    @Override protected void setup(ServerPlayer player, BlockPos site) {
        survival(player);
        check(player.level().dimension() == Level.OVERWORLD && !ModList.get().isLoaded("ftbquests")
                && !ModList.get().isLoaded("mekanism") && kills(player) == 0, "fresh base game fixture");
        journal();
        deck(Stop.START);
        shot("starstravel-start");
        press("do.back_theme");
        press("do.back_theme");
        page("THEMES", v -> v.theme().equals("trip") && !has(v, NETHER));
        server("stock ten obsidian on the open travel page", p -> {
            check(p.getInventory().countItem(Items.OBSIDIAN) == 0 && p.getInventory().add(new ItemStack(Items.OBSIDIAN, 10))
                    && p.getInventory().countItem(Items.OBSIDIAN) == 10, "ten obsidian in the main inventory");
            return true;
        });
        page("THEMES", v -> v.theme().equals("trip") && has(v, NETHER));
        begin(NETHER, "starstravel-obsidian");
        travel(Level.NETHER, new BlockPos(8, 180, 8));
        history(Stop.NETHER);
        shot("starstravel-nether");
        travel(Level.OVERWORLD, site);
        history(Stop.NETHER);
        press("first.nether");
        shot("starstravel-home");
        deck(Stop.NETHER);

        // Far from the central island: this test owns its target and doesn't depend on the arena loading.
        travel(Level.END, new BlockPos(392, 160, 388));
        history(Stop.END);
        deck(Stop.END);
        begin(DRAGON, "starstravel-dragon");
        closeBook();
        server("park a full-health vanilla dragon within sword reach", this::park);
        shot("starstravel-target");
        server("first real hit", p -> {
            if (!swing(p)) return false;
            check(dragon.isAlive() && kills(p) == 0, "a wound is not a kill");
            log("starstravel: first sword hit, dragon health " + dragon.getHealth() + "/" + dragon.getMaxHealth()
                    + ", vanilla kills=0");
            return true;
        });
        journal();
        active(DRAGON);
        history(Stop.END);
        closeBook();
        server("full-strength player attacks until death", p -> {
            if (!swing(p) || !dragon.isDeadOrDying()) return false;
            check(kills(p) == 1, "one vanilla player kill");
            log("starstravel: " + hits + " sword hits, dragon health " + dragon.getHealth() + ", vanilla kills=1");
            return true;
        });
        journal();
        history(Stop.DRAGON);
        press("first.dragon");
        shot("starstravel-victory");
        server("vanilla death animation finished", p -> dragon.isRemoved());
        travel(Level.OVERWORLD, site);
        history(Stop.DRAGON);
        deck(Stop.DRAGON);
        press("card.cross.back.title");
        shot("starstravel-after");
        server("travel and combat receipts", p -> {
            check(kills(p) == 1, "no duplicate dragon kill");
            log("PASS starstravel: peaceful, no industrial shortcuts, Nether and End visits, one personal dragon kill");
            return true;
        });
    }

    private static void survival(ServerPlayer p) {
        check(p.gameMode.getGameModeForPlayer() == GameType.SURVIVAL && p.level().getDifficulty() == Difficulty.PEACEFUL
                && !p.serverLevel().getServer().getWorldData().isAllowCommands() && !p.hasPermissions(2),
                "peaceful survival without cheats");
    }

    private static boolean has(View v, String id) {
        return v.rows().stream().anyMatch(r -> r.id().equals(id));
    }

    private static void checkOffers(View v, Stop stop) {
        for (var r : v.rows()) {
            var id = r.id();
            check(!HOSTILES.contains(id), "hostile mob in peaceful: " + id);
            check(!INDUSTRY.contains(id) && (!id.startsWith("factory.") || id.equals("factory.restock")),
                    "exploration unlocked industry: " + id);
            check(!id.equals(NETHER) && (stop != Stop.START || !id.equals("trip.ember") && !id.equals("wish.glow")),
                    "premature or repeated Nether offer: " + id);
            check(!id.equals(DRAGON) || stop == Stop.END, "wrong dragon offer at " + stop);
            check(!id.equals("cross.back") || stop == Stop.DRAGON, "egg before dragon");
        }
    }

    /** Read all eligible cards, including rows beyond the first screenful, not just a random hand. */
    private void deck(Stop stop) {
        if (stop == Stop.START) page("TONIGHT", v -> {
            checkOffers(v, stop);
            return v.rows().size() == 3;
        });
        press("tab.themes");
        for (var theme : List.of("shop", "wish", "relay", "skill", "hunt", "trip", "factory", "cross")) {
            if (!theme.equals("shop")) press("do.next_theme");
            page("THEMES", v -> {
                if (!v.theme().equals(theme)) return false;
                checkOffers(v, stop);
                switch (theme) {
                    case "shop" -> check(has(v, "shop.counter"), "peaceful shop alternatives");
                    case "wish" -> check(has(v, "wish.picnic") && has(v, "wish.glow") ==
                            (stop == Stop.NETHER || stop == Stop.DRAGON), "peaceful wishes and glowstone return");
                    case "trip" -> check(has(v, "trip.walk") && has(v, "trip.ember") == (stop != Stop.START),
                            "Nether follow-up depends on the visit");
                    case "factory" -> check(has(v, "factory.restock"), "starter supply card");
                    case "cross" -> check(has(v, "cross.wood") && has(v, DRAGON) == (stop == Stop.END)
                            && has(v, "cross.back") == (stop == Stop.DRAGON), "dragon milestone at " + stop);
                }
                log("starstravel " + stop + " " + theme + ": " + v.rows().stream().map(Row::id).toList());
                return true;
            });
        }
    }

    private void begin(String id, String photo) {
        client("select " + id, mc -> {
            if (!ready(mc.screen)) return false;
            var card = BookControls.find(mc.screen, text("card." + id + ".title"));
            if (card == null) {
                BookControls.click(mc.screen, BookControls.button(mc.screen, Component.literal("›")));
                return false;
            }
            BookControls.click(mc.screen, card);
            return true;
        });
        shot(photo);
        press("do.begin");
        press("tab.tonight");
        active(id);
    }

    private void active(String id) {
        page("TONIGHT", v -> v.rows().stream().anyMatch(r -> r.id().equals(id)
                && r.title().equals(text("current", text("card." + id + ".title")))
                && r.actions().stream().anyMatch(a -> a.code().equals("shelve"))));
    }

    private void history(Stop stop) {
        press("tab.history");
        page("HISTORY", v -> {
            boolean defeated = stop == Stop.DRAGON;
            check(has(v, "first:nether") && has(v, "first:end") == (stop != Stop.NETHER)
                    && has(v, "first:dragon") == defeated, "personal firsts at " + stop);
            var acts = v.rows().stream().filter(r -> r.id().startsWith("act:")).toList();
            check(acts.size() == (defeated ? 2 : 1), "exactly one act per accepted goal at " + stop);
            for (int i = 1; i <= acts.size(); i++) {
                var act = acts.get(acts.size() - i);
                check(act.id().equals("act:" + i) && act.title().equals(text("act", i,
                        text("card." + (i == 1 ? NETHER : DRAGON) + ".title"))), "correct act " + i);
            }
            log("starstravel history: " + v.rows().stream().map(Row::id).toList());
            return true;
        });
    }

    private void closeBook() {
        doNext("close journal", mc -> mc.setScreen(null));
    }

    private void travel(ResourceKey<Level> target, BlockPos pos) {
        closeBook();
        server("cross to " + target.location(), p -> {
            var level = p.serverLevel().getServer().getLevel(target);
            check(level != null && level != p.level() && level.isEmptyBlock(pos) && level.isEmptyBlock(pos.above()),
                    "safe landing at " + target.location());
            if (target != Level.OVERWORLD) {
                for (int x = -4; x <= 4; x++) for (int z = -4; z <= 4; z++)
                    level.setBlockAndUpdate(pos.offset(x, -1, z), Blocks.OBSIDIAN.defaultBlockState());
            }
            p.teleportTo(level, pos.getX() + .5, pos.getY(), pos.getZ() + .5, 0, 0);
            check(p.level() == level && p.blockPosition().equals(pos), "server arrival");
            survival(p);
            return true;
        });
        client("client arrival " + target.location(), mc -> mc.screen == null && mc.level != null
                && mc.level.dimension() == target && mc.player != null && mc.player.blockPosition().equals(pos));
        journal();
    }

    private static int kills(ServerPlayer p) {
        return p.getStats().getValue(Stats.ENTITY_KILLED, EntityType.ENDER_DRAGON);
    }

    private boolean park(ServerPlayer p) {
        if (dragon == null) {
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_SWORD));
            dragon = EntityType.ENDER_DRAGON.create(p.serverLevel());
            check(dragon != null && dragon.getHealth() == dragon.getMaxHealth(), "full dragon health");
            dragon.moveTo(p.getX(), p.getY() + 2, p.getZ() + 9, 0, 0);
            check(p.serverLevel().addFreshEntity(dragon), "spawn dragon");
            return false;
        }
        if (dragon.tickCount == 0) return false;
        // Let vanilla place the multipart hitboxes once, then keep the head still.
        dragon.setNoAi(true);
        check(p.canInteractWithEntity(dragon.head, 0), "dragon head in reach");
        return true;
    }

    private boolean swing(ServerPlayer p) {
        if (p.getAttackStrengthScale(0) < 1 || dragon.invulnerableTime > 10) return false;
        check(p.getMainHandItem().is(Items.DIAMOND_SWORD) && p.canInteractWithEntity(dragon.head, 0),
                "equipped and in reach");
        // A quarter-health loss makes the dragon take off. Keep the test target perched for the next hit.
        dragon.getPhaseManager().setPhase(EnderDragonPhase.HOVERING);
        float before = dragon.getHealth();
        p.attack(dragon.head);
        check(dragon.getHealth() < before, "sword hit reduced dragon health");
        hits++;
        return true;
    }
}
