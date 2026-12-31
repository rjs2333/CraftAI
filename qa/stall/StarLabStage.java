package ourscraft.trial;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Predicate;
import longlong.worksite.StarJournal;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.SmokerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.inventory.SmokerMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.crafting.SmokingRecipe;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.SmokerBlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import static ourscraft.trial.Trial.*;

/** Seven paid starts, three credited batches, one persisted lesson. The journal is driven only by clicks. */
final class StarLabStage implements Stage {
    private static final String STAR = "ourscraft.star.";
    private static final String MACHINE = "minecraft:smoker";
    private enum Batch { INSERT, STOP, REPLACE, RECIPE, FIRST, TURNED, REUSE }
    private record Step(String name, Predicate<ServerPlayer> server, Predicate<Minecraft> client) {}
    private final ArrayDeque<Step> steps = new ArrayDeque<>();
    private CompletableFuture<Boolean> pending;
    private int since, next;
    private UUID owner;
    private MinecraftServer previousServer;
    private boolean reopen;
    private BlockPos first;
    private String recipe;
    private int duration, remaining = Batch.values().length;
    private Object earned;
    private SmokerBlockEntity smoker;
    private boolean tracking;
    private int previousProgress;
    private List<RecipeHolder<?>> savedRecipes;

    boolean reload() {
        boolean request = reopen;
        reopen = false;
        return request;
    }

    @Override public boolean tick(ServerPlayer p, BlockPos origin, Villager customer, int tick) {
        try {
            return drive(p, origin, customer, tick);
        } catch (RuntimeException | AssertionError failure) {
            if (savedRecipes != null) restoreRecipe(p);
            throw failure;
        }
    }

    private boolean drive(ServerPlayer p, BlockPos origin, Villager customer, int tick) {
        var server = p.serverLevel().getServer();
        if (tick == 0) {
            check(customer == null && p.getInventory().getItem(9).isEmpty() && p.getInventory().getItem(10).isEmpty(),
                    "starslab needs free supply slots");
            owner = p.getUUID();
            plan(origin);
        }
        check(owner.equals(p.getUUID()) && server.isSingleplayerOwner(p.getGameProfile()) && !server.isPublished()
                && !p.hasPermissions(2) && p.gameMode.getGameModeForPlayer() == GameType.SURVIVAL, "private survival owner");
        if (tracking) follow(p);
        Step step = steps.getFirst();
        check(tick - since < 360, "starslab stalled at " + step.name());
        if (pending != null) {
            if (!pending.isDone()) return false;
            boolean done = pending.join();
            pending = null;
            if (done) return advance(tick);
        }
        if (step.server() != null) return step.server().test(p) && advance(tick);
        if (tick < next) return false;
        var mc = Minecraft.getInstance();
        pending = mc.submit(() -> {
            check(mc.getSingleplayerServer() == server && mc.player != null && mc.player.getUUID().equals(owner),
                    "starslab session changed");
            return mc.getOverlay() == null && step.client().test(mc);
        });
        next = tick + 5;
        return false;
    }

    private boolean advance(int tick) {
        log("starslab @" + tick + ": " + steps.removeFirst().name());
        since = tick;
        return steps.isEmpty();
    }

    private void server(String name, Consumer<ServerPlayer> action) {
        steps.add(new Step(name, p -> { action.accept(p); return true; }, null));
    }

    private void client(String name, Predicate<Minecraft> action) {
        steps.add(new Step(name, null, action));
    }

