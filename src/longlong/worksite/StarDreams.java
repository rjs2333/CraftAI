package longlong.worksite;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StainedGlassBlock;
import net.minecraft.world.level.block.StainedGlassPaneBlock;
import static longlong.worksite.StarBook.Dream;

/** Her wish runs alongside tonight's plan. A site and the name of a home are the player's choices. */
final class StarDreams {
    private StarDreams() {}

    static void consider(ServerPlayer p, StarBook b) {
        var d = b.data.dream;
        if (!d.state.equals("new") || d.hidden || b.data.firsts.isEmpty() && b.data.history.isEmpty()) return;
        var rules = JournalMemory.rules(p);
        if (b.data.silent || !rules.automatic().contains(JournalMemory.Topic.WISH)) return;
        var shared = StarJournal.shareable(p, b.data);
        if (shared.isEmpty() && StarJournal.previous(p, b.data).isEmpty()) return;
        d.idea = shared.contains("line") || shared.contains("factory") ? "sea"
                : shared.contains("nether") ? "garden" : shared.contains("machine") ? "loft" : "sea";
        d.state = "offer";
        d.introduced = StarBook.day(p);
        b.changed();
        if (StarTrail.canSpeak(p, b) && mayMention(p, d))
            p.displayClientMessage(StarJournal.text("dream.invite", StarJournal.text("dream." + d.idea)), true);
    }

    static boolean mayMention(ServerPlayer p, Dream d) {
        return !d.hidden && !d.state.equals("new") && !d.state.equals("gone") && !d.state.equals("declined") && !d.state.equals("later")
                && JournalMemory.rules(p).mentioned().contains(JournalMemory.Topic.WISH);
    }

    static String act(ServerPlayer p, StarBook b, String op, String name) {
        var d = b.data.dream;
        switch (op) {
            case "hide" -> d.hidden = true;
            case "show" -> d.hidden = false;
            case "decline" -> {
                var retired = new Dream();
                retired.state = "declined";
                b.data.dream = retired;
            }
            case "forget" -> {
                String key = d.idea + ":" + d.introduced;
                Shore.forget(b, "dream:" + key);
                if (d.site != null) {
                    var home = java.util.List.of(key, d.site, d.fulfilled);
                    Shore.forget(b, ShoreFacts.revision("home", home));
                    Shore.forget(b, ShoreFacts.revision("garden", home));
                }
                var retired = new Dream();
                retired.state = "gone";
                b.data.dream = retired;
            }
            case "offer", "change" -> {
                var next = new Dream();
                next.idea = switch (d.idea) { case "sea" -> "garden"; case "garden" -> "loft"; default -> "sea"; };
                next.state = "offer";
                next.introduced = StarBook.day(p);
                b.data.dream = next;
            }
            case "yes" -> {
                if (d.hidden || !d.state.equals("offer") && !d.state.equals("later")) return "stale";
                d.state = "active";
            }
            case "later" -> {
                if (!d.state.equals("offer") && !d.state.equals("active")) return "stale";
                d.state = "later";
            }
            case "move" -> {
                if (!d.state.equals("active") || d.stage == 0) return "stale";
                d.site = null;
                d.stage = 0;
            }
            case "site" -> {
                if (!d.state.equals("active") || d.stage != 0) return "stale";
                if (!fits(p, d.idea)) return "need_" + d.idea;
                d.site = StarBook.Site.here(p);
                d.stage = 1;
            }
            case "check" -> {
                if (!d.state.equals("active") || d.stage != 1) return "stale";
                String issue = house(p, d);
                if (!issue.isEmpty()) return issue;
                d.stage = 2;
            }
            case "name" -> {
                if (!d.state.equals("active") && !d.state.equals("done") || d.stage < 2) return "stale";
                if (!AlbumBook.validTitle(name)) return "bad_name";
                if (!d.state.equals("done")) {
                    String issue = house(p, d);
                    if (!issue.isEmpty()) return issue;
                    d.fulfilled = StarBook.day(p);
                    d.state = "done";
                    d.stage = 3;
                }
                d.name = name;
            }
            case "keep" -> {
                if (!d.state.equals("done") || !d.site.near(p, 7)) return "home_far";
                var album = AlbumBook.get(p, true);
                var place = d.site.block();
                int page = album.add(AlbumBook.here(place), d.name, StarBook.day(p), p.level().getGameTime(),
                        false, place, null);
                if (page == 0) return "album_space";
                d.page = page;
                StarEvents.emit(p, "photo", "", 1);
            }
            default -> { return "stale"; }
        }
        b.changed();
        return "dream_" + op;
    }

    static boolean saved(ServerPlayer p, Dream d) {
        if (d.page == 0 || d.site == null || !d.site.world().equals(p.level().dimension().location().toString())) return false;
        var album = AlbumBook.get(p, false);
        var page = album == null ? null : album.find(d.page);
        return page != null && d.site.block().equals(page.place());
    }

    private static boolean fits(ServerPlayer p, String idea) {
        var level = p.serverLevel();
        var here = p.blockPosition();
        if (p.isInWater() || !p.onGround()) return false;
        if (idea.equals("loft")) return level.canSeeSky(here.above()) && here.getY() >= level.getSeaLevel() + 8;
        if (idea.equals("sea") && level.getBiome(here).is(BiomeTags.IS_OCEAN)) return true;
        int flowers = 0, water = 0;
        for (var pos : BlockPos.betweenClosed(here.offset(-6, -3, -6), here.offset(6, 2, 6))) {
            if (!level.hasChunkAt(pos)) continue;
            var state = level.getBlockState(pos);
            if (idea.equals("garden") && state.is(BlockTags.FLOWERS) && ++flowers >= 3) return true;
            if (idea.equals("sea") && state.getFluidState().is(FluidTags.WATER) && level.canSeeSky(pos.above())
                    && ++water >= 9) return true;
        }
        return false;
    }

    private static String house(ServerPlayer p, Dream dream) {
        if (dream.site == null || !dream.site.near(p, 7)) return "home_far";
        var center = dream.site.block();
        var level = p.serverLevel();
        boolean bed = false, door = false, window = false, lit = false;
        for (var pos : BlockPos.betweenClosed(center.offset(-5, -2, -5), center.offset(5, 5, 5))) {
            if (!level.hasChunkAt(pos)) continue;
            var state = level.getBlockState(pos);
            bed |= state.is(BlockTags.BEDS);
            door |= state.is(BlockTags.DOORS);
            window |= state.is(Blocks.GLASS) || state.is(Blocks.GLASS_PANE)
                    || state.getBlock() instanceof StainedGlassBlock || state.getBlock() instanceof StainedGlassPaneBlock;
            lit |= state.getLightEmission() >= 10;
        }
        return !bed ? "bed" : !door ? "door" : !window ? "window" : !lit ? "light" : "";
    }
}
