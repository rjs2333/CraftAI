package longlong.worksite;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.serialization.JsonOps;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import static longlong.worksite.BuildRelayPlan.*;

/** Native block registry and command data, without launching a world or creating a player. */
public final class BuildRelayMinecraftTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        for (var paint : Paint.values()) {
            var block = BuildRelaySite.block(paint);
            var state = block.defaultBlockState();
            assert BuildRelaySite.paint(state) == paint;
            assert state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
            assert !state.isAir() && !state.hasBlockEntity() && state.getFluidState().isEmpty();
            assert block.asItem() instanceof BlockItem item && item.getBlock() == block;
        }
        for (var block : List.of(Blocks.AIR, Blocks.CAVE_AIR, Blocks.WATER, Blocks.LAVA, Blocks.SAND, Blocks.CHEST,
                Blocks.TNT, Blocks.BEDROCK, Blocks.OBSERVER, Blocks.GRASS_BLOCK, Blocks.OAK_STAIRS, Blocks.TORCH)) {
            assert BuildRelaySite.paint(block.defaultBlockState()) == null;
        }
        var dispatcher = new CommandDispatcher<CommandSourceStack>();
        dispatcher.register(BuildRelay.command());
        for (var command : List.of("start blind 火车站", "start fusion", "start client gate", "start client bloom",
                "start client fish", "start client beacon", "status", "preview", "again", "pass", "confirm 11111",
                "preview simple", "follow 12345", "check 12345", "undo", "finish 鱼嘴站", "record", "record 8", "cancel")) {
            var result = dispatcher.parse("relay " + command, (CommandSourceStack) null);
            assert !result.getReader().canRead() && result.getContext().getCommand() != null : command;
        }
        var draft = draw(Map.of(new Cell(0, 0, 0), Paint.STONE), Mode.CLIENT, Idea.GATE, 0, null,
                c -> true, (c, paint) -> false);
        var map = BuildRelay.map(draft);
        var encoded = ComponentSerialization.CODEC.encodeStart(JsonOps.INSTANCE, map).getOrThrow();
        var decoded = ComponentSerialization.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
        var text = (TranslatableContents) decoded.getContents();
        assert text.getKey().equals("craftai.command.relay.map");
        var diagram = (String) text.getArgs()[0];
        assert diagram.strip().lines().count() == 9 && diagram.contains("5");
        for (boolean fill : new boolean[]{true, false}) {
            var geometry = new Geometry();
            BuildRelay.Outline.draw(draft, new PoseStack(), geometry, fill);
            assert geometry.cells.equals(draft.blocks().keySet());
            assert geometry.colors.size() == 2;
            var done = new HashSet<>(draft.blocks().keySet());
            var last = done.iterator().next();
            done.remove(last);
            var partial = new Geometry();
            BuildRelay.Outline.draw(draft.without(done), new PoseStack(), partial, fill);
            assert partial.cells.equals(java.util.Set.of(last));
            var complete = new Geometry();
            BuildRelay.Outline.draw(draft.without(draft.blocks().keySet()), new PoseStack(), complete, fill);
            assert complete.cells.isEmpty();
        }
        System.out.println("PASS relay native MC blocks, commands, map codec, preview face and edge vertices");
    }

    /** Collect the native LevelRenderer's actual geometry without a game or graphics device. */
    private static final class Geometry implements VertexConsumer {
        final HashSet<Cell> cells = new HashSet<>();
        final HashSet<Integer> colors = new HashSet<>();
        public VertexConsumer addVertex(float x, float y, float z) {
            cells.add(new Cell((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z)));
            return this;
        }
        public VertexConsumer setColor(int r, int g, int b, int alpha) {
            assert alpha > 0 && alpha < 255;
            colors.add(r << 16 | g << 8 | b);
            return this;
        }
        public VertexConsumer setUv(float u, float v) { return this; }
        public VertexConsumer setUv1(int u, int v) { return this; }
        public VertexConsumer setUv2(int u, int v) { return this; }
        public VertexConsumer setNormal(float x, float y, float z) { return this; }
    }
}
