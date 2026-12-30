package longlong.worksite;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

/** One explicitly marked 3×3 vertical strip. Once chosen, the design and each spent cell stay fixed. */
final class BaseAnnex {
    private static final int[] COUNTER = {0, 1, 2};
    private static final int[] ARCH = {0, 2, 3, 5, 6, 8, 7};
    private final BlockPos center;
    private final Direction across;
    private boolean arch;
    private int built;

    private BaseAnnex(BlockPos center, Direction across) {
        this.center = center;
        this.across = across;
    }

    private int[] order() { return arch ? ARCH : COUNTER; }
    String design() { return built == 0 ? "auto" : arch ? "arch" : "counter"; }
    int built() { return built; }
    int count() { return built == 0 ? 0 : order().length; }
    boolean finished() { return built == order().length; }
    JournalBusiness.Plot view() {
        return new JournalBusiness.Plot(cell(0), cell(8), design(), built, count());
    }

    boolean canBuild(JournalBusiness.Preferences preferences) {
        String choice = preferences.annex();
        return !finished() && !choice.equals("off")
                && (built == 0 || choice.equals("auto") || choice.equals(design()));
    }

    int minimumPlanks(JournalBusiness.Preferences preferences) {
        if (built > 0) return count() - built;
        return preferences.annex().equals("arch") ? ARCH.length : COUNTER.length;
    }

    // Never splice two designs together. A fixed arch waits for all seven planks.
    boolean chooseArch(JournalBusiness.Preferences preferences, String focus, int left) {
        if (built != 0) return arch;
        return preferences.annex().equals("arch")
                || preferences.annex().equals("auto") && left >= ARCH.length && !focus.equals("sales");
    }

    private BlockPos cell(int i) { return center.relative(across, i % 3 - 1).above(i / 3 + 1); }

    boolean crosses(BlockPos floor) {
        for (int i = 0; i < 3; i++) {
            var feet = cell(i);
            if (feet.getX() == floor.getX() && feet.getZ() == floor.getZ()
                    && feet.getY() <= floor.getY()+2 && feet.getY()+2 >= floor.getY()) return true;
        }
        return false;
    }

    private boolean matches(ServerPlayer owner, ServerLevel level, BaseBook b) {
        for (int i = 0; i < 3; i++) {
            var ground = cell(i).below();
            if (!BaseOperations.ticking(level, ground) || !BaseOperations.inYard(b, ground)) return false;
            var state = level.getBlockState(ground);
            if (state.hasBlockEntity() || state.canBeReplaced() || !state.getFluidState().isEmpty()
                    || !state.isFaceSturdy(level, ground, Direction.UP)) return false;
        }
        for (int i = 0; i < 9; i++) {
            var pos = cell(i);
            if (!BaseOperations.inYard(b, pos) || level.isOutsideBuildHeight(pos)
                    || !level.getWorldBorder().isWithinBounds(pos) || !level.mayInteract(owner, pos)) return false;
            boolean spent = false;
            for (int n = 0; n < built; n++) if (order()[n] == i) spent = true;
            var state = level.getBlockState(pos);
            if (spent ? !state.is(Blocks.OAK_PLANKS) : !state.isAir()) return false;
        }
        return true;
    }

    static boolean mark(ServerPlayer owner, BaseBook b, BlockPos center) {
        var place = new BaseAnnex(center, owner.getDirection().getClockWise());
        if (b.road != null) for (int i=0; i<7; i++) if (place.crosses(b.tile(i))) return false;
        var level = owner.serverLevel();
        if (!place.matches(owner, level, b)) return false;
        b.pause();
        b.annex = place;
        for (int i = 0; i < 9; i++) {
            var pos = place.cell(i);
            level.sendParticles(owner, ParticleTypes.END_ROD, false, pos.getX()+.5, pos.getY()+.5, pos.getZ()+.5,
                    5, .11, .11, .11, .01);
        }
        return true;
    }

    String work(ServerPlayer owner, ServerLevel level, BaseBook b, Container box) {
        if (b.annex != this || !canBuild(b.preferences) || !matches(owner, level, b)) return "annexblocked";
        int left = BaseStock.count(box, Items.OAK_PLANKS) - b.keep(Items.OAK_PLANKS);
        boolean useArch = chooseArch(b.preferences, b.focus, left);
        int[] shape = useArch ? ARCH : COUNTER;
        if (left < shape.length - built) return "wood";
        var target = cell(shape[built]);
        if (!level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, new AABB(target)).isEmpty())
            return "annexblocked";
        Direction face = useArch && built == ARCH.length - 1 ? across : Direction.UP;
        String result = BasePlacement.place(owner, level, b, box, target, face, Blocks.OAK_PLANKS);
        if (!result.equals("placed")) return result;
        arch = useArch;
        built++;
        b.record(BaseOperations.day(level), design(), "minecraft:oak_planks", 1, 0, "");
        return finished() ? "built" : "building";
    }

    CompoundTag save() {
        var tag = new CompoundTag();
        tag.putLong("center", center.asLong());
        tag.putString("across", across.getName());
        tag.putBoolean("arch", arch);
        tag.putInt("built", built);
        return tag;
    }

    static BaseAnnex load(CompoundTag tag) {
        var across = Direction.byName(tag.getString("across"));
        if (across == null || !across.getAxis().isHorizontal() || !tag.contains("center", Tag.TAG_LONG)
                || !tag.contains("arch", Tag.TAG_BYTE) || !tag.contains("built", Tag.TAG_INT)) return null;
        var site = new BaseAnnex(BlockPos.of(tag.getLong("center")), across);
        site.arch = tag.getBoolean("arch");
        site.built = tag.getInt("built");
        return site.built >= 0 && site.built <= site.order().length ? site : null;
    }
}
