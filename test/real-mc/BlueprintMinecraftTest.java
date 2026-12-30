package longlong.worksite;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.serialization.JsonOps;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;

import static longlong.worksite.BlueprintReview.*;
import static longlong.worksite.BlueprintScreen.View;
import static longlong.worksite.BuildRelayPlan.*;

public final class BlueprintMinecraftTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var dispatcher = new CommandDispatcher<CommandSourceStack>();
        dispatcher.register(BuildRelay.command());
        for (String sub : List.of("", " porch", " import porch-1", " export shop_07", " view", " refresh", " status",
                " approve 24811", " check 24811", " cancel")) {
            var parsed = dispatcher.parse("relay blueprint" + sub, (CommandSourceStack) null);
            assert !parsed.getReader().canRead() && parsed.getContext().getCommand() != null : sub;
        }
        for (String sub : List.of("confirm 24811", "undo", "approve", "check 0", "import ../elsewhere")) {
            var parsed = dispatcher.parse("relay blueprint " + sub, (CommandSourceStack) null);
            assert parsed.getReader().canRead() || parsed.getContext().getCommand() == null : sub;
        }
        var plan = BlueprintPlan.porch();
        var rows = new EnumMap<Paint, Integer>(Paint.class);
        var souvenir = new ItemStack(Blocks.OAK_PLANKS, 32);
        souvenir.set(DataComponents.CUSTOM_NAME, Component.literal("Keepsake"));
        var regular = new ItemStack(Blocks.OAK_PLANKS, 5);
        Blueprint.countStock(rows, List.of(souvenir, regular, new ItemStack(Blocks.WHITE_WOOL, 5),
                new ItemStack(Blocks.OBSERVER), new ItemStack(Items.STICK, 32), ItemStack.EMPTY));
        Blueprint.countStock(rows, List.of(new ItemStack(Blocks.OAK_PLANKS, 1)));
        assert rows.equals(Map.of(Paint.OAK_PLANKS, 6, Paint.WHITE_WOOL, 5)) && regular.getCount() == 5;
        assert !Blueprint.plain(souvenir) && Blueprint.plain(regular) && !Blueprint.plain(new ItemStack(Blocks.CHEST));

        var marks = new HashMap<Cell, Mark>();
        for (var c : plan.volume()) marks.put(c, plan.blocks().containsKey(c) ? Mark.OPEN : Mark.CLEAR);
        var report = new Report(Map.copyOf(marks), false, false, Map.of());
        obstacles(marks);
        var bill = report.supplies(plan, rows);
        assert bill.stream().anyMatch(s -> s.paint() == Paint.OAK_PLANKS && s.total() == 8 && s.shortage() == 2);
        assert bill.stream().anyMatch(s -> s.paint() == Paint.SEA_LANTERN && s.shortage() == 1);
        assert bill.stream().anyMatch(s -> s.paint() == Paint.WHITE_WOOL && s.shortage() == 0);
        var line = Blueprint.text("supply", Blueprint.material(Paint.OAK_PLANKS), 8, 8, 6, 2).copy()
                .append(Blueprint.desk()).append(Blueprint.takeaway());
        var json = ComponentSerialization.CODEC.encodeStart(JsonOps.INSTANCE, line).getOrThrow();
        var decoded = ComponentSerialization.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        assert decoded.getSiblings().getFirst().getStyle().getClickEvent().getValue().equals("/craftai relay blueprint view");
        assert decoded.getSiblings().getLast().getStyle().getClickEvent().getValue().equals("/craftai relay blueprint export ");
        var frame = new Blueprint.Frame(plan, report);
        var front = BlueprintScreen.project(frame, View.FRONT, 0);
        var side = BlueprintScreen.project(frame, View.SIDE, 0);
        var roof = BlueprintScreen.project(frame, View.TOP, 0);
        assert front.length == 4 && front[0].length == 5 && side.length == 4 && side[0].length == 2;
        assert plan.blocks().get(front[0][2]) == Paint.SEA_LANTERN && front[3][2] == null;
        assert plan.blocks().get(side[0][0]) == Paint.OAK_PLANKS && plan.blocks().get(side[0][1]) == Paint.WHITE_WOOL;
        assert roof.length == 2 && roof[0].length == 5 && plan.blocks().get(roof[0][2]) == Paint.WHITE_WOOL;
        var seen = new HashSet<Cell>();
        for (int i = 0; i < plan.height(); i++)
            for (var row : BlueprintScreen.project(frame, View.LAYER, i))
                for (var cell : row) if (cell != null) assert cell.y() == i && seen.add(cell);
        assert seen.equals(plan.blocks().keySet());
        var original = mesh(frame, true);
        assert original.cells.equals(seen) && original.colors.size() == 4;
        marks.put(new Cell(-2, 0, 0), Mark.MINE);
        marks.put(new Cell(2, 0, 0), Mark.OTHER);
        marks.put(new Cell(0, 0, 0), Mark.WRONG);
        marks.put(new Cell(1, 3, 0), Mark.UNKNOWN);
        var mixed = new Blueprint.Frame(plan, new Report(Map.copyOf(marks), true, false, Map.of()));
        assert mesh(mixed, true).cells.size() == 13;
        assert mesh(mixed, false).colors.size() == 5;
        assert BlueprintScreen.project(mixed, View.LAYER, 0)[1][2].equals(new Cell(0, 0, 0));
        var stale = new Blueprint.Frame(plan, new Report(Map.copyOf(marks), false, true, Map.of()));
        assert mesh(stale, true).cells.isEmpty() && mesh(stale, false).colors.size() == 4;
        System.out.println("PASS blueprint native dispatcher, component codec, inventory, projections, cutaways and conflict geometry");
    }

    private static void obstacles(Map<Cell, Mark> empty) {
        for (var block : List.of(Blocks.CHEST, Blocks.SHULKER_BOX, Blocks.ORANGE_SHULKER_BOX,
                Blocks.TRAPPED_CHEST, Blocks.BARREL, Blocks.FURNACE)) {
            var entity = ((EntityBlock) block).newBlockEntity(BlockPos.ZERO, block.defaultBlockState());
            boolean temporary = block == Blocks.CHEST || block == Blocks.SHULKER_BOX || block == Blocks.ORANGE_SHULKER_BOX;
            assert BuildRelaySite.holder(entity) == (temporary ? Mark.TEMPORARY : Mark.RESTRICTED);
            assert BuildRelaySite.neighbour(Direction.WEST, block.defaultBlockState()).blockKey() == null;
        }
        for (var floor : List.of(Blocks.GRASS_BLOCK, Blocks.DIRT, Blocks.STONE))
            assert BuildRelaySite.neighbour(Direction.DOWN, floor.defaultBlockState()) == null;
        assert BuildRelaySite.neighbour(Direction.WEST, null).blockKey() == null;
        var obstruction = BuildRelaySite.neighbour(Direction.DOWN, Blocks.DEEPSLATE.defaultBlockState());
        assert obstruction.equals(new Obstacle("down", "block.minecraft.deepslate"));
        assert BuildRelaySite.neighbour(Direction.WEST, Blocks.DIRT.defaultBlockState())
                .equals(new Obstacle("west", "block.minecraft.dirt"));
        var foot = new Cell(-2, 0, 0);
        var marks = new HashMap<>(empty);
        marks.put(foot, Mark.BLOCKED);
        var blocked = new Report(Map.copyOf(marks), false, false, Map.of(foot, obstruction));
        assert ((TranslatableContents) Blueprint.detail(blocked, foot).getContents()).getKey()
                .equals("craftai.command.blueprint.obstacle.ground");
        marks.put(foot, Mark.PRESENT);
        var partial = new Report(Map.copyOf(marks), false, false, Map.of());
        assert !partial.clear() && !partial.built() && BlueprintScreen.state(partial, false).equals("prebuilt");
        marks.put(foot, Mark.TEMPORARY);
        assert BlueprintScreen.state(new Report(Map.copyOf(marks), true, false, Map.of()), false).equals("temporary");
    }

    private static Mesh mesh(Blueprint.Frame frame, boolean fill) {
        var mesh = new Mesh();
        BlueprintScreen.draw(frame, new PoseStack(), mesh, fill);
        return mesh;
    }

    private static final class Mesh implements VertexConsumer {
        final Set<Cell> cells = new HashSet<>();
        final Set<Integer> colors = new HashSet<>();
        public VertexConsumer addVertex(float x, float y, float z) {
            cells.add(new Cell((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z)));
            return this;
        }
        public VertexConsumer setColor(int r, int g, int b, int a) {
            colors.add(r << 16 | g << 8 | b);
            return this;
        }
        public VertexConsumer setUv(float u, float v) { return this; }
        public VertexConsumer setUv1(int u, int v) { return this; }
        public VertexConsumer setUv2(int u, int v) { return this; }
        public VertexConsumer setNormal(float x, float y, float z) { return this; }
    }
}