    private void plan(BlockPos origin) {
        first = origin.north(6);
        var second = origin.east(6);
        var third = origin.south(6);
        server("supply seven raw beef and seven coal", p -> {
            taggedRecipe(p, beef(p));
            var live = beef(p);
            recipe = live.id().toString();
            duration = live.value().getCookingTime();
            check(ItemStack.matches(live.value().assemble(raw(), p.registryAccess()), Items.COOKED_BEEF.getDefaultInstance()),
                    "live smoker recipe must produce one steak");
            check(lesson(p) == null, "new save already has a lesson");
            p.getInventory().setItem(9, new ItemStack(Items.BEEF, remaining));
            p.getInventory().setItem(10, new ItemStack(Items.COAL, remaining));
            p.inventoryMenu.broadcastChanges();
            log("starslab " + recipe + ", " + duration + " ticks");
        });
        batch(Batch.INSERT, origin.west(6).north(5), Direction.EAST, 0);
        batch(Batch.STOP, origin.west(6).north(2), Direction.EAST, 0);
        batch(Batch.REPLACE, origin.west(6).south(1), Direction.EAST, 0);
        batch(Batch.RECIPE, origin.west(6).south(4), Direction.EAST, 0);
        batch(Batch.FIRST, first, Direction.SOUTH, 1);
        batch(Batch.TURNED, second, Direction.WEST, 2);
        server("reopen after two independent batches", p -> {
            previousServer = p.serverLevel().getServer();
            reopen = true;
        });
        server("same owner, fresh server, persisted lesson and both original steaks", p -> {
            check(p.serverLevel().getServer() != previousServer, "wire StarLabStage.reload() in Trial.extra");
            previousServer = null;
            taggedRecipe(p, beef(p));
            var loaded = lesson(p);
            check(earned != loaded && earned.equals(loaded), "lesson did not round-trip");
            earned = loaded;
            verifyProduct(p, first, Direction.SOUTH, 1);
            verifyProduct(p, second, Direction.WEST, 1);
            inventory(p);
        });
        batch(Batch.REUSE, third, Direction.NORTH, 3);
        server("seven paid starts, three credited; all three steaks in their own smokers", p -> {
            check(remaining == 0, "unused trial materials");
            inventory(p);
            verifyProduct(p, first, Direction.SOUTH, 1);
            verifyProduct(p, second, Direction.WEST, 1);
            verifyProduct(p, third, Direction.NORTH, 1);
            check(earned.equals(lesson(p)), "unexpected extra credit");
        });
    }

