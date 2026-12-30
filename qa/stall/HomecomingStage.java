package ourscraft.trial;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import static ourscraft.trial.LanternVillageShop.*;
import static ourscraft.trial.Trial.*;

/** One resident, one live shift and one inspection, from an unopened shop to a saved album page. */
final class HomecomingStage extends LanternVillageRun {
    private static final BlockPos DESK = GOODS.east().north(3);
    private static final String CAPTION = "松雪小铺的归家灯";
    private int phase, since, saleTick, waitingBids;
    private long inspection;
    private volatile boolean pending;
    private volatile String failure;

    // Include the two existing porch planks so the resident's real job site is within five blocks.
    HomecomingStage() { super(ROAD.north(2)); }

    @Override public boolean tick(ServerPlayer owner, BlockPos spawn, Villager unused, int tick) throws Exception {
        check(failure == null, "homecoming screen: " + failure);
        check(tick < 3970 && owner.isAlive(), "homecoming stalled on phase " + phase);
        if (pending) return false;
        int age = tick - since;
        var level = owner.serverLevel();
        switch (phase) {
            case 0 -> enterVillage(owner, unused);
            case 1 -> {
                if (!prepareVillage(level, tick, age)) return false;
                view(owner, GOODS.south(2), Vec3.atCenterOf(GOODS.above()), 52, false);
            }
            case 2 -> {
                if (age < 40 || age % 5 != 0) return false;
                check(tick < 2900, "no natural cartographer at the service window during work hours");
                if (!select(owner) || !atDesk()) return false;
                var visit = meetingPlace(owner);
                if (visit == null) return false;
                authorize(owner);
                // Look down the first tile from its north edge. The bench is immediately behind us.
                owner.teleportTo(road.getX() + .5, road.getY() + 1, road.getZ() + .34);
                markRoad(owner);
                command(owner, "story start");
                faceGuest(owner, visit);
                command(owner, "commission offer");
                command(owner, "commission accept 1");
                verifyPromise(owner);
                view(owner, GOODS.south(2), guest.getEyePosition().add(0, -.25, 0), 51, false);
            }
            case 3 -> {
                check(GOODS.closerToCenterThan(owner.position(), 12), "stay by the counter while booked");
                verifyUnspent(owner);
                if (age < 18) return false;
                if (age == 18) {
                    check(heard("第一幕 · 门上的铃铛") && heard("模组提议") && heard("已接下 #1"), "agreed before opening");
                    photo("homecoming-window");
                    String draft = suggestion("/ourscraft base depart 1 trade");
                    check(draft.equals("ourscraft base depart 1 trade") && occurrences("在货箱旁预约") == 2
                            && !heard("确认开店"), "both the story and the accepted commission suggest leaving first");
                    check(owner.getServer().getCommands().getDispatcher().execute(draft,
                            owner.createCommandSourceStack()) == 1, "submit the actual suggested trade reservation");
                    command(owner, "commission status");
                    log("PASS accepted commission offered the editable departure command, not immediate opening");
                }
                if (age == 38) showChat();
                if (age == 42) {
                    check(heard("只认出发后的新生意") && !heard("店铺正在营业"), "commission sees a booking, not an open shop");
                    command(owner, "base status");
                    command(owner, "story status");
                }
                if (age == 62) photo("homecoming-wait");
                // Count real opportunities: a cycle when the customer walked away proves nothing.
                int cycle = owner.getServer().getTickCount() % 40;
                if (cycle == 0 && bidReady(owner)) {
                    waitingBids++;
                    log("reserved at home: eligible bid " + waitingBids + ", age=" + age + ", no sale or crafting");
                }
                if (age < 98 || waitingBids < 2 || cycle != 39 || !bidReady(owner)) return false;
                verifyReservation(owner, age - 18);
                leaveForRidge(owner);
            }
            case 4 -> {
                if (observeShift(owner, tick)) {
                    owner.getServer().saveEverything(false, true, true);
                    var story = read(owner, "ourscraft_story");
                    check(story.getString("act").equals("SHIFT") && story.getString("route").equals("TRADE")
                            && story.getLong("after") == 0, "automatic trade route must precede the first receipt");
                    log("auto departure: SHIFT / TRADE anchored at 0 before the first receipt");
                    saleTick = tick;
                    level.setDayTime(12200);
                }
                if (sold && tick - saleTick == 45) photo("homecoming-ridge");
                if (!sold || lamps != 3 || tick - saleTick < 70 || age < 205) {
                    check(age < 650, "no full shift: sale=" + sold + ", lamps=" + lamps);
                    return false;
                }
                verify(level);
                check(attempt(owner, "base inspect") == 0, "no remote inspection");
                check(attempt(owner, "souvenir lamps") == 0, "no ticket from placement alone");
                showChat();
            }
            case 5 -> {
                if (age < 12) return false;
                check(heard("三盏灯亮了。先看约好的回执") && !heard("输入 /ourscraft base inspect 一起验收"),
                        "no premature invitation to inspect the path");
                check(!GOODS.closerToCenterThan(owner.position(), 16), "send the letter from the ridge");
                command(owner, "story status");
                command(owner, "story check");
            }
            case 6 -> {
                if (age == 20) {
                    check(heard("店里寄来新回执 #") && heard("村民那笔货款记在 #"), "trade letter before returning");
                    photo("homecoming-letter");
                }
                if (age < 40) return false;
                level.setDayTime(13200);
                view(owner, new BlockPos(142, 130, -512), new Vec3(145.5, 129.8, -522), 60, false);
            }
            case 7 -> {
                if (age == 42) photo("homecoming-lane");
                if (age < 63) return false;
                view(owner, new BlockPos(149, 128, -514), new Vec3(144.5, 130, -522), 70, false);
                showChat();
            }
            case 8 -> {
                if (age < 15) return false;
                verify(level);
                command(owner, "base inspect");
                command(owner, "base ledger");
            }
            case 9 -> {
                if (age == 20) {
                    check(heard("钱箱收到 1 颗绿宝石") && heard("为村路做了") && heard("七格通行"), "ledger");
                    photo("homecoming-ledger");
                }
                if (age < 39) return false;
                command(owner, "commission status");
                freshChat();
            }
            case 10 -> {
                if (age < 12) return false;
                // At night the cartographer may have left. The original workstation is visible through the hatch.
                var visit = atDesk() ? meetingPlace(owner) : null;
                if (visit != null) {
                    faceGuest(owner, visit);
                    command(owner, "commission deliver 1");
                } else {
                    move(owner, DESK.south(4));
                    aim(owner, DESK);
                    command(owner, "commission leave 1");
                }
                command(owner, "story check");
                verifyReceipts(owner);
                view(owner, new BlockPos(153, 128, -515), new Vec3(143.5, 130.9, -523), 54, false);
                var mc = Minecraft.getInstance();
                mc.execute(() -> mc.options.hideGui = false);
            }
            case 11 -> {
                if (age == 32) {
                    check(heard("模组感谢笺 #1") && heard("验收 B" + inspection) && heard("归途的三盏灯 · 迎客")
                            && heard("村路已验收 #" + inspection), "same inspection on the note and the ending");
                    photo("homecoming-thanks");
                }
                if (age < 52) return false;
                String link = suggestion("/craftai souvenir lamps");
                check(link.equals("craftai souvenir lamps"), "thank-you note links to the lamps ticket");
                command(owner, link.substring("craftai ".length()));
            }
            case 12 -> {
                if (age < 22) return false;
                screen("SouvenirScreen", s -> {
                    button(s, "souvenir.to_opening"); // The inspection, not the opening sale, is selected.
                    photo("homecoming-ticket");
                });
            }
            case 13 -> {
                if (age < 18) return false;
                screen("SouvenirScreen", s -> click(s, "souvenir.album"));
            }
            case 14 -> {
                if (age < 22) return false;
                screen("AlbumScreen", s -> {
                    click(s, "album.pick");
                    citation(s, "S1");
                    click(s, ">");
                    citation(s, "B" + inspection);
                    click(s, "album.collect");
                });
            }
            case 15 -> {
                if (age < 12) return false;
                screen("AlbumScreen", s -> {
                    var title = s.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                            .findFirst().orElseThrow();
                    title.setValue(CAPTION);
                    click(s, "album.save");
                });
            }
            case 16 -> {
                if (age < 20) return false;
                screen("AlbumScreen", s -> {
                    citation(s, "B" + inspection);
                    click(s, "album.cite");
                });
            }
            case 17 -> {
                if (age < 20) return false;
                screen("AlbumScreen", s -> {
                    button(s, "album.check");
                    photo("homecoming-album");
                });
            }
            case 18 -> {
                if (age < 20) return false;
                screen("AlbumScreen", Screen::onClose);
            }
            case 19 -> {
                owner.getServer().saveEverything(false, true, true);
                var pages = read(owner, "ourscraft_album").getList("pages", Tag.TAG_COMPOUND);
                check(pages.size() == 1 && pages.getCompound(0).getString("source").equals("B" + inspection)
                        && pages.getCompound(0).getString("title").equals(CAPTION), "saved the actual inspection");
                verify(level);
                log("PASS homecoming: native customer = commissioning resident, trade ending, thank-you note, "
                        + "ticket and saved album page B" + inspection);
                return true;
            }
            default -> throw new AssertionError("unknown homecoming phase " + phase);
        }
        since = tick;
        phase++;
        return false;
    }

