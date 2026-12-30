package ourscraft.trial;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.CREATE_NEW;

/** Fixed, local QA artifacts. No file names, commands or paths come from a transferred document. */
final class CarryFiles {
    private final Path game;
    private final Path card;
    private final Path drawings;

    // Exact ordinary relay opening (oak plank) plus the twelve proposed gate blocks, including its air gaps.
    private static final String GATE = new GsonBuilder().setPrettyPrinting().create().toJson(JsonParser.parseString("""
            {"format":"ourscraft:blueprint/1",
            "palette":["minecraft:quartz_block","minecraft:oak_planks","minecraft:cyan_concrete"],
            "layers":[["...","ABA","..."],["...","A.A","..."],["...","C.C","..."],
            ["...","AAA","C.C"],["...",".C.","..."]]}
            """)) + "\n";

    CarryFiles(Path serverDirectory) throws IOException {
        game = Path.of("").toAbsolutePath().normalize();
        if (!game.equals(serverDirectory.toRealPath()) || !game.getFileName().toString().equals("game"))
            throw new IOException("expected this trial's isolated game directory");
        card = game.resolve("carry_skill.txt");
        drawings = game.resolve("ourscraft-blueprints");
    }

    boolean takeaway() throws IOException {
        return switch (read(game.resolve("scenario.txt"), 16).strip()) {
            case "takeaway" -> true;
            case "unpack" -> false;
            default -> throw new IOException("not a portable trial");
        };
    }

    void saveCard(String button) throws IOException {
        if (!SkillCardStage.CARD.equals(button)) throw new IOException("missing or unexpected copy button");
        Files.writeString(card, button, CREATE_NEW);
    }

    String gate() throws IOException {
        if (!Files.isDirectory(drawings, NOFOLLOW_LINKS) || !drawings.toRealPath().equals(drawings))
            throw new IOException("expected a local blueprint directory");
        var json = read(drawings.resolve("carry_gate.json"), 8192);
        if (!json.equals(GATE))
            throw new IOException("expected only the bounded 3x5x3 gate geometry and palette");
        return json;
    }

    String unpack() throws IOException {
        String token = read(card, 128);
        if (!SkillCardStage.CARD.equals(token)) throw new IOException("not the confirmed one-rule card");
        String original = gate();
        Files.writeString(drawings.resolve("carry_future.json"),
                original.replace("ourscraft:blueprint/1", "ourscraft:blueprint/2"), CREATE_NEW);
        return token;
    }

    private static String read(Path file, int limit) throws IOException {
        if (!Files.isRegularFile(file, NOFOLLOW_LINKS) || !file.toRealPath().equals(file))
            throw new IOException("not a local trial file: " + file.getFileName());
        try (var input = Files.newInputStream(file, NOFOLLOW_LINKS)) {
            byte[] data = input.readNBytes(limit + 1);
            if (data.length > limit) throw new IOException("oversized trial file: " + file.getFileName());
            return new String(data, StandardCharsets.US_ASCII);
        }
    }
}
