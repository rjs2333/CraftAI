package ourscraft.trial;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import longlong.worksite.JournalAction;
import longlong.worksite.JournalLabels;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import static ourscraft.trial.Trial.*;

/** Optional, default Mekanism 10.7.14.79 or 10.7.19.85. The host owns companion binding and station approval.
 * Redstone is converted by the machine itself. No setters for energy, progress or machine contents. */
final class PowerStage implements Stage {
    private static final long BATCH = 10_000;
    private final boolean here;
    private final String power, energy;
    private Chamber chamber;

    PowerStage() throws IOException {
        here = Files.readString(Path.of("scenario.txt")).trim().equals("powerhere");
        power = here ? "factory power here" : "factory power";
        energy = here ? "factory energy here" : "factory energy";
    }

    private static void noPolicy(ServerPlayer player) {
        var file = player.serverLevel().getServer().getWorldPath(LevelResource.ROOT)
                .resolve("serverconfig/worksite-observer.json");
        check(Files.notExists(file, LinkOption.NOFOLLOW_LINKS), "powerhere needs an ordinary world without a policy");
    }

    @Override public boolean tick(ServerPlayer player, BlockPos origin, Villager customer, int tick) throws Exception {
        var pos = origin.south(3);
        var level = player.serverLevel();
        if (chamber != null) check(level.getBlockEntity(pos) == chamber.tile && !chamber.tile.isRemoved(),
                "power: same approved chamber required");
        switch (tick) {
            case 0 -> {
                if (here) noPolicy(player);
                place(player, pos);
            }
            case 12 -> {
                chamber = new Chamber(player, pos);
                aim(player, pos);
                chamber.diagnose(player, tick, here);
                check(attempt(player, power) == 0, "empty unpowered chamber cannot be a restart");
                check(attempt(player, energy) == 0, "no charge, no energy race");
                chamber.open(player);
                chamber.supply(player, chamber.fuel, Items.REDSTONE, 3);
            }
            case 30 -> {
                check(chamber.stored() == 2 * BATCH && chamber.count(chamber.fuel, Items.REDSTONE) == 1,
                        "two redstone converted into 20000, one remains in reserve");
                chamber.supply(player, chamber.input, Items.IRON_ORE, 3);
                player.closeContainer();
            }
            case 50 -> {
                chamber.bindActiveRecipe(player);
                chamber.verify(3, 0, 20, 19_000);
                aim(player, pos);
                chamber.diagnose(player, tick, here);
                // Legacy chat receives the raw setup suffix; only the journal turns it into a button label.
                String suffix = here ? " here。" : "。";
                check(heard("默认空富集室放 3 份红石粉、3 块铁矿石，不接外电。进度条一动就对准它，开始断电重启挑战" + suffix)
                        && heard("用 1 份红石粉给默认空富集室充电。断开外电，清空所有槽，对准它开始测能耗" + suffix),
                        "empty chamber must fail on setup, not on authorization");
                String other = here ? "factory power" : "factory power here";
                journal(player, power, other);
                check(attempt(player, other) == 0,
                        "running machine: policy and one-round grants are not interchangeable");
                command(player, power);
            }
            case 85 -> {
                check(heard("进度在走！"), "power: confirmed running before disconnect");
                check(here ? heard("普通档需逐局授权") && heard("本局只读这台富集室")
                        : heard("请按原有工位许可开局，无法另给这台机器单局许可。"),
                        "power: wrong authorization route rejected with the appropriate hint");
                chamber.open(player);
                chamber.click(player, chamber.fuel);
                check(chamber.stack(chamber.fuel).isEmpty() && carrying(player, Items.REDSTONE, 1),
                        "removed the actual reserve from the power slot");
                log("power: reserve removed while running; stored=" + chamber.stored() + " progress=" + chamber.progress());
            }
            case 230 -> chamber.verify(2, 2, 0, BATCH);
            case 430 -> {
                chamber.verify(1, 4, 0, 0);
                check(!heard("缺电停机后，供电和进度都恢复了"), "empty buffer is not a restart");
            }
            case 480 -> {
                chamber.verify(1, 4, 0, 0);
                check(heard("储能不足，进度停了") && !heard("缺电停机后，供电和进度都恢复了"),
                        "power: sustained outage acknowledged, no restart yet");
                check(carrying(player, Items.REDSTONE, 1), "same reserved redstone remains on player cursor");
                photo("power-stalled");
                log("power: stored=0, progress=0, one ore waiting, four dust, stalled for 50 ticks");
            }
            case 500 -> {
                chamber.click(player, chamber.fuel);
                check(player.containerMenu.getCarried().isEmpty() && chamber.count(chamber.fuel, Items.REDSTONE) == 1,
                        "returned the same redstone through the power slot");
                player.closeContainer();
            }
            case 540 -> {
                chamber.verify(1, 4, 40, 8_000);
                check(heard("缺电停机后，供电和进度都恢复了") && !heard("新产 2 份铁粉"),
                        "restart acknowledged with no production credit");
                photo("power-restart");
                log("power: resumed at 40/200, stored=8000, still four dust; restart only");
                if (here) command(player, "factory cancel"); // Already complete: must be idle.
            }
            case 565 -> {
                if (!here) break;
                check(heard("现在没有进行中的质检。"), "restart left no active grant");
                chamber.verify(1, 4, 65, 6_750);
                aim(player, pos);
                check(attempt(player, "factory power") == 0, "completion cannot grant another round");
                command(player, power);
                command(player, "factory cancel");
            }
            case 585 -> {
                if (!here) break;
                check(heard("本局已取消"), "manual revocation confirmed");
                aim(player, pos);
                check(attempt(player, "factory power") == 0, "cancel cannot leave an implicit grant");
                command(player, power);
                command(player, "disconnect");
            }
            case 610 -> {
                if (!here) break;
                chamber.verify(1, 4, 110, 4_500);
                check(heard("原目标、距离、许可或配方已变"), "disconnect stopped the active observation");
                aim(player, pos);
                check(attempt(player, power) == 0, "explicit here without a bound companion must fail");
                aim(player, origin.west(2));
                command(player, "connect");
            }
            case 635 -> {
                if (!here) break;
                check(heard("先对准并选定本档同伴，再对准标准富集室。"), "missing binding diagnosed, not busy");
                aim(player, pos);
                check(attempt(player, "factory power") == 0, "reconnecting does not restore a round");
                noPolicy(player);
                log("powerhere: bare command denied after completion, cancel and reconnect; unbound here denied");
                command(player, power);
                chamber.diagnose(player, tick, true); // Even mid-round, no production policy is granted.
            }
            case 636 -> {
                if (!here) break;
                // Block only the owner's view between consecutive five-tick production readings.
                var screen = origin.south().above();
                check(level.isEmptyBlock(screen) && level.setBlockAndUpdate(screen, Blocks.SMOOTH_STONE.defaultBlockState()),
                        "place temporary sight obstruction");
            }
            case 638 -> {
                if (!here) break;
                var screen = origin.south().above();
                check(level.getBlockState(screen).is(Blocks.SMOOTH_STONE) && level.removeBlock(screen, false),
                        "remove only the test obstruction");
                aim(player, pos);
                command(player, power); // Would be busy if the old round survived until the next sample.
                command(player, "factory cancel");
                log("powerhere: two-tick sight loss ended the grant before the next meter reading");
            }
            case 710 -> {
                chamber.verify(0, 6, 0, 0);
                chamber.open(player);
                chamber.supply(player, chamber.fuel, Items.REDSTONE, 1);
                player.closeContainer();
            }
            case 728 -> {
                chamber.verify(0, 6, 0, BATCH);
                aim(player, pos);
                check(attempt(player, energy) == 0, "old dust cannot be a fresh energy baseline");
                chamber.open(player);
                chamber.collect(player, 6);
                player.closeContainer();
            }
            case 740 -> {
                chamber.verify(0, 0, 0, BATCH);
                check(chamber.stack(chamber.fuel).isEmpty(), "source removed, exactly one batch stored");
                aim(player, pos);
                String other = here ? "factory energy" : "factory energy here";
                journal(player, energy, other);
                check(attempt(player, other) == 0,
                        "valid empty baseline: no fallback between policy and here");
                command(player, energy);
            }
            case 765 -> {
                check(heard("保持断开外电，放入 1 块铁矿石"), "energy: empty baseline confirmed");
                chamber.open(player);
                chamber.supply(player, chamber.input, Items.IRON_ORE, 1);
            }
            case 865 -> {
                check(heard("正在逐段核对储能和进度") && !heard("新产 2 份铁粉"), "no mid-batch score");
                photo("power-meter");
                log("power: half batch stored=" + chamber.stored() + " progress=" + chamber.progress());
            }
            case 911 -> player.closeContainer();
            case 998 -> {
                chamber.verify(0, 2, 0, 0);
                check(heard("新产 2 份铁粉，机内储能净降 10000，本档个人最低 10000")
                        && !heard("这一炉的用电或产量没对上"), "energy: real two-dust result and best");
                command(player, "factory status");
                var server = level.getServer();
                server.saveEverything(false, true, true);
                var file = server.getWorldPath(LevelResource.ROOT).resolve("data/craftai_factory_" + player.getUUID() + ".dat");
                var saved = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()).getCompound("data");
                check(saved.getLong("energy") == BATCH, "energy record on disk agrees with observed depletion");
                log("power: 200 native processing ticks, 1 ore -> 2 dust, stored 10000 -> 0, disk energy="
                        + saved.getLong("energy"));
            }
            case 1025 -> {
                check(heard("本档个人最低：2 份铁粉，储能净降 10000"), "energy best in status");
                if (here) {
                    noPolicy(player);
                    check(heard("只看这一台、这一局"), "status offers a new explicit round, never a retained grant");
                }
                photo("power-result");
            }
            case 1045 -> {
                chamber.open(player);
                chamber.collect(player, 2);
                player.closeContainer();
                chamber.verify(0, 0, 0, 0);
                check(chamber.stack(chamber.fuel).isEmpty() && level.removeBlock(pos, false),
                        "remove only the empty test chamber");
                return true;
            }
        }
        // Independently verify every game tick, not only the five-tick samples taken by the challenge.
        if (tick > 765 && tick <= 965) {
            int elapsed = tick - 765;
            if (elapsed < 200) chamber.verify(1, 0, elapsed, BATCH - 50L * elapsed);
            else chamber.verify(0, 2, 0, 0);
        }
        return false;
    }

    // Both journal checks run synchronously before the original commands, at the same native meter reading.
    private void journal(ServerPlayer player, String route, String other) throws Exception {
        var level = player.serverLevel();
        var server = level.getServer();
        var pos = chamber.tile.getBlockPos();
        var pick = player.pick(player.blockInteractionRange(), 1, false);
        if (!(pick instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK
                || !pos.equals(hit.getBlockPos())) throw new AssertionError(route + ": expected the original chamber");
        var target = new JournalAction.Target(hit.getBlockPos().immutable(), hit.getDirection(), player.getDirection(), null);
        var before = chamber.unobserved(player);
        var review = review(player, route, target);
        check(before.equals(chamber.unobserved(player)), route + ": preview changed the chamber");
        JournalAction.cancel(server, review.ticket());
        var stale = JournalAction.confirm(server, player.getUUID(), level.dimension(), review.ticket());
        check(!stale.ok() && stale.lines().contains(JournalAction.text("expired")),
                route + ": cancelled ticket was not expired: " + stale.lines());
        check(before.equals(chamber.unobserved(player)), route + ": cancellation changed the chamber");

        // The same live target is reviewable under the opposite route, but approval cannot bypass its gate.
        var opposite = review(player, other, target);
        check(!review.ticket().equals(opposite.ticket()), other + ": reused the cancelled ticket");
        var denied = JournalAction.confirm(server, player.getUUID(), level.dimension(), opposite.ticket());
        var reason = here ? Component.translatable("craftai.command.factory.here.required", other.substring("factory ".length()))
                : Component.translatable("craftai.command.factory.here.policy");
        // Vanilla wraps sendFailure in a red parent; the reason and its arguments must still match.
        check(!denied.ok() && denied.lines().stream().anyMatch(line -> line.equals(reason) || line.getSiblings().contains(reason)),
                other + ": expected permission refusal, got " + denied.lines());
        check(before.equals(chamber.unobserved(player)), other + ": refusal changed the chamber");
        log("power journal: " + route + " at " + pos.toShortString() + " face=" + target.face()
                + " cancelled, ticket expired; " + other + " refused; no observation, unchanged " + before);
    }

    private JournalAction.Review review(ServerPlayer player, String route, JournalAction.Target target) {
        var level = player.serverLevel();
        var request = new JournalAction.Request(route, target, -1, null);
        var answer = JournalAction.begin(level.getServer(), player.getUUID(), level.dimension(), request);
        if (!(answer instanceof JournalAction.Review review))
            throw new AssertionError(route + ": expected a journal review, got " + answer);
        var block = JournalAction.text("block", chamber.tile.getBlockState().getBlock().getName(),
                chamber.tile.getBlockPos().toShortString(), JournalAction.text("side." + target.face().getName()));
        check(JournalLabels.label(route).equals(Component.translatable("craftai.journal.do." + route.replace(' ', '.'))),
                route + ": wrong journal title");
        check(review.ticket() != null && review.details().contains(block)
                && review.details().contains(JournalAction.text("observe")),
                route + ": missing target or one-round terms: " + review.details());
        return review;
    }

    private static void place(ServerPlayer player, BlockPos pos) {
        var id = ResourceLocation.parse("mekanism:enrichment_chamber");
        var level = player.serverLevel();
        check(player.isCreative() && level.isEmptyBlock(pos) && BuiltInRegistries.BLOCK.containsKey(id),
                "power fixture needs creative, empty site, and Mekanism");
        var block = BuiltInRegistries.BLOCK.get(id);
        player.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atBottomCenterOf(pos));
        var picked = player.pick(5, 1, false);
        check(picked instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                && hit.getBlockPos().equals(pos.below()) && hit.getDirection() == Direction.UP, "aim at empty platform");
        var held = player.getMainHandItem();
        var stack = block.asItem().getDefaultInstance();
        try {
            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
            var result = player.gameMode.useItemOn(player, level, stack, InteractionHand.MAIN_HAND, (BlockHitResult)picked);
            check(result.consumesAction() && level.getBlockState(pos).is(block), "player placed standard chamber");
        } finally {
            player.setItemInHand(InteractionHand.MAIN_HAND, held);
        }
    }

    private static boolean carrying(ServerPlayer player, Item item, int count) {
        var stack = player.containerMenu.getCarried();
        return stack.is(item) && stack.getCount() == count;
    }

    private static final class Chamber {
        final BlockEntity tile;
        final Object input, output, fuel, buffer;
        RecipeHolder<?> holder;
        Item dust;
        final Method getStack, getEnergy, getProgress;
        final Class<?> menuSlot = Class.forName("mekanism.common.inventory.container.slot.InventoryContainerSlot");
        final Method inventorySlot = menuSlot.getMethod("getInventorySlot");

        Chamber(ServerPlayer player, BlockPos pos) throws Exception {
            var level = player.serverLevel();
            tile = level.getBlockEntity(pos);
            check(tile != null && tile.getClass().getName().equals("mekanism.common.tile.machine.TileEntityEnrichmentChamber"),
                    "exact standard chamber");
            check(player.getUUID().equals(Class.forName("mekanism.common.lib.security.ISecurityTile")
                    .getMethod("getOwnerUUID").invoke(tile)), "owner assigned by placement");
            var recipes = level.getRecipeManager();
            var conversion = recipes.byKey(ResourceLocation.parse("mekanism:energy_conversion/redstone")).orElseThrow().value();
            var redstone = new ItemStack(Items.REDSTONE);
            check(Boolean.TRUE.equals(conversion.getClass().getMethod("test", ItemStack.class).invoke(conversion, redstone))
                    && (long)conversion.getClass().getMethod("getOutput", ItemStack.class).invoke(conversion, redstone) == BATCH,
                    "effective redstone conversion must yield 10000 native energy");
            var slots = (List<?>)tile.getClass().getMethod("getInventorySlots", Direction.class).invoke(tile, (Object)null);
            check(slots.size() == 3, "standard chamber has three inventory slots");
            input = find(slots, "InputInventorySlot");
            output = find(slots, "OutputInventorySlot");
            fuel = find(slots, "EnergyInventorySlot");
            getStack = Class.forName("mekanism.api.inventory.IInventorySlot").getMethod("getStack");
            buffer = tile.getClass().getMethod("getEnergyContainer").invoke(tile);
            getEnergy = Class.forName("mekanism.api.energy.IEnergyContainer").getMethod("getEnergy");
            getProgress = tile.getClass().getMethod("getOperatingTicks");
            check((int)tile.getClass().getMethod("getTicksRequired").invoke(tile) == 200
                    && (long)buffer.getClass().getMethod("getEnergyPerTick").invoke(buffer) == 50
                    && (long)buffer.getClass().getMethod("getMaxEnergy").invoke(buffer) == 2 * BATCH,
                    "default chamber needs 200 ticks, 50 per tick, 20000 capacity");
            verify(0, 0, 0, 0);
        }

        // Independent of the challenge's empty-machine lookup: wait for real progress and identify
        // the selected recipe by object identity, not by namespace or recipe manager iteration order.
        @SuppressWarnings("unchecked")
        void bindActiveRecipe(ServerPlayer player) throws Exception {
            var level = player.serverLevel();
            var manager = level.getRecipeManager();
            var recipe = (Recipe<?>) tile.getClass().getMethod("getRecipe", int.class).invoke(tile, 0);
            check(recipe != null && recipe.getClass().getName().equals("mekanism.api.recipes.basic.BasicEnrichingRecipe")
                    && ResourceLocation.parse("mekanism:enriching").equals(BuiltInRegistries.RECIPE_TYPE.getKey(recipe.getType())),
                    "native chamber must select a basic enriching recipe");
            var ore = new ItemStack(Items.IRON_ORE);
            var type = (RecipeType<Recipe<SingleRecipeInput>>) recipe.getType();
            holder = manager.getRecipesFor(type, new SingleRecipeInput(ore), level).stream()
                    .filter(h -> h.value() == recipe).findFirst().orElseThrow(
                            () -> new AssertionError("selected recipe is not a live one-ore match"));
            var produced = (ItemStack)recipe.getClass().getMethod("getOutput", ItemStack.class).invoke(recipe, ore);
            dust = produced.getItem();
            var item = BuiltInRegistries.ITEM.getKey(dust).toString();
            check(manager.byKey(holder.id()).orElse(null) == holder
                    && Boolean.TRUE.equals(recipe.getClass().getMethod("test", ItemStack.class).invoke(recipe, ore))
                    && produced.getCount() == 2 && produced.is(TagKey.create(Registries.ITEM, ResourceLocation.parse("c:dusts/iron")))
                    && ItemStack.isSameItemSameComponents(produced, dust.getDefaultInstance())
                    && (item.equals("mekanism:dust_iron") || item.equals("alltheores:iron_dust")),
                    "one iron ore must yield two plain iron dust, actual=" + holder.id() + " -> " + item);
            log("power selected " + holder.id() + ": 1 minecraft:iron_ore -> 2 " + item);
        }

        private static Object find(List<?> slots, String name) {
            return slots.stream().filter(s -> s.getClass().getName().equals("mekanism.common.inventory.slot." + name))
                    .findFirst().orElseThrow(() -> new AssertionError("missing native " + name));
        }

        // QA only. Re-run the read-only gates of the installed build; never issue a grant,
        // sample an unrelated tile or log the contents of a binding or policy file.
        private static Method gate(String type, String name, Class<?>... args) throws Exception {
            var method = Class.forName("longlong.worksite." + type).getDeclaredMethod(name, args);
            method.setAccessible(true);
            return method;
        }

        void diagnose(ServerPlayer player, int tick, boolean here) throws Exception {
            var level = player.serverLevel();
            var pos = tile.getBlockPos();
            var ray = player.getEyePosition().add(player.getViewVector(1).scale(Math.min(6, player.blockInteractionRange())));
            var sight = gate("FactoryChallengeStation", "visible", ServerPlayer.class, Vec3.class, boolean.class);
            boolean aimed = pos.equals(sight.invoke(null, player, ray, true));
            boolean center = pos.equals(sight.invoke(null, player, pos.getCenter(), false));
            boolean loaded = gate("FactoryChallengeStation", "loaded", ServerPlayer.class, BlockPos.class)
                    .invoke(null, player, pos) == tile;
            var body = (ServerPlayer)gate("FactoryChallengeChamber", "companion", ServerPlayer.class).invoke(null, player);
            var nativeRecipe = holder == null ? null
                    : gate("ProductionDiagnosisApi", "nativeRecipe", RecipeHolder.class).invoke(null, holder);
            log("power gates tick=" + tick + " aim=" + aimed + " center=" + center + " loaded=" + loaded
                    + " bound=" + (body != null) + " recipe=" + (holder == null ? "awaiting_input" : holder.id())
                    + " nativeRecipe=" + (nativeRecipe != null));
            if (body == null || !loaded) return;
            var actor = Class.forName("com.dwinovo.numen.entity.NumenPlayer");
            var features = Class.forName("longlong.worksite.WorkshopFeatures$Feature");
            var machines = features.getField("MACHINES").get(null);
            var auth = gate("Observer", "authorized", actor, features);
            var settings = auth.invoke(null, body, machines);
            double distanceSquared = body.blockPosition().distSqr(pos);
            log("power gates alive=" + body.isAlive() + " sameLevel=" + (body.serverLevel() == level)
                    + " distanceSquared=" + distanceSquared + " mayInteract=" + level.mayInteract(body, pos)
                    + " settings=" + (settings != null) + " stable=" + (settings != null && settings.equals(auth.invoke(null, body, machines))));
            if (here) {
                check(settings == null, "ordinary challenge never grants worksite access");
                return;
            }
            if (settings == null) return;
            var scope = gate("Observer$Settings", "scope").invoke(settings);
            int radius = (int)gate("Policy$Scope", "radius").invoke(scope);
            boolean review = (boolean)gate("Observer$Settings", "review").invoke(settings);
            var cellClass = Class.forName("longlong.worksite.Policy$Cell");
            var cell = cellClass.getConstructor(int.class, int.class, int.class).newInstance(pos.getX(), pos.getY(), pos.getZ());
            var kind = Class.forName("longlong.worksite.Policy$Kind");
            var site = Class.forName("longlong.worksite.Policy$Site").getConstructor(cellClass, kind, String.class)
                    .newInstance(cell, kind.getField("STATION").get(null), "mekanism:enrichment_chamber");
            var sites = (List<?>)gate("Policy$Scope", "approved").invoke(scope);
            log("power gates radius=" + radius + " inRadius=" + (distanceSquared <= radius * radius)
                    + " approvedSite=" + sites.contains(site) + " review=" + review);
            if (!review) return;
            var visible = gate("Observer", "visibleStation", actor, settings.getClass(), cellClass, String.class)
                    .invoke(null, body, settings, cell, "mekanism:enrichment_chamber");
            var approved = gate("ProductionEvidenceApi", "approvedNative", actor, settings.getClass(), cellClass)
                    .invoke(null, body, settings, cell);
            log("power gates stationVisible=" + visible + " native=" + gate("ProductionEvidenceApi$NativeTarget", "status").invoke(approved)
                    + " sameTile=" + (gate("ProductionEvidenceApi$NativeTarget", "tile").invoke(approved) == tile));
            if (!Boolean.TRUE.equals(visible)) return;
            var security = Class.forName("mekanism.api.security.IBlockSecurityUtils");
            var can = security.getMethod("canAccess", UUID.class, Level.class, BlockPos.class, BlockState.class, BlockEntity.class);
            var api = security.getField("INSTANCE").get(null);
            log("power gates ownerAccess=" + can.invoke(api, player.getUUID(), level, pos, tile.getBlockState(), tile)
                    + " companionAccess=" + can.invoke(api, body.getUUID(), level, pos, tile.getBlockState(), tile));
        }

        long stored() throws Exception { return (long)getEnergy.invoke(buffer); }
        int progress() throws Exception { return (int)getProgress.invoke(tile); }
        ItemStack stack(Object slot) throws Exception { return (ItemStack)getStack.invoke(slot); }

        int count(Object slot, Item expected) throws Exception {
            var actual = stack(slot);
            check(actual.isEmpty() || expected != null && ItemStack.isSameItemSameComponents(actual, expected.getDefaultInstance()),
                    "unexpected native item or components");
            return actual.getCount();
        }

        private record Reading(int ore, int dust, int redstone, int progress, long stored) {}

        Reading unobserved(ServerPlayer player) throws Exception {
            check(player.serverLevel().getBlockEntity(tile.getBlockPos()) == tile && !tile.isRemoved(),
                    "journal: chamber identity changed");
            check(!(boolean)gate("FactoryChallenge", "inProgress", ServerPlayer.class).invoke(null, player),
                    "journal: unexpected active factory trial");
            return new Reading(count(input, Items.IRON_ORE), count(output, dust), count(fuel, Items.REDSTONE),
                    progress(), stored());
        }

        void verify(int ore, int product, int work, long charge) throws Exception {
            if (ore > 0) check(holder != null && tile.getLevel().getRecipeManager().byKey(holder.id()).orElse(null) == holder
                    && tile.getClass().getMethod("getRecipe", int.class).invoke(tile, 0) == holder.value(),
                    "active chamber recipe must remain the selected live holder");
            int in = count(input, Items.IRON_ORE), out = count(output, dust), ticks = progress();
            long energy = stored();
            check(in == ore && out == product && work == ticks && energy == charge,
                    "power: observed ore=" + in + " dust=" + out + " ticks=" + ticks + " stored=" + energy);
        }

        // Equivalent to the block's server-side GUI action, including the native access check.
        void open(ServerPlayer player) throws Exception {
            aim(player, tile.getBlockPos());
            var result = (InteractionResult)tile.getClass().getMethod("openGui", Player.class).invoke(tile, player);
            var menu = player.containerMenu;
            check(result.consumesAction() && menu != player.inventoryMenu && menu.stillValid(player)
                    && menu.getClass().getMethod("getTileEntity").invoke(menu) == tile && menu.getCarried().isEmpty(),
                    "open the real approved chamber menu");
        }

        void click(ServerPlayer player, Object target) throws Exception {
            var menu = player.containerMenu;
            for (var slot : menu.slots) {
                if (menuSlot.isInstance(slot) && inventorySlot.invoke(slot) == target) {
                    menu.clicked(slot.index, 0, ClickType.PICKUP, player);
                    menu.broadcastChanges();
                    return;
                }
            }
            throw new AssertionError("no live menu slot bound to native inventory slot");
        }

        void supply(ServerPlayer player, Object target, Item item, int quantity) throws Exception {
            var menu = player.containerMenu;
            check(menu.getCarried().isEmpty() && stack(target).isEmpty(), "empty cursor and destination");
            menu.setCarried(new ItemStack(item, quantity)); // Creative materials only.
            click(player, target);
            check(menu.getCarried().isEmpty() && count(target, item) == quantity, "native menu accepted materials");
        }

        void collect(ServerPlayer player, int quantity) throws Exception {
            click(player, output);
            check(carrying(player, dust, quantity) && stack(output).isEmpty(), "collected actual dust");
            click(player, output);
            check(carrying(player, dust, quantity) && stack(output).isEmpty(), "manual output insertion refused");
            player.containerMenu.setCarried(ItemStack.EMPTY); // Retire only this verified fixture output.
            player.containerMenu.broadcastChanges();
        }
    }
}