    private boolean atDesk() {
        return guest.isAlive() && !guest.isSleeping() && !guest.isTrading() && guest.blockPosition().distSqr(DESK) <= 16
                && guest.blockPosition().distSqr(road) <= 25
                && guest.getBrain().getMemory(MemoryModuleType.JOB_SITE).filter(site -> site.pos().equals(DESK)).isPresent();
    }

    /** A free floor tile can still look straight into a doorpost. Check the sightline and the first
     * pickable entity from each candidate before moving the owner, both at acceptance and handover. */
    private BlockPos meetingPlace(ServerPlayer owner) {
        var level = owner.serverLevel();
        var target = guest.getEyePosition();
        BlockPos best = null;
        double nearest = owner.entityInteractionRange();
        for (var feet : BlockPos.betweenClosed(DESK.west(6).south(), DESK.south(2))) {
            var eyes = Vec3.atBottomCenterOf(feet).add(0, owner.getEyeHeight(), 0);
            double distance = eyes.distanceTo(target);
            if (distance > nearest || !level.isEmptyBlock(feet) || !level.isEmptyBlock(feet.above())) continue;
            var room = new AABB(feet).expandTowards(0, 1, 0);
            if (!level.getEntities(owner, room).isEmpty()) continue;
            if (level.clip(new ClipContext(eyes, target, ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, owner)).getType() != HitResult.Type.MISS) continue;
            if (level.clip(new ClipContext(eyes, target, ClipContext.Block.OUTLINE,
                    ClipContext.Fluid.NONE, owner)).getType() != HitResult.Type.MISS) continue;
            var hit = ProjectileUtil.getEntityHitResult(owner, eyes, target, new AABB(eyes, target).inflate(1),
                    e -> e.isPickable() && !e.isSpectator(), eyes.distanceToSqr(target));
            if (hit == null || hit.getEntity() != guest) continue;
            best = feet.immutable();
            nearest = distance;
        }
        return best;
    }

