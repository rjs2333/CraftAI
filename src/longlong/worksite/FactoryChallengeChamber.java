package longlong.worksite;

import com.dwinovo.numen.entity.NumenPlayer;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import longlong.learning.MachineStallExperiment.Finding;
import longlong.worksite.FactoryChallengeRound.Chamber;
import longlong.worksite.FactoryChallengeRound.Step;
import longlong.worksite.FactoryChallengeRound.Subject;
import longlong.worksite.WorkshopFeatures.Feature;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.storage.LevelResource;

/** A reviewed worksite or an explicit one-round selection. Neither can substitute for the other. */
final class FactoryChallengeChamber extends FactoryChallengeStation {
    private static final int HERE_RADIUS = 6;
    private final NumenPlayer body;
    private final Observer.Settings settings;
    private final DesktopConnectionPreferences.Selection hereBinding;
    private final RecipeHolder<?> holder;
    private final ProductionDiagnosisApi.NativeRecipe recipe;

    private FactoryChallengeChamber(ServerPlayer owner, BlockEntity tile, Subject subject, NumenPlayer body,
                                    Observer.Settings settings, DesktopConnectionPreferences.Selection hereBinding,
                                    RecipeHolder<?> holder,
                                    ProductionDiagnosisApi.NativeRecipe recipe) {
        super(owner, tile, subject);
        this.body = body;
        this.settings = settings;
        this.hereBinding = hereBinding;
        this.holder = holder;
        this.recipe = recipe;
    }

    static boolean ordinary(ServerPlayer owner) {
        return policyAbsent(owner.serverLevel().getServer().getWorldPath(LevelResource.ROOT));
    }

    // A failed policy parse is not evidence of absence. Never follow a linked policy or config directory.
    static boolean policyAbsent(Path world) {
        try {
            var root = world.toAbsolutePath().normalize();
            var file = root.resolve(Observer.POLICY);
            var config = file.getParent();
            if (!plainDirectory(root)) return false;
            return Files.notExists(config, LinkOption.NOFOLLOW_LINKS)
                    || plainDirectory(config) && Files.notExists(file, LinkOption.NOFOLLOW_LINKS);
        } catch (IOException | SecurityException unavailable) {
            return false;
        }
    }

    private static boolean plainDirectory(Path path) throws IOException {
        var attrs = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        return attrs.isDirectory() && !attrs.isSymbolicLink() && !attrs.isOther()
                && Files.isReadable(path) && path.toRealPath().equals(path);
    }

    private static NumenPlayer companion(ServerPlayer owner) {
        var level = owner.serverLevel();
        var server = level.getServer();
        var selected = DesktopConnectionPreferences.get(server).selection();
        if (selected == null || !selected.owner().equals(owner.getUUID())
                || !selected.dimension().equals(level.dimension().location().toString())) return null;
        return server.getPlayerList().getPlayer(selected.companion()) instanceof NumenPlayer body
                && body.resolveOwnerPlayer() == owner && body.serverLevel() == level ? body : null;
    }

    static FactoryChallengeChamber select(ServerPlayer owner, BlockEntity tile, Subject subject, boolean here)
            throws ReflectiveOperationException {
        var body = companion(owner);
        if (body == null) return null;
        var settings = here ? null : Observer.authorized(body, Feature.MACHINES);
        if (!here && (settings == null || !settings.review())) return null;
        var binding = here ? DesktopConnectionPreferences.get(owner.serverLevel().getServer()).selection() : null;
        if (here && binding == null) return null;
        var holder = ironRecipe(owner.serverLevel());
        if (holder == null) return null;
        var recipe = ProductionDiagnosisApi.nativeRecipe(holder);
        TagKey<Item> ironDust = TagKey.create(Registries.ITEM, ResourceLocation.parse("c:dusts/iron"));
        if (recipe == null || recipe.definition().consume() != 1 || recipe.definition().produce() != 2
                || !recipe.output().is(ironDust) || plain(recipe.output(), recipe.output().getItem()) != 2) return null;
        return new FactoryChallengeChamber(owner, tile, subject, body, settings, binding, holder, recipe);
    }

    // The energy challenge starts empty. Ask the same Mekanism cache as the chamber, then pin the
    // exact live holder. Two packs can provide different iron dust recipes for the same ore tag.
    @SuppressWarnings("unchecked")
    private static RecipeHolder<?> ironRecipe(ServerLevel level) throws ReflectiveOperationException {
        if (!MekanismVersion.current().supported()) return null;
        var registry = Class.forName("mekanism.common.recipe.MekanismRecipeType");
        var enriching = registry.getField("ENRICHING").get(null);
        var cache = enriching.getClass().getMethod("getInputCache").invoke(enriching);
        var ore = new ItemStack(Items.IRON_ORE);
        var selected = cache.getClass().getMethod("findFirstRecipe", Level.class, Object.class)
                .invoke(cache, level, ore.copy());
        if (!(selected instanceof Recipe<?> actual)
                || !actual.getClass().getName().equals("mekanism.api.recipes.basic.BasicEnrichingRecipe")) return null;
        var type = (RecipeType<Recipe<SingleRecipeInput>>) actual.getType();
        var manager = level.getRecipeManager();
        for (var candidate : manager.getRecipesFor(type, new SingleRecipeInput(ore), level)) {
            if (candidate.value() == actual && manager.byKey(candidate.id()).orElse(null) == candidate) return candidate;
        }
        return null;
    }

    @Override boolean here() { return hereBinding != null; }
    @Override boolean involves(ServerPlayer player) { return super.involves(player) || here() && player == body; }

    @Override boolean permitted() {
        if (companion(owner) != body || level.getRecipeManager().byKey(holder.id()).orElse(null) != holder) return false;
        if (here()) {
            // Identity catches a disconnect and rebind to the same companion between two observations.
            return DesktopConnectionPreferences.get(level.getServer()).selection() == hereBinding
                    && body.isAlive() && !body.isSpectator() && owner.getUUID().equals(body.getOwnerUuid())
                    && owner.blockPosition().distSqr(pos) <= HERE_RADIUS * HERE_RADIUS
                    && body.canInteractWithBlock(pos, 0) && body.mayInteract(level, pos)
                    && ordinary(owner) && ProductionEvidenceApi.canSeeAndAccess(body, tile, HERE_RADIUS);
        }
        if (!settings.equals(Observer.authorized(body, Feature.MACHINES))) return false;
        var cell = new Policy.Cell(pos.getX(), pos.getY(), pos.getZ());
        return ProductionEvidenceApi.approvedNative(body, settings, cell).tile() == tile;
    }

    @Override void observe(long now) throws ReflectiveOperationException {
        var in = ProductionDiagnosisApi.nativeSlot(tile, "InputInventorySlot");
        var out = ProductionDiagnosisApi.nativeOutput(tile, recipe);
        if (in == null || out == null || !in.isEmpty() && (out.fit() != Finding.CLEAR
                || tile.getClass().getMethod("getRecipe", int.class).invoke(tile, 0) != recipe.recipe())) {
            round.step = Step.INVALID;
            return;
        }
        var output = out.stack();
        int dust = output.isEmpty() ? 0 : ItemStack.isSameItemSameComponents(output, recipe.output())
                ? output.getCount() : -1;
        var m = ProductionDiagnosisApi.meters(tile);
        round.chamber(now, new Chamber(plain(in, Items.IRON_ORE), dust,
                m.progress(), m.required(), m.stored(), m.perTick()));
    }
}
