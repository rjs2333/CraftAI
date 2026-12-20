import longlong.ledger.OwnBag;
import longlong.worksite.Policy;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

public final class BagTest {
    static void otherProcess(Path folder, UUID owner, UUID body) throws Exception {
        var builder = new ProcessBuilder("java", "-ea", "-cp", System.getProperty("java.class.path"),
                "BagTest", folder.toString(), owner.toString(), body.toString());
        if (builder.inheritIO().start().waitFor() != 0) throw new AssertionError("bag did not survive process exit");
    }

    public static void main(String[] args) throws Exception {
        if (args.length > 0) {
            var fresh = new OwnBag(Path.of(args[0]), UUID.fromString(args[1]), UUID.fromString(args[2]));
            var saved = fresh.history().orElseThrow();
            assert saved.tick() == 17 && saved.items().get("dummy:item") == 8L && saved.items().size() == 1;
            System.out.println("PASS own bag persisted across independent JVM process");
            return;
        }
        var temp = Files.createTempDirectory("bag-test-");
        var world = Files.createDirectory(temp.resolve("world"));
        UUID owner = UUID.randomUUID(), body = UUID.randomUUID();
        var bag = new OwnBag(world, owner, body);
        assert bag.history().isEmpty();
        var stacks = List.of(new Policy.Stack("dummy:item", 3), new Policy.Stack("dummy:item", 5));
        assert bag.record(16, stacks).items().get("dummy:item") == 8;
        assert bag.record(17, stacks).items().get("dummy:item") == 8;
        otherProcess(world, owner, body);
        assert new OwnBag(world, owner, UUID.randomUUID()).history().isEmpty();
        assert new OwnBag(world, UUID.randomUUID(), body).history().isEmpty();
        assert new OwnBag(Files.createDirectory(temp.resolve("other")),owner,body).history().isEmpty();
        assert bag.record(18, List.of(new Policy.Stack("dummy:item", 1))).items().get("dummy:item") == 1;
        assert bag.record(19, List.of()).items().isEmpty() && bag.history().orElseThrow().items().isEmpty();
        System.out.println("PASS bag count changes, known empty, no duplication, owner/body/world isolation");
        Path file = world.resolve("craftai-bag-" + owner + "-" + body + ".bin");
        Files.write(file,new byte[8300]);
        try { bag.history(); throw new AssertionError("oversize data accepted"); } catch (IOException expected) {}
        var restored = bag.record(20, stacks);
        assert restored.items().get("dummy:item") == 8;
        UUID stranger = UUID.randomUUID();
        Files.copy(file, world.resolve("craftai-bag-" + owner + "-" + stranger + ".bin"));
        try { new OwnBag(world, owner, stranger).history(); throw new AssertionError("swapped bag"); }
        catch (IOException expected) {}
        System.out.println("PASS malformed and mismatched stored identity fail closed");
        try (var files = Files.walk(temp)) {
            for (var path : files.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(path);
        }
    }
}
