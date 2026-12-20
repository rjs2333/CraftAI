package craftai.bagtest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Set;

/** Only accepts the already SHA-verified first mock job artifact as data; never accepts Lua. */
record BoundCall(String id, String digest, String workflowRun) {
    static BoundCall read() throws Exception {
        String file = System.getProperty("craftai.bag.callFile", "");
        if (file.isEmpty()) return null;
        String expected = System.getProperty("craftai.bag.callDigest", "");
        String run = System.getProperty("craftai.bag.workflowRun", "");
        String commit = System.getProperty("craftai.bag.workflowCommit", "");
        String repo = System.getProperty("craftai.bag.workflowRepo", "");
        need(expected.matches("[0-9a-f]{64}") && run.matches("[1-9][0-9]{0,19}")
                && commit.matches("[0-9a-f]{40}") && Set.of("rjs2333/CraftAI", "rjs2333/CraftAI-Test-Lab").contains(repo));
        Path path = Path.of(file);
        need(path.isAbsolute() && path.equals(path.toRealPath()) && Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS));
        byte[] raw;
        try (var in = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) { raw = in.readNBytes(5_001); }
        need(raw.length <= 5_000 && HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw)).equals(expected));
        var root = JsonParser.parseString(new String(raw, StandardCharsets.US_ASCII)).getAsJsonObject();
        keys(root, "version", "mode", "kind", "scope", "backend", "attempted_requests", "call");
        need(value(root, "version").equals("craftai/bag-gap-handoff/v1") && value(root, "mode").equals("mock-rehearsal")
                && value(root, "kind").equals("tool-call") && value(root, "backend").equals("mock-primary")
                && number(root, "attempted_requests") == 1);
        var scope = root.getAsJsonObject("scope");
        keys(scope, "run", "attempt", "repo", "commit");
        need(value(scope, "run").equals(run) && number(scope, "attempt") == 1
                && value(scope, "repo").equals(repo) && value(scope, "commit").equals(commit));
        var call = root.getAsJsonObject("call");
        keys(call, "id", "tool", "arguments");
        var args = call.getAsJsonObject("arguments");
        keys(args, "item", "target");
        String id = value(call, "id");
        need(id.matches("mockcall_[0-9a-f]{24}") && value(call, "tool").equals("workshop.bag.gap")
                && value(args, "item").equals("minecraft:iron_ingot") && number(args, "target") == 32);
        return new BoundCall(id, expected, run);
    }

    private static void keys(JsonObject object, String... keys) { need(object.keySet().equals(Set.of(keys))); }
    private static String value(JsonObject object, String key) {
        var primitive = object.getAsJsonPrimitive(key);
        need(primitive.isString());
        return primitive.getAsString();
    }
    private static int number(JsonObject object, String key) {
        var primitive = object.getAsJsonPrimitive(key);
        need(primitive.isNumber());
        return primitive.getAsBigDecimal().intValueExact();
    }
    private static void need(boolean ok) { if (!ok) throw new IllegalStateException("unbound_mock_call"); }
}
