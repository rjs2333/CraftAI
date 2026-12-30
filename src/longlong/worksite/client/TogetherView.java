package longlong.worksite.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.StringJoiner;
import longlong.gamechat.TogetherFrame;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Nine first-hit rays, not a framebuffer read. Never reads a block entity,
 * a container, signs, names, chat, HUD, coordinates for export or the desktop. */
record TogetherView(Region region, List<Cell> cells, TogetherFrame frame) {
    enum Region {
        LEFT(-.46f), CENTER(0), RIGHT(.46f);
        final float x;
        Region(float x) { this.x = x; }
        String key() { return name().toLowerCase(Locale.ROOT); }
    }
    record Cell(String state, ItemStack icon) {}
    private static final Cell UNKNOWN = new Cell("?", ItemStack.EMPTY);
    private static final List<String> PROPERTIES = List.of("facing","axis","lit","open","half","age","waterlogged");

    boolean visible() { return cells.stream().anyMatch(c -> c != UNKNOWN); }
    List<String> states() { return cells.stream().map(Cell::state).toList(); }

    static boolean firstPerson(Minecraft mc) {
        var camera = mc.gameRenderer.getMainCamera();
        return mc.options.getCameraType().isFirstPerson() && camera.isInitialized() && !camera.isDetached()
                && camera.getEntity() == mc.player && mc.player != null && !mc.player.isScoping();
    }

    static TogetherView sample(Minecraft mc, Region region, boolean pixels) {
        var camera = mc.gameRenderer.getMainCamera();
        var plane = camera.getNearPlane();
        Vec3 from = camera.getPosition();
        var cells = new ArrayList<Cell>(9);
        // In image mode each ray runs through the centre of its third
        // of the actual crop. The block-only picker keeps its tighter area.
        var target = mc.getMainRenderTarget();
        var crop = pixels ? TogetherFrame.crop(target.viewWidth, target.viewHeight, region.x) : null;
        for (int row = 1; row >= -1; --row) {
            for (int column = -1; column <= 1; ++column) {
                float x = crop == null ? region.x + column * .10f : crop.xAt(column, target.viewWidth);
                float y = crop == null ? row * .16f : crop.yAt(row, target.viewHeight);
                var direction = plane.getPointOnPlane(x, y);
                Vec3 to = from.add(direction.normalize().scale(8));
                cells.add(firstBlock(mc, from, to));
            }
        }
        return new TogetherView(region, List.copyOf(cells), pixels ? TogetherPixels.read(mc, crop) : null);
    }

    private static Cell firstBlock(Minecraft mc, Vec3 from, Vec3 to) {
        ClientLevel level = mc.level;
        BlockPos a = BlockPos.containing(from), b = BlockPos.containing(to);
        // ClientLevel.hasChunk always returns true in 1.21.1. The actual
        // chunk cache's hasChunk performs a non-creating FULL lookup.
        for (int x = Math.min(a.getX(), b.getX()) >> 4; x <= (Math.max(a.getX(), b.getX()) >> 4); ++x)
            for (int z = Math.min(a.getZ(), b.getZ()) >> 4; z <= (Math.max(a.getZ(), b.getZ()) >> 4); ++z)
                if (!level.getChunkSource().hasChunk(x, z)) return UNKNOWN;
        var hit = level.clip(new ClipContext(from, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.ANY, mc.player));
        if (hit.getType() != HitResult.Type.BLOCK) return UNKNOWN;
        var state = level.getBlockState(hit.getBlockPos());
        if (state.isAir()) return UNKNOWN;
        var traits = new StringJoiner(",", "[", "]").setEmptyValue("");
        for (String name : PROPERTIES) {
            var property = state.getBlock().getStateDefinition().getProperty(name);
            if (property != null) traits.add(name + "=" + value(state, property));
        }
        String wire = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString() + traits;
        return wire.length() > 120 ? UNKNOWN : new Cell(wire, new ItemStack(state.getBlock()));
    }

    private static <T extends Comparable<T>> String value(BlockState state, Property<T> key) {
        return key.getName(state.getValue(key));
    }
}