    private void batch(Batch which, BlockPos pos, Direction front, int credit) {
        server(which + " " + pos.toShortString() + " facing " + front, p -> {
            if (credit > 0) workshop(p.serverLevel(), pos.relative(front.getOpposite()), front);
            smoker = place(p, pos, front);
            var feet = pos.relative(front, 3);
            p.teleportTo(feet.getX() + .5, feet.getY(), feet.getZ() + .5);
            aim(p, pos);
            untouched(p);
            if (which == Batch.REUSE) verifyGuide(p, false);
        });
        if (which == Batch.INSERT) menu(pos, front, false, null);
        open(pos, front);
        if (which == Batch.REUSE) {
            notes(2, "starslab-reloaded");
            press("do.practice");
        } else press("tab.work");
        if (which == Batch.INSERT) {
            press("do.watch");
            state("empty", true);
            press("do.stop");
            state("stopped", false);
            server("native menu and watching an empty smoker give no credit", this::untouched);
        }
        press("try");
        client("check live formula, one fuel and reuse=" + (credit > 1), mc -> {
            var row = selected(mc);
            if (row == null || !row.id().startsWith("cook:" + pos.asLong() + "/" + MACHINE + "/")) return false;
            check(line(row, "formula") != null && line(row, "cost_fuel") != null
                    && (line(row, "reuse") != null) == (credit > 1), "wrong preview for " + which);
            if (which == Batch.FIRST || which == Batch.REUSE) photo(which == Batch.FIRST ? "starslab-plan" : "starslab-reuse");
            return true;
        });
        if (which == Batch.INSERT) {
            press("do.run");
            press("back");
            server("cancelled preview costs nothing", this::untouched);
            press("do.run");
            client("confirm preview before the fuel slot changes", mc -> DeskDriver.control(mc.screen, STAR + "back") != null);
            server("empty bucket fits the cold smoker", p -> {
                untouched(p);
                check(HopperBlockEntity.addItem(null, smoker, new ItemStack(Items.BUCKET), Direction.NORTH).isEmpty(),
                        "native bucket insertion");
            });
            press("do.run");
            client("cold bucket asks for fuel instead of charging", mc -> {
                var row = selected(mc);
                return row != null && line(row, "kiln.short") != null && !ready(mc).busy()
                        && DeskDriver.control(mc.screen, STAR + "do.run") == null;
            });
            server("no input lost; take the same bucket back", p -> {
                check(smoker.removeItem(1, 1).is(Items.BUCKET), "fuel slot changed");
                untouched(p);
            });
            client("fresh preview offers one top-up again", mc -> {
                var row = selected(mc);
                return row != null && line(row, "cost_fuel") != null;
            });
        }
        press("do.run");
        client("preview before payment", mc -> DeskDriver.control(mc.screen, STAR + "back") != null);
        server("no debit or credit before confirmation", p -> {
            untouched(p);
            tracking = true;
            previousProgress = 0;
        });
        press("do.run");
        state("running", true);
        server(which + " one raw beef and one coal debited; native fire, no finished recipe", p -> {
            remaining--;
            inventory(p);
            var tag = smoker.saveWithoutMetadata(p.registryAccess());
            check(tracking && tag.getInt("BurnTime") > 0 && tag.getInt("CookTime") > 0
                    && tag.getInt("CookTimeTotal") == duration && smoker.getItem(1).isEmpty()
                    && smoker.getItem(2).isEmpty() && ItemStack.matches(smoker.getItem(0), Items.BEEF.getDefaultInstance()),
                    "expected one hot, unfinished batch: " + tag);
        });
        switch (which) {
            case INSERT -> server("external steak inserted before native completion", p -> {
                smoker.setItem(2, Items.COOKED_BEEF.getDefaultInstance());
                smoker.setChanged();
            });
            case STOP -> press("do.stop");
            case REPLACE -> server("replace live smoker in place, same facing", p -> replace(p, pos, front));
            case RECIPE -> {
                server("change live smoking recipe under the same id", this::changeRecipe);
                server("restore after one server tick", this::restoreRecipe);
            }
            case FIRST -> capture("starslab-running");
            case TURNED, REUSE -> {}
        }
        if (credit == 0) state(which == Batch.STOP ? "stopped" : "changed", false);
        steps.add(new Step("native completion " + which, p -> !tracking, null));
        state(credit == 0 ? (which == Batch.STOP ? "stopped" : "changed") : "done", false);
        server("verify physical output and score " + credit, p -> {
            inventory(p);
            verifyProduct(p, pos, front, which == Batch.INSERT ? 2 : 1);
            verifyScore(p, credit);
        });
        if (credit > 0) notes(credit, "starslab-lesson-" + credit);
        if (which == Batch.TURNED) checkLiveRevision();
        close("StarScreen");
        close("CampScreen");
        if (which == Batch.TURNED) capture("starslab-turned");
        if (credit > 0) menu(pos, front, true, "starslab-steak-" + credit);
    }

    private static SingleRecipeInput raw() { return new SingleRecipeInput(Items.BEEF.getDefaultInstance()); }

    private static RecipeHolder<SmokingRecipe> beef(ServerPlayer p) {
        var level = p.serverLevel();
        return level.getRecipeManager().getRecipeFor(RecipeType.SMOKING, raw(), level).orElseThrow();
    }

    private static SmokerBlockEntity place(ServerPlayer p, BlockPos pos, Direction front) {
        var level = p.serverLevel();
        check(level.isEmptyBlock(pos) && level.setBlockAndUpdate(pos,
                Blocks.SMOKER.defaultBlockState().setValue(AbstractFurnaceBlock.FACING, front)), "empty trial station");
        return (SmokerBlockEntity) level.getBlockEntity(pos);
    }

