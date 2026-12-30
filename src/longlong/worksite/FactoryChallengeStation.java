package longlong.worksite;

import it.unimi.dsi.fastutil.objects.Object2IntMap;
import longlong.worksite.FactoryChallengeRound.Furnace;
import longlong.worksite.FactoryChallengeRound.Subject;
import longlong.worksite.WorkshopFeatures.Feature;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** A short-lived grant for the owner's actual ray hit and this instance only. */
abstract class FactoryChallengeStation {
    final ServerPlayer owner;
    final ServerLevel level;
    final BlockPos pos;
    final BlockEntity tile;
    final FactoryChallengeRound round;

    FactoryChallengeStation(ServerPlayer owner, BlockEntity tile, Subject subject) {
        this.owner = owner;
        this.level = owner.serverLevel();
        this.tile = tile;
        this.pos = tile.getBlockPos();
        this.round = new FactoryChallengeRound(subject, level.getGameTime());
    }

    static boolean enabled(Subject subject) {
        return subject == Subject.STOCK || WorkshopConfig.enabled(Feature.MACHINES)
                && WorkshopConfig.enabled(Feature.RECIPES)
                && (!subject.electric() || WorkshopConfig.enabled(Feature.COOPERATION));
    }

    // Restrict both the selection ray and subsequent sight checks to loaded geometry.
    private record Geometry(ServerLevel level) implements BlockGetter {
        @Override public BlockEntity getBlockEntity(BlockPos p) { return null; }
        @Override public BlockState getBlockState(BlockPos p) {
            var chunk = level.getChunkSource().getChunkNow(p.getX() >> 4, p.getZ() >> 4);
            return chunk == null ? Blocks.BARRIER.defaultBlockState() : chunk.getBlockState(p);
        }
        @Override public FluidState getFluidState(BlockPos p) { return getBlockState(p).getFluidState(); }
        @Override public int getHeight() { return level.getHeight(); }
        @Override public int getMinBuildHeight() { return level.getMinBuildHeight(); }
    }

