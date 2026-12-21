package longlong.worksite;

import longlong.worksite.WorkshopFeatures.Feature;

import com.dwinovo.numen.sdk.*;
import java.util.List;
import java.util.Optional;

/** Lua interface. Filters can only narrow the server-authorized history. */
public final class LedgerApi {
    private LedgerApi() {}

    public record Query(
            @Doc("Exact namespaced item ID, case-insensitive ID fragment, or * for all including observed empty containers.") String item,
            @Doc("Filter recorded coordinates by x,y,z (e.g. 1,64,0). Current read permission is checked for approved loaded locations.") @Omitted("search all authorized records") Optional<String> at,
            @Doc("Include up to four distinct recent snapshots per site. Never sum across revisions.") @Omitted("use only the latest observation per site") Optional<Boolean> history,
            @Doc("Maximum returned rows, 1 to 16.") @Omitted("return up to 8") Optional<Integer> limit,
            @Doc("Number of matching rows to skip, starting at zero.") @Omitted("start at zero") Optional<Integer> offset) {}

    public record LedgerHit(
            @Doc("Observed container block ID") String block, int x, int y, int z,
            @Doc("Item registry ID, blank only for observed empty local slots") String id,
            @Doc("Count in this block's local slots at that observation") long quantity,
            boolean observedEmpty, boolean truncated,
            @Doc("Whether this is the newest recorded snapshot of this site, even if older snapshots also match") boolean latest,
            long observedTick, long ageTicks,
            @Doc("At least 1200 game ticks old. All ages require verification.") boolean stale) {}

    public record LedgerResult(
            @Doc("matches, no_match, no_history, invalid_query, disabled, scope_unavailable or storage_error") String status,
            String dimension, String source, boolean requiresVerification,
            @Doc("At least one selected approved stock site lacks a complete usable latest snapshot, or no approved stock site matches the location") boolean incomplete,
            @Doc("Matching row count before pagination") int matched,
            @Doc("Exact ID only: latest recorded quantities across matching sites, before pagination. With incomplete=true a positive amount is partial; zero requires complete history of selected sites. -1 means unknown or not an exact ID.") long latestObservedTotal,
            @Doc("Next offset, or -1 at the end") int nextOffset,
            List<LedgerHit> hits) {}

    @Fn("Search the opt-in warehouse ledger for previously observed items and their locations, newest first.")
    @Example("return workshop.ledger.search(\"minecraft:iron_ingot\")")
    @Example("return workshop.ledger.search(\"iron\", {history=true, limit=4, offset=0})")
    @Example("return workshop.ledger.search(\"*\")")
    @Example("return workshop.ledger.search(\"*\", {at=\"1,64,0\"})")
    @Note("Historical local slots only. Present authorization is checked without updating the ledger; withheld locations are not returned. Verify nearby with workshop.survey.inspect before relying on past counts.")
    @Note("Use the returned next_offset to page the same search. Only the owner can enable ledger_enabled in the isolated workshop manifest.")
    @SeeAlso("workshop.survey.inspect")
    public static LedgerResult search(ServerCall call, Query args) {
        if (call.isReplay()) return error("scope_unavailable");
        var body = call.her();
        var settings = Observer.authorized(body, Feature.LEARNING);
        if (settings == null || !WorkshopConfig.enabled(Feature.MACHINES)) return error("scope_unavailable");
        if (!settings.ledgerEnabled()) return error("disabled");
        return Ledger.search(Observer.ledgerSession(body, settings), args, () -> Observer.measure(body, settings));
    }

    static LedgerResult error(String status) {
        return new LedgerResult(status,"","workshop.survey.inspect",true,true,0,-1,-1,List.of());
    }
}