    private void replace(ServerPlayer p, BlockPos pos, Direction front) {
        var old = smoker;
        var input = old.removeItem(0, 1);
        check(p.serverLevel().removeBlock(pos, false) && old.isRemoved(), "old block entity removed");
        smoker = place(p, pos, front);
        // Reuse the actual raw beef; the old smoker already burned its coal.
        check(smoker != old && input.is(Items.BEEF)
                && HopperBlockEntity.addItem(null, smoker, input, Direction.UP).isEmpty()
                && HopperBlockEntity.addItem(null, smoker, Items.COAL.getDefaultInstance(), Direction.NORTH).isEmpty(),
                "replacement accepts the old input and one fixture coal");
    }

    // Exercise the same read-only projection as studio.guide with the fixture player as the inventory source.
    static com.google.gson.JsonObject guide(ServerPlayer p, BlockPos pos, String output) {
        try {
            var method = Class.forName("longlong.worksite.StarGuide").getDeclaredMethod("read", ServerPlayer.class,
                    net.minecraft.world.entity.player.Player.class, BlockPos.class, String.class);
            method.setAccessible(true);
            String json = (String) method.invoke(null, p, p, pos, output);
            log("guide " + output + " " + json);
            return com.google.gson.JsonParser.parseString(json).getAsJsonObject();
        } catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
    }

    private void verifyGuide(ServerPlayer p, boolean changed) {
        var guide = guide(p, smoker.getBlockPos(), "minecraft:cooked_beef");
        var recipeNow = guide.getAsJsonArray("recipes").get(0).getAsJsonObject();
        check(recipeNow.get("id").getAsString().equals(recipe)
                && recipeNow.get("ticks").getAsInt() == duration + (changed ? 7 : 0), "guide needs live timing");
        var batches = guide.getAsJsonArray("observed");
        var stale = guide.getAsJsonArray("stale");
        if (changed) check(batches.size() == 0 && stale.get(0).getAsString().equals(recipe), "guide reused stale result");
        else check(stale.size() == 0 && batches.get(0).getAsJsonObject().get("batches").getAsInt() == 2,
                "guide lost two verified batches");
    }

    private void changeRecipe(ServerPlayer p) {
        var manager = p.serverLevel().getRecipeManager();
        var before = beef(p);
        var r = before.value();
        var changed = new RecipeHolder<>(before.id(), new SmokingRecipe(r.getGroup(), r.category(),
                r.getIngredients().getFirst(), Items.COOKED_BEEF.getDefaultInstance(), r.getExperience(), duration + 7));
        savedRecipes = List.copyOf(manager.getRecipes());
        var altered = new ArrayList<>(savedRecipes);
        altered.set(altered.indexOf(before), changed);
        // Use the isolated server's real recipe manager, not a file or a simulated lab response.
        manager.replaceRecipes(altered);
        var active = beef(p);
        check(active.id().equals(before.id()) && active.value().getCookingTime() == duration + 7,
                "changed smoking recipe selected");
    }

    private void restoreRecipe(ServerPlayer p) {
        p.serverLevel().getRecipeManager().replaceRecipes(savedRecipes);
        savedRecipes = null;
        var active = beef(p);
        check(active.id().toString().equals(recipe) && active.value().getCookingTime() == duration
                && java.util.Objects.equals(earned, lesson(p)),
                "original recipe restored without changing the earned lesson");
    }

    private static final TagKey<Item> STEAK = TagKey.create(Registries.ITEM, ResourceLocation.parse("ourstrial:steak"));

