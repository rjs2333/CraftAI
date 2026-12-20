package craftai.powahwire;

import java.nio.file.Files;
import java.nio.file.Path;
import static craftai.powahwire.FreshSaveGate.Verdict.*;

public final class FreshSaveGateTest {
    private static final String TARGET = "craftai-powah-wire-6f1b51aa6dc02e35";

    private static void expect(Path game, FreshSaveGate.Verdict expected) throws Exception {
        var got = FreshSaveGate.inspect(game, TARGET);
        if (got != expected) throw new AssertionError("save gate verdict " + got + " != " + expected);
    }

    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]);
        Path blank = Files.createDirectory(root.resolve("blank"));
        expect(blank, ABSENT);
        Path saves = Files.createDirectory(blank.resolve("saves"));
        expect(blank, PRECREATED_EMPTY);
        if (Files.exists(saves.resolve(TARGET))) throw new AssertionError("gate wrote into blank saves");
        Path selected = Files.createDirectory(saves.resolve(TARGET));
        expect(blank, NONEMPTY);
        Files.delete(selected); // Only the synthetic test's own disposable empty directories.
        Path old = Files.createDirectory(saves.resolve("keep-existing"));
        Path existing = Files.writeString(old.resolve("level.dat"), "synthetic keeper");
        Files.createDirectory(old.resolve("region"));
        Files.writeString(old.resolve("session.lock"), "synthetic lock");
        expect(blank, NONEMPTY);
        if (!Files.readString(existing).equals("synthetic keeper")) throw new AssertionError("old save modified");
        Path hidden = Files.createDirectory(root.resolve("hidden"));
        Files.writeString(Files.createDirectory(hidden.resolve("saves")).resolve(".hidden"), "not empty");
        expect(hidden, NONEMPTY);
        Path symlink = Files.createDirectory(root.resolve("symlink"));
        Files.createSymbolicLink(symlink.resolve("saves"), saves);
        expect(symlink, NOT_A_REAL_DIRECTORY);
        Path broken = Files.createDirectory(root.resolve("broken"));
        Files.createSymbolicLink(broken.resolve("saves"), root.resolve("missing"));
        expect(broken, NOT_A_REAL_DIRECTORY);
        Path file = Files.createDirectory(root.resolve("file"));
        Files.writeString(file.resolve("saves"), "not a directory");
        expect(file, NOT_A_REAL_DIRECTORY);
        Path server = Files.createDirectory(root.resolve("server"));
        Files.writeString(server.resolve("servers.dat"), "synthetic server list");
        expect(server, SERVER_LIST_PRESENT);
        Path serverLink = Files.createDirectory(root.resolve("server-link"));
        Files.createSymbolicLink(serverLink.resolve("servers.dat"), root.resolve("not-a-target"));
        expect(serverLink, SERVER_LIST_PRESENT);
        System.out.println("PASS native-title empty saves accepted; worlds, hidden entries, files and symlinks rejected without writes");
    }
}
