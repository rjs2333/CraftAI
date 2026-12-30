package ourscraft.trial;

import com.dwinovo.numen.entity.Companions;
import com.dwinovo.numen.entity.NumenPlayer;
import com.dwinovo.numen.mcp.server.McpConfig;
import com.dwinovo.numen.mcp.server.McpMode;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import net.minecraft.core.BlockPos;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import static ourscraft.trial.Trial.*;

/** Summon a real MineAI companion only in the throw-away world created by Trial. */
final class CompanionSetup {
    private CompanionSetup() {}

    static void enableLoopback() {
        var mode = McpMode.instance();
        try {
            int port;
            try (var socket = new ServerSocket(0, 1, InetAddress.getByName(McpConfig.LOOPBACK))) {
                port = socket.getLocalPort();
            }
            check(!mode.enabled(),"isolated MCP must start disabled");
            check(mode.applySettings(McpConfig.LOOPBACK, port, 20, mode.config().hiddenTools(), McpConfig.mintToken()),
                    "isolated loopback setup");
            check(mode.setEnabled(true) && !mode.config().lanExposed() && !mode.config().unguarded(),
                    "local guarded MCP");
        } catch (java.io.IOException ex) {
            throw new AssertionError("no isolated loopback port");
        }
    }

    static NumenPlayer prepare(ServerPlayer owner, BlockPos site, boolean approveStation) throws Exception {
        var level = owner.serverLevel();
        var server = level.getServer();
        var body = Companions.summon(server, owner.getUUID(), "FatFish", level, Vec3.atBottomCenterOf(site.west(2)));
        check(body != null && body.resolveOwnerPlayer() == owner, "MineAI companion belongs to test player");
        // MineAI chooses a safe spawn; stage the actors at a fixed distance for the actual selection ray.
        var stand = Vec3.atBottomCenterOf(site.west(2));
        body.teleportTo(stand.x, stand.y, stand.z);
        Companions.syncRosterToOwner(server, owner);
        if (!approveStation) return body;
        var station = site.south(3);
        var file = server.getWorldPath(LevelResource.ROOT).resolve("serverconfig/worksite-observer.json");
        Files.createDirectories(file.getParent());
        Files.writeString(file, """
                {"enabled":true, "isolated_fixture":true, "review_enabled":true,
                 "owner":"%s", "companions":["%s"], "dimension":"%s", "radius":6,
                 "sites":[{"block":"mekanism:enrichment_chamber", "kind":"station", "x":%d, "y":%d, "z":%d}]}
                """.formatted(owner.getUUID(), body.getUUID(), level.dimension().location(),
                station.getX(), station.getY(), station.getZ()), StandardOpenOption.CREATE_NEW);
        log("approved one test enrichment chamber at " + station.toShortString());
        return body;
    }

    static void connect(ServerPlayer owner, NumenPlayer body) throws Exception {
        log("selection ray distance=" + owner.distanceTo(body) + " feet=" + body.blockPosition().toShortString());
        owner.lookAt(EntityAnchorArgument.Anchor.EYES, body.getBoundingBox().getCenter());
        command(owner, "connect");
    }
}
