package longlong.worksite;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;

/** Evidence held on the logical server only, never serialized into a page, item or link. */
record JournalSubject(BlockState block, BlockEntity tile, Entity person, CrewRound.Offer offer,
                      BlockPos position, UUID baseRevision, long siteVersion, long order,
                      StoryBook.Act act, StoryBook.Route route, boolean paused, Proof proof,
                      String companion, ShopCounter counter, boolean creative,
                      JournalMemory.DeletionTarget deletion, Lesson lesson, CommissionBook.Order commission,
                      boolean sameTill, long shift, Stall stall) {
    record Stall(String item, int keep, BaseBook.ReducedFloor reduction, boolean open) {}
    enum Proof { UNAVAILABLE, MISSING, READY }

    // A receipt arriving during an early-submission warning must not silently turn it into a letter.
    private static Proof proof(ServerPlayer owner, StoryBook story, BaseBook base) {
        if (story == null || !story.sameShop(base) || story.paused || story.failure != StoryBook.Failure.NONE
                || story.act != StoryBook.Act.SHIFT && story.act != StoryBook.Act.HOME) return Proof.UNAVAILABLE;
        var handoff = story.act == StoryBook.Act.SHIFT && story.route == StoryBook.Route.CREW
                ? CrewBook.latest(owner) : null;
        return story.evidence(base, handoff) > 0 ? Proof.READY : Proof.MISSING;
    }

    boolean early() { return proof == Proof.MISSING; }

    private static Stall stall(ServerPlayer owner, String route, BaseBook base, JournalAction.Target target) {
        boolean hand = route.startsWith("shop hand ");
        if (!hand && !route.startsWith("shop open ")) return null;
        var words = route.split(" ");
        String item = hand ? BuiltInRegistries.ITEM.getKey(owner.getMainHandItem().getItem()).toString()
                : ResourceLocation.parse(words[2]).toString();
        int keep = Integer.parseInt(words[words.length - 1]);
        if (base == null || !target.block().equals(base.goods) || !ShopCounter.authorized(owner)
                || BaseOperations.sharedBase(owner, ShopCounter.aimed(owner)) == null)
            return new Stall(item, keep, null, false);
        int effective = item.equals(base.product) ? Math.max(base.reserve, keep) : keep;
        return new Stall(item, effective, base.reducedFloor(item, keep), base.open);
    }
    /** Page numbers may be reused. Equality of two lessons' text does not make them the same lesson. */
    private record Lesson(SkillNotebookData.Page original) {
        @Override public boolean equals(Object other) { return other instanceof Lesson lesson && lesson.original == original; }
        @Override public int hashCode() { return System.identityHashCode(original); }
    }

    private static Lesson lesson(ServerPlayer owner, String path) {
        if (!path.startsWith("skill ") || !WorkshopConfig.enabled(WorkshopFeatures.Feature.LEARNING)
                || !WorkshopConfig.enabled(WorkshopFeatures.Feature.MACHINES)) return null;
        var fields = path.split(" ", 4);
        if (fields.length < 3 || !fields[2].matches("[0-9]{1,2}") || fields[1].equals("import")) return null;
        var book = SkillNotebookData.peek(owner);
        var page = book == null ? null : book.get(Integer.parseInt(fields[2]));
        return page == null ? null : new Lesson(page);
    }

    Component lessonTitle() {
        if (lesson == null) return null;
        var page = lesson.original;
        return JournalAction.text("lesson", page.number(), SkillNotebook.task(page.task()),
                page.demo().face().block(), page.exceptions().size());
    }
    static JournalSubject read(ServerPlayer owner, JournalAction.Request request) {
        String path = request.route();
        var level = owner.serverLevel();
        var target = request.target();
        Entity entity = null;
        BlockState block = null;
        BlockEntity tile = null;
        CrewRound.Offer quote = null;
        switch (JournalAction.aim(path)) {
            case BLOCK -> {
                if (target == null || target.block() == null || owner.getDirection() != target.forward()) return null;
                var pos = target.block();
                if (!owner.canInteractWithBlock(pos, 0) || level.isOutsideBuildHeight(pos)
                        || !level.getWorldBorder().isWithinBounds(pos)) return null;
                var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
                if (chunk == null) return null;
                var eye = owner.getEyePosition();
                var end = eye.add(owner.getViewVector(1).scale(Math.min(6, owner.blockInteractionRange())));
                var hit = level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, owner));
                if (hit.getType() != HitResult.Type.BLOCK || !pos.equals(hit.getBlockPos())
                        || target.face() != hit.getDirection() || Crew.aimed(owner) != null) return null;
                block = chunk.getBlockState(pos);
                tile = chunk.getBlockEntities().get(pos);
                if (block.hasBlockEntity() && (tile == null || tile.isRemoved())) return null;
            }
            case ENTITY -> {
                if (target == null || target.entity() == null) return null;
                entity = Crew.aimed(owner);
                if (entity == null || !entity.isAlive() || !target.entity().equals(entity.getUUID())) return null;
                if (path.startsWith("crew invite") && entity instanceof Villager buyer && Crew.enabled(owner)
                        && !buyer.isBaby() && !buyer.isSleeping() && !buyer.isTrading()) {
                    int row = 0;
                    if (path.startsWith("crew invite ")) {
                        try { row = Integer.parseInt(path.substring("crew invite ".length())); }
                        catch (NumberFormatException invalid) { return null; }
                    }
                    quote = CrewOrder.choose(owner, buyer, row);
                }
            }
            case NONE -> { }
        }
        boolean shop = path.startsWith("base ") || path.startsWith("shop ") || path.startsWith("story ")
                || path.startsWith("commission ") || path.startsWith("paper ");
        var base = shop ? BaseBook.find(owner) : null;
        var story = shop ? StoryBook.get(owner, false) : null;
        var stall = shop ? ShopBook.existing(owner) : null;
        boolean sameTill = path.equals("base till") && BaseOperations.sameTill(owner, base, target.block());
        boolean siteChange = path.equals("base revoke") || path.equals("base road")
                || path.equals("base till") && !sameTill;
        var requests = siteChange || path.startsWith("commission ") ? CommissionBook.get(owner, false) : null;
        var order = requests == null ? null : requests.current();
        if (siteChange && order != null && (!order.road().matches(base)
                || order.left(level.getServer().overworld().getGameTime()) == 0)) order = null;
        boolean opening = path.equals("base open") || path.startsWith("base open ") || path.startsWith("base depart ");
        boolean pairing = path.startsWith("allow-") || path.equals("disconnect")
                || path.equals("connect") || path.startsWith("base ideas allow") || path.equals("base remote on");
        String scope = pairing ? DesktopScopeApi.togetherScope(level.getServer(), owner.getUUID()) : null;
        boolean here = path.startsWith("journey ") || path.startsWith("wish ") || path.equals("base inspect");
        Proof proof = path.equals("story check") ? proof(owner, story, base) : Proof.UNAVAILABLE;
        return new JournalSubject(block, tile, entity, quote, here ? owner.blockPosition() : null,
                base == null ? null : base.reviewRevision, base == null ? 0 : base.siteVersion,
                base == null ? 0 : base.orderNumber, story == null ? null : story.act,
                story == null ? null : story.route, story != null && story.paused, proof,
                scope, stall == null ? null : stall.counter(), owner.isCreative(),
                path.startsWith("journey forget ") ? JournalMemory.deletionTarget(owner, path) : null,
                lesson(owner, path), order, sameTill, opening ? BaseBook.currentShift(owner) : -1,
                stall(owner, path, base, target));
    }
}
