package craftai.powahwire;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

/** Vanilla may allocate the saves container before the title screen; it may not contain anything. */
final class FreshSaveGate {
    enum Verdict { ABSENT, PRECREATED_EMPTY, NONEMPTY, NOT_A_REAL_DIRECTORY, SERVER_LIST_PRESENT }

    private FreshSaveGate() {}

    static Verdict inspect(Path game, String worldName) throws IOException {
        if (!Files.notExists(game.resolve("servers.dat"), LinkOption.NOFOLLOW_LINKS)) {
            return Verdict.SERVER_LIST_PRESENT;
        }
        Path saves = game.resolve("saves");
        if (Files.notExists(saves, LinkOption.NOFOLLOW_LINKS)) return Verdict.ABSENT;
        if (!Files.isDirectory(saves, LinkOption.NOFOLLOW_LINKS)) return Verdict.NOT_A_REAL_DIRECTORY;
        try (var entries = Files.newDirectoryStream(saves)) {
            if (entries.iterator().hasNext()) return Verdict.NONEMPTY;
        }
        // Also verify the unique new target did not appear between the directory check and creation.
        if (!Files.notExists(saves.resolve(worldName), LinkOption.NOFOLLOW_LINKS)) return Verdict.NONEMPTY;
        return Verdict.PRECREATED_EMPTY;
    }
}
