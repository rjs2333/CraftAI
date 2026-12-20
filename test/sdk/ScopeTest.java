package longlong.worksite;

import java.util.UUID;

public final class ScopeTest {
    public static void main(String[] args) {
        var id = UUID.randomUUID();
        var other = UUID.randomUUID();
        var manifest = """
                {"isolated_fixture": true, "enabled": true, "owner": "%s",
                 "dimension":"example:area", "companions":["%s","%s"], "radius":6,"sites":[]}
                """.formatted(UUID.randomUUID(), id, other);
        var plain = Observer.parse(manifest);
        assert plain != null && !plain.review() && !plain.roles() && !plain.bag() && !plain.ledgerEnabled() && !plain.fixtureLift();
        assert Observer.parse(manifest.replace("{", "{\"ledger_enabled\":true,")).ledgerEnabled();
        assert !Observer.parse(manifest.replace("{", "{\"ledger_enabled\":\"true\",")).ledgerEnabled();
        assert Observer.parse(manifest.replace("true", "false")) == null;
        assert Observer.parse(manifest.replace("true", "\"true\"")) == null;
        assert Observer.parse(manifest.replace("{", "{\"lift_enabled\":true,")).fixtureLift();
        assert !Observer.parse(manifest.replace("{", "{\"lift_enabled\":\"true\",")).fixtureLift();
        assert !plain.fixtureGuard();
        assert Observer.parse(manifest.replace("{", "{\"guard_enabled\":true,")).fixtureGuard();
        assert !Observer.parse(manifest.replace("{", "{\"guard_enabled\":\"true\",")).fixtureGuard();
        var opt = manifest.replace("{", "{\"review_enabled\":true,\"roles_enabled\":true,");
        var enabled = Observer.parse(opt);
        assert enabled.review() && enabled.roles();
        assert !Observer.parse(opt.replace("\"review_enabled\":true", "\"review_enabled\":1")).review();
        System.out.println("PASS original fixture stays read-only by default, two explicit boolean opt-ins");

        var book = new SessionBook();
        var world = new Object();
        var owner = new Object();
        var body = new Object();
        var memory = book.access(world, id, body, owner, enabled, false);
        assert memory != null;
        assert book.access(world, id, body, owner, Observer.parse(opt), false) == memory;
        assert book.access(world, other, body, owner, enabled, false) != memory;
        assert book.access(new Object(), id, body, owner, enabled, false) != memory;
        assert book.access(world, UUID.randomUUID(), body, owner, enabled, false) == null;
        assert book.access(world, id, body, owner, plain, false) == null;
        assert book.access(world, id, body, owner, enabled, false) != memory;
        var changed = Observer.parse(opt.replace("example:area", "example:elsewhere"));
        var second = book.access(world, id, body, owner, enabled, false);
        assert book.access(world, id, body, owner, changed, false) != second;
        var third = book.access(world, id, body, owner, enabled, false);
        assert third != second;
        assert book.access(world, id, body, null, enabled, false) == null;
        assert book.access(world, id, body, owner, enabled, false) != third;
        var fourth = book.access(world, id, body, owner, enabled, false);
        assert book.access(world, id, body, owner, enabled, true) == null;
        assert book.access(world, id, body, owner, enabled, false) != fourth;
        var fifth = book.access(world, id, body, owner, enabled, false);
        assert book.access(world, id, body, new Object(), enabled, false) != fifth;
        assert book.access(world, id, new Object(), owner, enabled, false) != fifth;
        var sixth = book.access(world, id, body, owner, enabled, false);
        book.forget(world, id);
        assert book.access(world, id, body, owner, enabled, false) != sixth;
        System.out.println("PASS world, companion, settings, reconnect, body, replay and forget separate session data");
    }
}