    // As in a datapack reload, rebuild the ingredient so it cannot reuse cached tag members.
    private static RecipeHolder<SmokingRecipe> taggedRecipe(ServerPlayer p, RecipeHolder<SmokingRecipe> before) {
        var recipe = before.value();
        var tagged = new RecipeHolder<>(before.id(), new SmokingRecipe(recipe.getGroup(), recipe.category(),
                Ingredient.of(STEAK), Items.COOKED_BEEF.getDefaultInstance(), recipe.getExperience(), recipe.getCookingTime()));
        var manager = p.serverLevel().getRecipeManager();
        var all = new ArrayList<>(manager.getRecipes());
        all.set(all.indexOf(before), tagged);
        manager.replaceRecipes(all);
        return tagged;
    }

    private void checkTagMembers(ServerPlayer p) {
        var items = BuiltInRegistries.ITEM;
        var tags = new java.util.HashMap<TagKey<Item>, List<Holder<Item>>>();
        items.getTags().forEach(pair -> tags.put(pair.getFirst(), pair.getSecond().stream().toList()));
        var original = tags.get(STEAK);
        var live = beef(p);
        check(original != null && original.size() == 1 && live.value().matches(raw(), p.serverLevel()), "initial beef tag");
        try {
            for (boolean keep : List.of(true, false)) {
                var carrot = items.wrapAsHolder(Items.CARROT);
                tags.put(STEAK, keep ? List.of(carrot, items.wrapAsHolder(Items.BEEF)) : List.of(carrot));
                items.bindTags(tags);
                live = taggedRecipe(p, live);
                check(live.value().matches(raw(), p.serverLevel()) == keep
                        && live.value().matches(new SingleRecipeInput(Items.CARROT.getDefaultInstance()), p.serverLevel()),
                        "tag membership did not change");
                var page = guide(p, smoker.getBlockPos(), "minecraft:cooked_beef");
                var observed = page.getAsJsonArray("observed");
                var stale = page.getAsJsonArray("stale");
                check(keep ? observed.size() == 1 && stale.size() == 0
                                && observed.get(0).getAsJsonObject().get("batches").getAsInt() == 2
                            : observed.size() == 0 && stale.size() == 1 && stale.get(0).getAsString().equals(recipe),
                        "wrong tag-only reuse: beef still allowed=" + keep);
                log("PASS starslab same recipe and tag, carrot accepted, beef still allowed=" + keep);
            }
        } finally {
            tags.put(STEAK, original);
            items.bindTags(tags);
            taggedRecipe(p, live);
        }
        verifyGuide(p, false);
    }

    private void checkLiveRevision() {
        server("keep the same recipe ID and tag name, change members only", this::checkTagMembers);
        server("revise the recipe with the earned lesson still open", p -> { changeRecipe(p); verifyGuide(p, true); });
        client("passive refresh retires the previous result", mc -> {
            var row = selected(mc);
            if (row == null || line(row, "new_recipe") == null) return false;
            check(line(row, "rotated") == null && line(row, "observed") == null, "old grade still shown");
            photo("starslab-new-recipe");
            return true;
        });
        server("restore the exact recipe while the same page remains open", p -> { restoreRecipe(p); verifyGuide(p, false); });
        client("passive refresh restores the two-batch result", mc -> {
            var row = selected(mc);
            if (row == null || line(row, "rotated") == null) return false;
            check(line(row, "new_recipe") == null && String.valueOf(line(row, "rotated").getArgs()[0]).equals("2"),
                    "restored grade");
            return true;
        });
    }

    private void inventory(ServerPlayer p) {
        var inv = p.getInventory();
        check(inv.countItem(Items.BEEF) == remaining && inv.countItem(Items.COAL) == remaining
                && inv.countItem(Items.COOKED_BEEF) == 0, "expected beef=coal=" + remaining + " and no steak in bag");
    }

    private void untouched(ServerPlayer p) {
        inventory(p);
        var tag = smoker.saveWithoutMetadata(p.registryAccess());
        check(smoker.isEmpty() && tag.getInt("BurnTime") == 0 && tag.getCompound("RecipesUsed").isEmpty()
                && java.util.Objects.equals(earned, lesson(p)), "empty cold smoker and unchanged notebook");
    }

