package longlong.worksite;

import net.minecraft.server.level.ServerPlayer;

/** The desktop sees validated counters and the current decision, not a path or container contents. */
final class BaseReport {
    private BaseReport() {}

    static void disconnect(ServerPlayer owner) {
        var b = BaseBook.find(owner);
        BaseIdeas.revoke(b);
        if (b != null && b.qq) {
            b.qq = false;
            b.revision = java.util.UUID.randomUUID();
            b.setDirty();
        }
    }

    static boolean permitted(BaseBook b, String source) {
        return "local".equals(source) || "qq".equals(source) && b != null && b.qq;
    }

    static String read(ServerPlayer owner, String source) {
        var b = BaseBook.find(owner);
        if (!permitted(b, source)) return "denied";
        if (b == null || b.grant == null) return "unset";
        String phase = b.open ? "open" : "paused";
        String order = b.requested == 0 ? "none" : b.cancelled ? "cancelled" :
                !b.pending() ? "verified" : b.delivered > 0 ? "partial" : "accepted";
        String path = b.road == null ? "none" : b.inspected ? "verified" : "pending";
        String reason = !b.open && !b.reason.equals("audit") ? "paused" : b.reason;
        return String.join("|", phase, b.revision.toString(), reason, b.product, Long.toString(b.sold),
                Long.toString(b.earnings), Integer.toString(b.keep(b.item())), Integer.toString(b.salesThisShift(owner)),
                Integer.toString(b.limit), order, Integer.toString(b.delivered), Integer.toString(b.requested),
                path, Integer.toString(b.lamps()), b.focus, Long.toString(b.serial));
    }

    static String pause(ServerPlayer owner, String source, String revision) {
        var b = BaseBook.find(owner);
        if (!permitted(b, source)) return "denied";
        if (b == null || !b.revision.toString().equals(revision)) return "changed";
        return BaseOperations.stop(owner) ? "stopped" : "paused";
    }
}