    private void faceGuest(ServerPlayer owner, BlockPos feet) {
        move(owner, feet);
        owner.lookAt(EntityAnchorArgument.Anchor.EYES, guest.getEyePosition());
        log("meeting at " + owner.position() + " facing cartographer at " + guest.position());
        check(owner.hasLineOfSight(guest) && owner.getEyePosition().distanceTo(guest.getEyePosition())
                <= owner.entityInteractionRange(), "face the original villager");
    }

    private static CompoundTag read(ServerPlayer owner, String book) throws Exception {
        var file = owner.getServer().getWorldPath(LevelResource.ROOT).resolve("data/" + book + "_" + owner.getUUID() + ".dat");
        return NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()).getCompound("data");
    }

    private void verifyPromise(ServerPlayer owner) throws Exception {
        owner.getServer().saveEverything(false, true, true);
        var order = read(owner, "ourscraft_commission").getCompound("current");
        var story = read(owner, "ourscraft_story");
        var shop = read(owner, "ourscraft_base");
        check(order.getUUID("villager").equals(guest.getUUID()) && order.getLong("pos") == DESK.asLong()
                && order.getLong("road") == road.asLong() && order.getLong("after") == 0, "same resident, desk and lane");
        check(story.getString("act").equals("DEPART") && story.getUUID("grant").equals(order.getUUID("grant"))
                && order.getUUID("grant").equals(shop.getUUID("grant")) && !shop.getBoolean("open")
                && shop.getLong("serial") == 0, "one unopened shop and no earlier receipts");
        log("promise: story + accepted commission share the unopened shop and the cartographer's own table");
    }

    private void verifyReservation(ServerPlayer owner, int age) throws Exception {
        owner.getServer().saveEverything(false, true, true);
        var story = read(owner, "ourscraft_story");
        var shop = read(owner, "ourscraft_base");
        check(story.getString("act").equals("DEPART") && !story.contains("route"),
                "no route activation while at home");
        check(shop.getLong("serial") == 0 && shop.getLong("sold") == 0 && shop.getLong("earnings") == 0
                && shop.getLong("produced") == 0 && shop.getInt("lampMask") == 0 && shop.getInt("limit") == 1,
                "no receipts, revenue, output or lamps before leaving");
        log("reserved trade: stayed " + age + " ticks through " + waitingBids + " eligible bids; "
                + "earnings=0, paper=" + (price + 3) + ", coal=1, stick=1, torches=0, lamps=0");
    }

    private void verifyReceipts(ServerPlayer owner) throws Exception {
        owner.getServer().saveEverything(false, true, true);
        var shop = read(owner, "craftai_shop").getCompound("products").getCompound("minecraft:paper");
        check(shop.getLong("sales") == 1 && shop.getInt("cost") == price && shop.getLong("earned") == 1
                && shop.getCompound("buyers").getBoolean(guest.getUUID().toString()), "the same villager paid the bid");
        var journal = read(owner, "ourscraft_base").getList("journal", Tag.TAG_COMPOUND);
        check(journal.size() == 6, "one trade, one batch, three placements and one inspection");
        var placed = new ArrayList<Long>();
        long trade = 0, made = 0;
        for (int i = 0; i < journal.size(); i++) {
            var row = journal.getCompound(i);
            long id = row.getLong("id");
            int count = row.getInt("quantity");
            check(row.getLong("day") == 1 && id == i + 1, "one day and continuous receipts");
            switch (row.getString("action")) {
                case "trade" -> {
                    check(count == price && row.getInt("earned") == 1 && row.getString("item").equals("minecraft:paper")
                            && row.getString("witness").equals("minecraft:cartographer"), "native paper receipt");
                    trade = id;
                }
                case "torches" -> { check(count == 4, "craft four"); made = id; }
                case "lamp" -> { check(count == 1 && made > 0, "place from that batch"); placed.add(id); }
                case "inspect" -> { check(count == 3 && placed.size() == 3, "inspect after placement"); inspection = id; }
                default -> throw new AssertionError("unexpected receipt " + row.getString("action"));
            }
        }
        var story = read(owner, "ourscraft_story");
        var commission = read(owner, "ourscraft_commission");
        var notes = commission.getList("notes", Tag.TAG_COMPOUND);
        check(trade > 0 && inspection > trade && story.getString("act").equals("DONE") && story.getString("route").equals("TRADE")
                && story.getLong("work") == trade && story.getLong("inspection") == inspection, "story links both receipts");
        var note = notes.getCompound(0);
        check(notes.size() == 1 && !commission.contains("current") && note.getInt("id") == 1
                && note.getLong("inspection") == inspection && note.getInt("dark") < 8 && note.getInt("light") >= 8
                && Arrays.equals(note.getLongArray("lamps"), placed.stream().mapToLong(Long::longValue).toArray()),
                "commission links all three placements and the same inspection");
        log("one ledger: trade B" + trade + ", craft B" + made + ", lamps " + placed + ", inspection B" + inspection
                + ", commission light " + note.getInt("dark") + " -> " + note.getInt("light"));
    }

    private void screen(String name, Consumer<Screen> action) {
        pending = true;
        var mc = Minecraft.getInstance();
        mc.execute(() -> {
            try {
                check(mc.screen != null && mc.screen.getClass().getSimpleName().equals(name), "expected " + name);
                action.accept(mc.screen);
            } catch (Throwable t) {
                failure = t.toString();
            } finally {
                pending = false;
            }
        });
    }

    private static AbstractButton button(Screen s, String key) {
        return s.children().stream().filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
                .filter(b -> b.visible && b.active && (b.getMessage().getString().equals(key)
                        || b.getMessage().getContents() instanceof TranslatableContents t
                        && t.getKey().equals("craftai.command." + key)))
                .findFirst().orElseThrow(() -> new AssertionError("missing " + key));
    }

    private static void click(Screen s, String key) {
        var b = button(s, key);
        check(s.mouseClicked(b.getX() + b.getWidth() / 2., b.getY() + b.getHeight() / 2., 0), "click " + key);
    }

    private static void citation(Screen s, String code) {
        var label = (TranslatableContents)button(s, "album.cite").getMessage().getContents();
        check(label.getArgs()[0].equals(code), "album source " + code + " but found " + label.getArgs()[0]);
    }
}
