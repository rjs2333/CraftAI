package ourscraft.trial;

import com.dwinovo.numen.mcp.server.McpMode;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import longlong.gamechat.Conversation;
import longlong.worksite.client.GameChatHttp;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import static ourscraft.trial.Trial.*;

/** Exercise the real, loopback-only MineAI service, with the matching World preview. */
final class BridgeStage implements Stage {
    private volatile boolean online, failed, stopped;
    private int phase;
    private static final String MESSAGE_ID = "ourstrial-continue";
    private GameChatHttp chat;
    private CompletableFuture<Conversation.Receipt> pending;
    private long cursor;
    private int requestedAt;

    private void enable() {
        try {
            CompanionSetup.enableLoopback();
            online = true;
        } catch (Exception | AssertionError e) {
            log("bridge startup failed: " + e.getClass().getSimpleName());
            failed = true;
        }
    }

    @Override public boolean tick(ServerPlayer owner, BlockPos site, Villager customer, int tick) throws Exception {
        check(!failed && !Files.exists(Path.of("bridge.failed")), "World preview reported a failure");
        if (tick == 0) {
            command(owner, "wish offer");
            command(owner, "journey plan high");
            open(owner, customer);
            Minecraft.getInstance().execute(this::enable);
        } else if (online && phase == 0) {
            Files.createFile(Path.of("bridge.ready"));
            phase++;
        } else if (phase == 1 && Files.exists(Path.of("bridge.read"))) {
            owner.closeContainer();
            command(owner, "journey prepare");
            Files.createFile(Path.of("bridge.closed"));
            phase++;
        } else if (phase == 2 && Files.exists(Path.of("bridge.verified"))) {
            command(owner, "journey cancel");
            command(owner, "wish accept frame");
            command(owner, "wish choose bee");
            command(owner, "wish pass bee");
            command(owner, "wish status");
            Files.createFile(Path.of("bridge.cancelled"));
            phase++;
        } else if (phase == 3 && Files.exists(Path.of("bridge.private"))) {
            int port = Integer.parseInt(Files.readString(Path.of("bridge.port")));
            check(port > 1024 && port <= 65535, "isolated private chat port");
            chat = new GameChatHttp(URI.create("http://127.0.0.1:" + port + GameChatHttp.DEFAULT_ROOT.getPath()));
            pending = chat.send(MESSAGE_ID, "大肥鱼，今晚我们一起玩什么呀？", null);
            phase++;
        } else if (phase == 4 && pending.isDone()) {
            var accepted = pending.join();
            check(accepted.id().equals(MESSAGE_ID) && accepted.cursor() != null && accepted.reply().isEmpty(),
                    "private input accepted once");
            cursor = accepted.cursor();
            Files.createFile(Path.of("bridge.sent"));
            phase++;
        } else if (phase == 5 && Files.exists(Path.of("bridge.reply"))) {
            pending = chat.poll(MESSAGE_ID);
            phase++;
        } else if (phase == 6 && pending.isDone()) {
            var reply = pending.join();
            check(reply.id().equals(MESSAGE_ID) && reply.cursor() == cursor
                    && reply.state() == Conversation.State.COMPLETED && reply.reply().contains("绿宝石")
                    && reply.reply().contains("愿望清单") && reply.reply().contains("看约定")
                    && !reply.reply().contains("蜜蜂") && !reply.reply().contains("/craftai") && !reply.reply().contains("/ourscraft")
                    && reply.progress().contains("craftai_activity: observed"), "private response and game receipt");
            check(suggestion("/craftai wish choose frame").equals("craftai wish choose frame"),
                    "the guide and chat resume the accepted wish without selecting it automatically");
            check(attempt(owner, "wish move frame") == 0, "a read must not silently change focus");
            log("PASS Java private chat → World → live game → same private conversation");
            var pos = site.south(6);
            owner.teleportTo(pos.getX()+.5, pos.getY(), pos.getZ()+.5);
            owner.serverLevel().setBlockAndUpdate(pos.east(2), Blocks.CHEST.defaultBlockState());
            owner.serverLevel().setBlockAndUpdate(pos.west(2), Blocks.BARREL.defaultBlockState());
            owner.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.PAPER));
            aim(owner, pos.east(2));
            command(owner, "base goods 24 3");
            aim(owner, pos.west(2));
            command(owner, "base till");
            var level = owner.serverLevel();
            var goods = (net.minecraft.world.Container)level.getBlockEntity(pos.east(2));
            goods.setItem(1, new ItemStack(Items.SUGAR_CANE, 12));
            level.setBlockAndUpdate(pos.north(2), Blocks.CRAFTING_TABLE.defaultBlockState());
            aim(owner, pos.north(2));
            command(owner, "base bench");
            command(owner, "base open");
            command(owner, "base order 3");
            level.setBlockAndUpdate(pos.south(2), Blocks.FURNACE.defaultBlockState());
            var furnace = (net.minecraft.world.Container)level.getBlockEntity(pos.south(2));
            furnace.setItem(0, new ItemStack(Items.COBBLESTONE));
            owner.getInventory().setItem(9, new ItemStack(Items.OAK_PLANKS, 32));
            owner.getInventory().setItem(10, new ItemStack(Items.COAL, 3));
            owner.getInventory().setItem(11, new ItemStack(Items.STICK, 3));
            aim(owner, pos.south(2));
            requestedAt = tick;
            phase++;
        } else if (phase == 7 && tick - requestedAt > 90) {
            Files.createFile(Path.of("bridge.station"));
            phase++;
        } else if (phase == 8 && Files.exists(Path.of("bridge.denied"))) {
            command(owner, "base ideas allow 1");
            check(attempt(owner, "base ideas allow 3") == 0, "no duplicate grants");
            command(owner, "base order 3");
            phase++;
        } else if (phase == 9 && heard("桌宠正忙")) {
            check(heard("额度还剩 1 次"), "busy response preserved budget");
            Files.createFile(Path.of("bridge.busy"));
            phase++;
        } else if (phase == 10 && Files.exists(Path.of("bridge.available"))) {
            command(owner, "base order 3");
            phase++;
        } else if (phase == 11 && heard("把这批纸留给旅人")) {
            photo("shop-idea");
            command(owner, "base ideas");
            command(owner, "base ideas allow 1");
            command(owner, "base order 3");
            requestedAt = tick;
            phase++;
        } else if (phase == 12 && tick - requestedAt > 150) {
            check(heard("这次进档还能问 0 次") && occurrences("把这批纸留给旅人") == 1,
                    "exactly one game suggestion despite two new receipts");
            check(occurrences("守店灵感 · 还能问 1 次") == 2, "both approvals verified pairing");
            Files.createFile(Path.of("bridge.cooldown"));
            phase++;
        } else if (phase == 13 && Files.exists(Path.of("bridge.repaired")) && heard("守店灵感已关闭")) {
            log("PASS live pairing changed, old budget revoked; no duplicate idea");
            command(owner, "base remote on");
            Files.createFile(Path.of("bridge.remote"));
            phase++;
        } else if (phase == 14 && Files.exists(Path.of("bridge.halted"))) {
            check(attempt(owner, "base order 1") == 0, "station cannot accept new orders after pause");
            command(owner, "base status");
            command(owner, "disconnect");
            Files.createFile(Path.of("bridge.unbound"));
            phase++;
        } else if (phase == 15 && Files.exists(Path.of("bridge.done"))) {
            Minecraft.getInstance().execute(() -> {
                stopped = McpMode.instance().setEnabled(false);
                failed = !stopped;
            });
            phase++;
        }
        return stopped;
    }
}
