package longlong.worksite;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import static longlong.worksite.FactoryChallengeChamber.policyAbsent;

/** Never interpret a broken worksite policy as permission for an ordinary-world round. */
public final class FactoryChallengePolicyTest {
    public static void main(String[] args) throws Exception {
        var classes = Path.of(FactoryChallengePolicyTest.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        var root = Files.createTempDirectory(classes, "factory-policy-");
        var config = root.resolve("serverconfig");
        var policy = config.resolve("worksite-observer.json");
        try {
            assert !policyAbsent(root.resolve("missing-world"));
            assert policyAbsent(root.resolve("."));
            assert Files.notExists(config);
            Files.writeString(config, "not a directory");
            assert !policyAbsent(root);
            Files.delete(config);
            Files.createDirectory(config);
            assert policyAbsent(root);
            assert Files.notExists(policy);
            Files.createDirectory(policy);
            assert !policyAbsent(root);
            Files.delete(policy);
            for (var data : new String[]{"", "{", "{\"enabled\":false}", " ".repeat(8193)}) {
                Files.writeString(policy, data);
                assert !policyAbsent(root);
                assert Files.readString(policy).equals(data);
            }
            Files.delete(policy);
            assert policyAbsent(root);
            if (!System.getProperty("os.name").startsWith("Windows")) {
                // Creating symbolic links can require elevated privileges on Windows.
                Files.createSymbolicLink(policy, root.resolve("missing-policy"));
                assert !policyAbsent(root);
                Files.delete(policy);
                Files.delete(config);
                Files.createSymbolicLink(config, root);
                assert !policyAbsent(root);
            }
        } finally {
            if (!Files.isSymbolicLink(config)) Files.deleteIfExists(policy);
            Files.deleteIfExists(config);
            Files.delete(root);
        }

        var prefs = new DesktopConnectionPreferences();
        var owner = UUID.randomUUID();
        var body = UUID.randomUUID();
        prefs.select(owner, body, "minecraft:overworld");
        var first = prefs.selection();
        prefs.disconnect(owner);
        assert prefs.selection() == null;
        prefs.select(owner, body, "minecraft:overworld");
        assert first.equals(prefs.selection()) && first != prefs.selection();
        System.out.println("PASS factory here: confirmed absence only, no policy writes, reconnect invalidates binding");
    }
}