    private static BlockPos visible(ServerPlayer player, Vec3 end, boolean selecting) {
        var eye = player.getEyePosition();
        var hit = new Geometry(player.serverLevel()).clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE, player));
        if (hit.getType() != HitResult.Type.BLOCK || hit.isInside()) return null;
        if (selecting && ProjectileUtil.getEntityHitResult(player, eye, hit.getLocation(),
                player.getBoundingBox().expandTowards(end.subtract(eye)).inflate(1),
                entity -> entity.isPickable() && !entity.isSpectator(), eye.distanceToSqr(hit.getLocation())) != null)
            return null;
        return hit.getBlockPos();
    }

    private static BlockEntity loaded(ServerPlayer player, BlockPos pos) {
        var level = player.serverLevel();
        if (pos == null || level.isOutsideBuildHeight(pos) || !level.getWorldBorder().isWithinBounds(pos)
                || !player.canInteractWithBlock(pos, 0) || !player.getEyePosition().closerThan(pos.getCenter(), 7))
            return null;
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        var tile = chunk == null ? null : chunk.getBlockEntities().get(pos);
        return tile != null && !tile.isRemoved() && tile.getLevel() == level && tile.getBlockPos().equals(pos)
                && tile.getBlockState() == chunk.getBlockState(pos) && player.mayInteract(level, pos) ? tile : null;
    }

    static FactoryChallengeStation select(ServerPlayer owner, Subject subject, boolean here) throws ReflectiveOperationException {
        var ray = owner.getViewVector(1).scale(Math.min(6, owner.blockInteractionRange()));
        var tile = loaded(owner, visible(owner, owner.getEyePosition().add(ray), true));
        if (tile == null) return null;
        if (subject.electric()) return FactoryChallengeChamber.select(owner, tile, subject, here);
        if (subject == Subject.STOCK) {
            if (tile.getClass() != ChestBlockEntity.class) return null;
            return new Stock(owner, (ChestBlockEntity)tile);
        }
        if (tile.getClass() != FurnaceBlockEntity.class || !tile.getBlockState().is(Blocks.FURNACE)
                || !Observer.LockMetadata.unlocked((FurnaceBlockEntity)tile)) return null;
        var input = new SingleRecipeInput(new ItemStack(Items.COBBLESTONE));
        var level = owner.serverLevel();
        var recipe = level.getRecipeManager().getRecipeFor(RecipeType.SMELTING, input, level).orElse(null);
        if (recipe == null || recipe.value().getClass() != SmeltingRecipe.class
                || recipe.value().getCookingTime() != 200
                || plain(recipe.value().assemble(input, level.registryAccess()), Items.STONE) != 1) return null;
        return new Kiln(owner, (FurnaceBlockEntity)tile, subject, recipe);
    }

    final boolean current() {
        return owner.serverLevel() == level && ShopCounter.authorized(owner) && enabled(round.subject)
                && loaded(owner, pos) == tile && pos.equals(visible(owner, pos.getCenter(), false)) && permitted();
    }

    boolean here() { return false; }
    boolean involves(ServerPlayer player) { return player == owner; }
    abstract boolean permitted();
    abstract void observe(long now) throws ReflectiveOperationException;

    static int plain(ItemStack stack, Item item) {
        if (stack.isEmpty()) return 0;
        return stack.is(item) && stack.getComponentsPatch().isEmpty() ? stack.getCount() : -1;
    }

    private static final class Stock extends FactoryChallengeStation {
        private final ChestBlockEntity chest;

        Stock(ServerPlayer owner, ChestBlockEntity chest) {
            super(owner, chest, Subject.STOCK);
            this.chest = chest;
        }

        @Override boolean permitted() {
            return OrdinaryDeliveryApi.chestAt(level, pos) == chest && Observer.LockMetadata.unlocked(chest)
                    && !ChestBlock.isChestBlockedAt(level, pos);
        }

        @Override void observe(long now) {
            int count = 0;
            for (int i = 0; i < chest.getContainerSize(); i++)
                count += Math.max(0, plain(chest.getItem(i), Items.COBBLESTONE));
            round.stock(now, count);
        }
    }

    private static final class Kiln extends FactoryChallengeStation {
        private final RecipeHolder<SmeltingRecipe> recipe;
        private final Gauge gauge;

        Kiln(ServerPlayer owner, FurnaceBlockEntity furnace, Subject subject, RecipeHolder<SmeltingRecipe> recipe)
                throws ReflectiveOperationException {
            super(owner, furnace, subject);
            this.recipe = recipe;
            this.gauge = new Gauge(furnace, recipe.id());
        }

        @Override boolean permitted() {
            return tile.getBlockState().is(Blocks.FURNACE) && Observer.LockMetadata.unlocked(gauge.furnace)
                    && level.getRecipeManager().byKey(recipe.id()).orElse(null) == recipe;
        }

        @Override void observe(long now) { round.furnace(now, gauge.read()); }
    }

    // 1.21.1 exposes the actual server counters through its menu data and recipesUsed.
    // Read those fields once per grant, not an NBT dump or a synthetic player menu.
    static final class Gauge {
        private final FurnaceBlockEntity furnace;
        private final ResourceLocation recipe;
        private final ContainerData data;
        private final Object2IntMap<?> uses;

        Gauge(FurnaceBlockEntity furnace, ResourceLocation recipe) throws ReflectiveOperationException {
            var access = AbstractFurnaceBlockEntity.class.getDeclaredField("dataAccess");
            var history = AbstractFurnaceBlockEntity.class.getDeclaredField("recipesUsed");
            if (!access.trySetAccessible() || !history.trySetAccessible()) throw new IllegalAccessException();
            this.data = (ContainerData)access.get(furnace);
            this.uses = (Object2IntMap<?>)history.get(furnace);
            this.furnace = furnace;
            this.recipe = recipe;
        }

        Furnace read() {
            var fuel = furnace.getItem(1);
            var out = furnace.getItem(2);
            boolean glass = plain(out, Items.GLASS) == 1;
            int cobble = plain(furnace.getItem(0), Items.COBBLESTONE);
            int progress = data.get(AbstractFurnaceBlockEntity.DATA_COOKING_PROGRESS);
            if (cobble > 0 && data.get(AbstractFurnaceBlockEntity.DATA_COOKING_TOTAL_TIME) != 200) progress = -1;
            return new Furnace(cobble, glass ? 0 : plain(out, Items.STONE), glass,
                    data.get(AbstractFurnaceBlockEntity.DATA_LIT_TIME) > 0, plain(fuel, Items.COAL) > 0,
                    fuel.isEmpty(), progress, uses.getInt(recipe));
        }
    }
}
