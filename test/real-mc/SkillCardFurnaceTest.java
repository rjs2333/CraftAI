package longlong.worksite;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.serialization.JsonOps;
import java.util.List;
import longlong.learning.SkillCard;
import longlong.worksite.FactoryChallengeRound.Furnace;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import static longlong.worksite.SkillCardExam.*;

/** Native sided insertion and command grammar. Only the isolated SkillCardStage runs the server's smelting ticks. */
public final class SkillCardFurnaceTest {
    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var card = new SkillCard("minecraft:furnace", "fuel", "left", "fuel");
        var button = SkillCardCommands.copyButton(card);
        var encoded = ComponentSerialization.CODEC.encodeStart(JsonOps.INSTANCE, button).getOrThrow();
        var click = ComponentSerialization.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow().getStyle().getClickEvent();
        assert click != null && click.getAction() == ClickEvent.Action.COPY_TO_CLIPBOARD && click.getValue().equals(card.token());
        var hint = ComponentSerialization.CODEC.encodeStart(JsonOps.INSTANCE, SkillNotebook.cardHint(card.token()))
                .getOrThrow().toString();
        assert hint.contains("skillcard.hint") && hint.contains("skillcard.stone") && !hint.contains("clickEvent");
        assert !SkillNotebook.cardHint("invalid-private-note").getString().contains("private-note");
        var dispatcher = new CommandDispatcher<CommandSourceStack>();
        dispatcher.register(SkillNotebook.command());
        for (String sub : List.of("demo 1", "demo 1 coal", "exam 2 coal", "finish 2", "cancel 2", "export 1",
                "export 1 confirm", "import oc1.mc1211.furnace.fuel.left.fuel.stone200")) {
            var parsed = dispatcher.parse("skill " + sub, (CommandSourceStack)null);
            assert !parsed.getReader().canRead() && parsed.getContext().getCommand() != null : sub;
        }
        for (String sub : List.of("exam 1 64", "demo 1 auto", "export 1 all", "confirm 1", "exam 0 coal")) {
            var parsed = dispatcher.parse("skill " + sub, (CommandSourceStack)null);
            assert parsed.getReader().canRead() || parsed.getContext().getCommand() == null : sub;
        }
        for (var direction : Direction.values()) {
            var tile = new FurnaceBlockEntity(BlockPos.ZERO, Blocks.FURNACE.defaultBlockState());
            var gauge = new FactoryChallengeStation.Gauge(tile, ResourceLocation.withDefaultNamespace("stone"));
            assert !cold(gauge.read());
            // Setting the ingredient invokes Level.getRecipeManager(); only the isolated stage has a Level.
            tile.setItem(2, new ItemStack(Items.STONE));
            assert !cold(gauge.read()) && outcome(0, 205, gauge.read()) == Outcome.INVALID;
            tile.setItem(2, ItemStack.EMPTY);
            var wrong = new ItemStack(Items.CHARCOAL);
            assert !insert(tile, direction, wrong) && wrong.getCount() == 1;
            var hand = new ItemStack(Items.COAL, 2);
            boolean fuel = direction.getAxis().isHorizontal();
            assert insert(tile, direction, hand) == fuel;
            assert hand.getCount() == (fuel ? 1 : 2);
            assert tile.getItem(1).getCount() == (fuel ? 1 : 0);
            assert !insert(tile, direction, hand) && hand.getCount() == (fuel ? 1 : 2);
            assert tile.getItem(0).isEmpty() && tile.getItem(2).isEmpty() && gauge.read().used() == 0;
            assert gauge.read().coal() == fuel;
        }
        // Decision boundaries only: a stone in the slot alone must never count as a recipe completion.
        assert cold(new Furnace(1, 0, false, false, false, true, 0, 0));
        assert outcome(0, 0, new Furnace(1, 0, false, false, true, false, 0, 0)) == Outcome.WAIT;
        var finished = new Furnace(0, 1, false, true, false, true, 0, 4);
        assert outcome(3, 200, finished) == Outcome.DONE;
        assert outcome(3, 199, finished) == Outcome.INVALID;
        assert outcome(3, 1201, finished) == Outcome.INVALID;
        assert outcome(4, 210, finished) == Outcome.INVALID;
        assert outcome(2, 210, finished) == Outcome.INVALID;
        assert outcome(3, 210, new Furnace(0, 0, false, true, false, true, 0, 4)) == Outcome.INVALID;
        assert outcome(3, 210, new Furnace(1, 1, false, true, false, true, 0, 4)) == Outcome.INVALID;
        assert outcome(3, 90, new Furnace(1, 0, false, true, false, true, 90, 3)) == Outcome.WAIT;
        System.out.println("PASS skillcard native: actual furnace sided coal transfer, inventory debit, command grammar and receipt guards");
    }
}
