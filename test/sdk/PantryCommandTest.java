package longlong.worksite;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.ResourceLocationArgument;

/** Parse the real read-only command tree without creating a world. */
public final class PantryCommandTest {
    public static void main(String[] args) {
        var dispatcher = new CommandDispatcher<CommandSourceStack>();
        dispatcher.register(Pantry.command());
        for (var valid : new String[]{
                "pantry", "pantry ideas", "pantry chest", "pantry chest ideas", "pantry hand",
                "pantry chest hand 2"}) {
            assert complete(dispatcher, valid) : valid;
        }
        for (var invalid : new String[]{
                "pantry chest 0 64 0", "pantry move", "pantry hand 0", "pantry plan",
                "pantry hand 257", "pantry chest craft stick 8"}) {
            assert !complete(dispatcher, invalid) : invalid;
        }
        // Parsing resource IDs loads the game's Netty codecs, exercised in PantryRecipeTest.
        var root = dispatcher.getRoot().getChild("pantry");
        for (var scope : java.util.List.of(root, root.getChild("chest"))) {
            var node = scope.getChild("plan");
            for (int i = 1; i <= 4; i++) {
                var item = node.getChild("item" + i);
                assert item instanceof ArgumentCommandNode<?, ?> id && id.getType() instanceof ResourceLocationArgument;
                assert item.getCommand() != null;
                node = item.getChild("count" + i);
                assert node instanceof ArgumentCommandNode<?, ?> amount
                        && amount.getType() instanceof IntegerArgumentType count
                        && count.getMinimum() == 1 && count.getMaximum() == 256;
                assert node.getCommand() != null;
            }
            assert node.getChildren().isEmpty();
        }
    }

    private static boolean complete(CommandDispatcher<CommandSourceStack> dispatcher, String command) {
        var parsed = dispatcher.parse(command, (CommandSourceStack)null);
        return !parsed.getReader().canRead() && parsed.getContext().getCommand() != null;
    }
}