    /** Sample every server tick, including ticks while a client click or a passive refresh is pending. */
    private void follow(ServerPlayer p) {
        var tag = smoker.saveWithoutMetadata(p.registryAccess());
        int uses = tag.getCompound("RecipesUsed").getInt(recipe);
        if (uses == 0) {
            check(java.util.Objects.equals(earned, lesson(p)), "lesson before a native recipe use");
            previousProgress = tag.getInt("CookTime");
            return;
        }
        check(uses == 1 && previousProgress == duration - 1 && tag.getInt("CookTime") == 0
                && smoker.getItem(0).isEmpty() && smoker.getItem(2).is(Items.COOKED_BEEF),
                "expected native completion from the last cooking tick: " + tag);
        tracking = false;
        log("starslab " + smoker.getBlockPos().toShortString() + ": " + previousProgress + " -> 0, " + recipe
                + " 0 -> 1, output=" + smoker.getItem(2).getCount());
    }

    private void verifyProduct(ServerPlayer p, BlockPos pos, Direction front, int count) {
        var tile = (SmokerBlockEntity) p.serverLevel().getBlockEntity(pos);
        check(tile != null && tile.getBlockState().getValue(AbstractFurnaceBlock.FACING) == front
                && tile.getItem(0).isEmpty() && tile.getItem(1).isEmpty()
                && ItemStack.matches(tile.getItem(2), new ItemStack(Items.COOKED_BEEF, count))
                && tile.saveWithoutMetadata(p.registryAccess()).getCompound("RecipesUsed").getInt(recipe) == 1,
                "wrong physical result at " + pos.toShortString() + " facing " + front);
    }

    private static Object field(Object object, String key) {
        try {
            var f = object.getClass().getDeclaredField(key);
            f.setAccessible(true);
            return f.get(object);
        } catch (ReflectiveOperationException error) { throw new AssertionError(key, error); }
    }

    private Object lesson(ServerPlayer p) {
        try {
            var get = Class.forName("longlong.worksite.StarBook").getDeclaredMethod("get", ServerPlayer.class, boolean.class);
            get.setAccessible(true);
            var book = get.invoke(null, p, false);
            if (book == null) return null;
            var rows = (Map<?, ?>) field(field(book, "data"), "lessons");
            if (rows.isEmpty()) return null;
            String key = MACHINE + "|" + recipe;
            check(rows.size() == 1 && rows.containsKey(key), "unexpected machine lesson: " + rows.keySet());
            return rows.get(key);
        } catch (ReflectiveOperationException error) { throw new AssertionError("read StarBook", error); }
    }

    private void verifyScore(ServerPlayer p, int count) {
        var actual = lesson(p);
        if (count == 0) {
            check(actual == null, "interrupted batch credited: " + actual);
            return;
        }
        check(actual != null && field(actual, "batches").equals(count) && field(actual, "rotated").equals(count >= 2)
                && field(actual, "actor").equals("journal") && field(actual, "block").equals(MACHINE)
                && field(actual, "recipe").equals(recipe) && field(actual, "input").equals("minecraft:beef")
                && field(actual, "output").equals("minecraft:cooked_beef") && field(actual, "yield").equals(1)
                && field(actual, "ticks").equals(duration) && field(actual, "front").equals("south")
                && field(field(actual, "first"), "pos").equals(first.asLong())
                && field(field(actual, "first"), "world").equals(p.level().dimension().location().toString())
                && (earned == null || field(actual, "signature").equals(field(earned, "signature"))),
                "wrong lesson for " + count + " actual batches: " + actual);
        earned = actual;
        log("starslab journal " + recipe + " batches=" + count + " rotated=" + field(actual, "rotated"));
    }

