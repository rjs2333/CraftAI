package longlong.worksite;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.serialization.JsonOps;
import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.Bootstrap;
import static longlong.worksite.JourneyRoute.*;

/** Native command parsing and wire codec only. No server, player or world is started. */
public final class JourneyCommandTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var commands = new CommandDispatcher<CommandSourceStack>();
        commands.register(Commands.literal("craftai").then(Journey.command()));
        for (String input : List.of("", "status", "remember 站在桥上 第一次见雪", "confirm", "list 2",
                "move 1", "forget 1 confirm", "hunt", "hint", "coords", "arrive", "skip", "quiz 1 第一次",
                "seal 1 明天见", "open 1", "plan", "plan high", "plan water", "plan edge", "change",
                "prepare", "go", "mark", "back", "home", "journal", "journal 3", "keep 24 这座桥", "cancel")) {
            var parse = commands.parse(("craftai journey " + input).strip(), null);
            assert parse.getContext().getCommand() != null && !parse.getReader().canRead() : input;
        }
        for (String input : List.of("move 0", "forget 1", "plan moon", "keep 25 远方", "seal 33 信", "quiz 1")) {
            var parse = commands.parse("craftai journey " + input, null);
            assert parse.getContext().getCommand() == null || parse.getReader().canRead() : input;
        }

        var spot = new Scene(new Pos("minecraft:overworld", 2345, 64, -4321),
                "minecraft:river", "minecraft:sand", Light.DUSK, true);
        var link = JourneyPlay.link("keep 2 ");
        assert link.getStyle().getClickEvent().getAction() == ClickEvent.Action.SUGGEST_COMMAND;
        assert link.getStyle().getClickEvent().getValue().equals("/craftai journey keep 2 ");
        var card = WorkshopCommands.message("journey.line", 2, JourneyPlay.scene(spot), -1, link);
        var encoded = ComponentSerialization.CODEC.encodeStart(JsonOps.INSTANCE, card).getOrThrow();
        var decoded = ComponentSerialization.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
        assert ((TranslatableContents) decoded.getContents()).getKey().equals("craftai.command.journey.line");
        assert !encoded.toString().contains("2345") && !encoded.toString().contains("-4321");
        assert encoded.toString().contains("biome.minecraft.river") && encoded.toString().contains("block.minecraft.sand");
        var start = new Scene(new Pos("minecraft:overworld", 2345, 55, -4321),
                "minecraft:plains", "minecraft:stone", Light.DAY, false);
        for (var theme : Theme.values()) {
            var note = JourneyPlay.sighting(theme, start, spot);
            var json = ComponentSerialization.CODEC.encodeStart(JsonOps.INSTANCE, note).getOrThrow().toString();
            assert !json.contains("2345") && !json.contains("-4321");
            switch (theme) {
                case HIGH -> assertHeight(note, 9);
                case WATER -> { assert json.contains("biome.minecraft.river"); }
                case EDGE -> { assert json.contains("biome.minecraft.plains") && json.contains("biome.minecraft.river"); }
            }
        }
        System.out.println("PASS Journey: native command tree, rejected arguments, suggested command and scene component codec");
    }

    private static void assertHeight(net.minecraft.network.chat.Component note, int height) {
        assert ((TranslatableContents) note.getContents()).getArgs()[1].equals(height);
    }
}
