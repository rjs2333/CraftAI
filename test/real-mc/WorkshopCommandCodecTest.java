package longlong.worksite;

import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import java.util.Arrays;
import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;

/** Runs with the actual Minecraft 1.21.1 client SRG, vanilla assets and runtime libraries.
 * Unlike the locked lightweight SDK lane, this initializes Minecraft's native component codec. */
public final class WorkshopCommandCodecTest {
    public static void main(String[] ignored) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        ResourceLocation recipeId = ResourceLocation.parse("minecraft:iron_block");
        ResourceLocation itemId = ResourceLocation.parse("minecraft:iron_ingot");
        ResourceLocation recipeType = ResourceLocation.parse("minecraft:crafting");
        Component itemName = Component.translatable("block.minecraft.iron_block");

        // This is the old /craftai recipe packet's actual argument shape.
        Component oldRecipe = Component.translatable("craftai.command.recipe", recipeId, 1, itemName, recipeType);
        var failed = ComponentSerialization.CODEC.encodeStart(JsonOps.INSTANCE, oldRecipe);
        assert failed.error().isPresent() : "unescaped ResourceLocation unexpectedly accepted by native codec";
        System.err.println("PASS native MC codec reproduced original unescaped recipe failure: " + failed.error().get().message());

        Component fixedRecipe = WorkshopCommands.message("recipe", recipeId, 1, itemName, recipeType);
        assert Arrays.equals(args(fixedRecipe), new Object[]{recipeId.toString(), 1, itemName, recipeType.toString()});
        JsonElement recipeJson = check(fixedRecipe, "recipe");
        assert recipeJson.getAsJsonObject().getAsJsonArray("with").get(0).getAsString().equals(recipeId.toString());
        assert recipeJson.getAsJsonObject().getAsJsonArray("with").get(1).getAsInt() == 1;
        assert recipeJson.getAsJsonObject().getAsJsonArray("with").get(2).getAsJsonObject().get("translate").getAsString().equals("block.minecraft.iron_block");

        Component bag = WorkshopCommands.message("bag", itemId, 2L, 64, 62L);
        assert Arrays.equals(args(bag), new Object[]{itemId.toString(), 2L, 64, 62L});
        check(bag, "bag");
        for (String key : List.of("unknown_recipe", "dynamic_recipe", "unknown_item")) {
            Component failedCommand = WorkshopCommands.message(key, itemId);
            assert args(failedCommand)[0].equals(itemId.toString());
            check(failedCommand, key);
        }
        check(WorkshopCommands.message("shop.ledger", itemId.toString(), 2L, 3L), "shop.ledger");
        check(WorkshopCommands.message("shop.regular", 4, itemId.toString(), 1, 2), "shop.regular");
        check(WorkshopCommands.message("shop.short", 6, 3, 1), "shop.short");
        check(WorkshopCommands.message("help", Component.translatable("craftai.profile.research")), "help");
        check(WorkshopCommands.message("connected", Component.literal("Companion")), "connected");
        check(WorkshopCommands.message("ingredients", "minecraft:iron_ingot"), "ingredients");
        for (String key : List.of("recipes_disabled", "inventory_disabled", "cooperation_disabled", "look_at_companion",
                "follow_enabled", "follow_disabled", "follow_needs_connection", "delivery_enabled", "delivery_disabled",
                "delivery_needs_connection", "disconnected")) check(WorkshopCommands.message(key), key);
        System.err.println("PASS actual Minecraft component codec: command recipe/bag/error/help/name + follow/delivery state roundtrip");
    }

    static Object[] args(Component value) {
        return ((TranslatableContents)value.getContents()).getArgs();
    }

    static JsonElement check(Component value, String key) {
        var encoded = ComponentSerialization.CODEC.encodeStart(JsonOps.INSTANCE, value).getOrThrow();
        var decoded = ComponentSerialization.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
        assert ((TranslatableContents)decoded.getContents()).getKey().equals("craftai.command." + key);
        return encoded;
    }
}