    private void aimKey(BlockPos pos, Direction front, boolean journal) {
        client(journal ? "J" : "use smoker", mc -> {
            if (mc.screen != null || !mc.isWindowActive() || !(mc.hitResult instanceof BlockHitResult hit)
                    || hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(pos)
                    || hit.getDirection() != front) return false;
            KeyMapping.click(journal ? InputConstants.Type.KEYSYM.getOrCreate(InputConstants.KEY_J)
                    : mc.options.keyUse.getDefaultKey());
            return true;
        });
    }

    private void menu(BlockPos pos, Direction front, boolean cooked, String picture) {
        aimKey(pos, front, false);
        client("native smoker menu", mc -> {
            if (!(mc.screen instanceof SmokerScreen screen)) return false;
            var menu = screen.getMenu();
            return !menu.getSlot(0).hasItem() && !menu.getSlot(1).hasItem()
                    && ItemStack.matches(menu.getSlot(2).getItem(), cooked ? Items.COOKED_BEEF.getDefaultInstance() : ItemStack.EMPTY);
        });
        server("real server menu over the same smoker", p -> {
            check(p.containerMenu instanceof SmokerMenu menu && menu.getSlot(2).container == smoker
                    && menu.getSlot(2).hasItem() == cooked, "wrong native smoker menu");
            if (!cooked) untouched(p);
        });
        if (picture != null) capture(picture);
        client("close native menu", mc -> mc.screen.keyPressed(InputConstants.KEY_ESCAPE, 0, 0));
        steps.add(new Step("inventory menu restored", p -> p.containerMenu == p.inventoryMenu, null));
    }

    private void open(BlockPos pos, Direction front) {
        aimKey(pos, front, true);
        client("desk to stars", mc -> {
            if (!DeskDriver.deskReady(mc.screen)) return false;
            DeskDriver.press(mc.screen, STAR + "short");
            return true;
        });
    }

    private static StarJournal.View ready(Minecraft mc) {
        var screen = mc.screen;
        DeskDriver.expect(screen, "StarScreen");
        if (field(screen, "update") != null && !Boolean.TRUE.equals(field(screen, "passive"))) return null;
        return (StarJournal.View) field(screen, "view");
    }

    private static StarJournal.Row selected(Minecraft mc) {
        var view = ready(mc);
        if (view == null) return null;
        Object id = field(mc.screen, "selected");
        return view.rows().stream().filter(row -> row.id().equals(id)).findFirst().orElse(null);
    }

    private static TranslatableContents line(StarJournal.Row row, String key) {
        for (var value : row.lines())
            if (value.getContents() instanceof TranslatableContents text && text.getKey().equals(STAR + key)) return text;
        return null;
    }

    private void press(String key) {
        client(key, mc -> {
            if (ready(mc) == null || DeskDriver.control(mc.screen, STAR + key) == null) return false;
            DeskDriver.press(mc.screen, STAR + key);
            return true;
        });
    }

    private void state(String status, boolean busy) {
        client("live panel: " + status, mc -> {
            var row = selected(mc);
            return row != null && line(row, "lab." + status) != null
                    && (DeskDriver.control(mc.screen, STAR + "do.stop") != null) == busy;
        });
    }

    private void notes(int count, String picture) {
        press("tab.notes");
        press("lesson");
        client("visible lesson x" + count, mc -> {
            var row = selected(mc);
            if (row == null || !row.id().equals("lesson:" + MACHINE + "|" + recipe)) return false;
            var score = line(row, count == 1 ? "observed" : "rotated");
            check(line(row, "learned") != null && score != null && String.valueOf(score.getArgs()[0]).equals(Integer.toString(count))
                    && DeskDriver.control(mc.screen, STAR + "do.practice") != null, "lesson display and practice action");
            photo(picture);
            return true;
        });
    }

    private void capture(String picture) {
        client(picture, mc -> { photo(picture); return true; });
    }

    private void close(String type) {
        client("close " + type, mc -> {
            DeskDriver.expect(mc.screen, type);
            BookControls.click(mc.screen, Component.literal("×"));
            return true;
        });
    }
}
