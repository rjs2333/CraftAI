package longlong.worksite;

import com.dwinovo.numen.entity.NumenPlayer;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.io.IOException;
import java.nio.file.*;
import java.time.Duration;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.regex.Pattern;

/** Trusted QA-only integrated-server host. Lua cannot construct a host, issue a permit or renew it. */
public final class LocatorNativeLifecycle {
    public enum Status { NOT_STARTED, WAITING, ACTIVE, WITHDRAWN, EXPIRED, IDENTITY_LOST, STOPPED, UNAVAILABLE }
    public record Probe(Status state,long generation,long nativeSamples) {}
    private static final String FILE="enrichment-locator-host-v1";
    private static final Pattern UUID_FIELD=Pattern.compile("[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}");
    private static final Pattern LINE=Pattern.compile("(?<world>locator-lua-[a-f0-9]{16}) (?<owner>[a-f0-9-]{36}) "
            +"(?<body>[a-f0-9-]{36}) (?<generation>[1-9][0-9]{0,8}) (?<seconds>[1-9][0-9]?)\n");
    record Permit(String world,UUID owner,UUID body,long generation,int seconds) {}

    private final Path game;
    private final String world;
    private IntegratedServer server;
    private NumenPlayer observedLogin;
    private Binding binding;
    private long consumed, totalLastSamples;
    private Status status=Status.NOT_STARTED;
    private Object resourceIdentity, recipeIdentity;
    private long publishedReload;

    private record Binding(Permit permit,Observer.Settings policy,NumenPlayer body,ServerLevel level,
                           MekanismEnrichmentHostBridge bridge,AutoCloseable lease,long began) {}

    /** Explicit isolated mode in the trusted QA mod entry; not the permit or the lease. */
    public LocatorNativeLifecycle(Path game,String world) {
        if (!Boolean.getBoolean("craftai.locator.lifecycle.qa") || !game.isAbsolute()
                || !world.matches("locator-lua-[a-f0-9]{16}") || !EnrichmentLocatorLua.enabled())
            throw new IllegalStateException("locator_lifecycle_disabled");
        this.game=game.normalize(); this.world=world;
        NeoForge.EVENT_BUS.addListener(this::started);
        NeoForge.EVENT_BUS.addListener(this::login);
        NeoForge.EVENT_BUS.addListener(this::logout);
        NeoForge.EVENT_BUS.addListener(this::tick);
        NeoForge.EVENT_BUS.addListener(this::stopping);
    }

    private void started(ServerStartedEvent event) {
        if (event.getServer() instanceof IntegratedServer integrated && exact(integrated) && server==null && status==Status.NOT_STARTED) {
            server=integrated;
            status=Status.WAITING;
        }
    }

    private void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof NumenPlayer body && server!=null && body.serverLevel().getServer()==server
                && exact(server) && server.isSameThread()) {
            // Only actual runtime login is trusted, not a UUID submitted by the Lua script.
            if (observedLogin!=null && observedLogin!=body && binding!=null) end(Status.IDENTITY_LOST);
            observedLogin=body;
        }
    }

    private void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (server==null || !server.isSameThread()) return;
        if (binding!=null && (event.getEntity()==binding.body
                || Objects.equals(event.getEntity().getUUID(),binding.permit.owner))) end(Status.IDENTITY_LOST);
        if (event.getEntity()==observedLogin) observedLogin=null;
    }

    private void stopping(ServerStoppingEvent event) {
        if (event.getServer()==server) {
            end(Status.STOPPED);
            observedLogin=null;
            server=null;
        }
    }

    private void tick(ServerTickEvent.Post event) {
        if (event.getServer()!=server || server==null || !server.isSameThread()) return;
        if (!exact(server)) { end(Status.IDENTITY_LOST); return; }
        observeRuntimeResources();
        if (binding!=null) {
            if (!identity(binding.permit,binding.body,binding.level)) { end(Status.IDENTITY_LOST); return; }
            if (!sameAuthority(binding.permit,binding.body,binding.policy)) { end(Status.WITHDRAWN); return; }
            if (elapsed(binding.began,System.nanoTime(),binding.permit.seconds)) { end(Status.EXPIRED); return; }
            return;
        }
        var permit=readPermit();
        var body=observedLogin;
        if (permit==null || body==null || !freshGeneration(consumed,permit.generation)
                || !identity(permit,body,server.overworld())) return;
        var policy=Observer.authorized(body);
        if (policy==null || !policy.bag() || !sameAuthority(permit,body,policy)) return;
        consumed=permit.generation; // single use even if the gate fails; no silent retry/renewal
        try {
            var bridge=new MekanismEnrichmentHostBridge(body,new MekanismEnrichmentHostBridge.Epochs(){
                @Override public OptionalLong authorization() {
                    return server!=null && sameAuthority(permit,body,policy) && identity(permit,body,server.overworld())
                            ? OptionalLong.of(permit.generation):OptionalLong.empty();
                }
                @Override public OptionalLong reload() {
                    if (server==null || !server.isSameThread() || !exact(server)
                            || body.serverLevel()!=server.overworld()) return OptionalLong.empty();
                    return observeRuntimeResources()?OptionalLong.of(publishedReload):OptionalLong.empty();
                }
            });
            // Only this trusted lifecycle handler can switch the real Lua route on for this body.
            long began=System.nanoTime();
            var lease=bridge.enableLua(Duration.ofSeconds(permit.seconds));
            binding=new Binding(permit,policy,body,body.serverLevel(),bridge,lease,began);
            status=Status.ACTIVE;
        } catch (RuntimeException refused) {
            status=Status.UNAVAILABLE;
        }
    }

    public Probe probe() {
        if (server!=null && !server.isSameThread()) throw new IllegalStateException("locator_lifecycle_thread");
        return new Probe(status,consumed,totalLastSamples+(binding==null?0:binding.bridge.samples()));
    }

    private boolean exact(IntegratedServer candidate) {
        return !candidate.isPublished() && candidate.getWorldPath(LevelResource.ROOT).normalize().equals(game.resolve("saves").resolve(world));
    }

    private boolean identity(Permit permit,NumenPlayer body,ServerLevel level) {
        return server!=null && server.isSameThread() && exact(server) && world.equals(permit.world)
                && body!=null && body==observedLogin && body.isAlive() && !body.isRemoved()
                && permit.body.equals(body.getUUID()) && body.serverLevel()==level && level==server.overworld()
                && server.getPlayerList().getPlayer(permit.body)==body
                && permit.owner.equals(body.getOwnerUuid()) && body.resolveOwnerPlayer()!=null
                && server.getPlayerList().getPlayer(permit.owner)==body.resolveOwnerPlayer()
                && body.resolveOwnerPlayer().serverLevel()==level;
    }
    private boolean sameAuthority(Permit permit,NumenPlayer body,Observer.Settings policy) {
        return permit.equals(readPermit()) && policy.equals(Observer.authorized(body));
    }
    private boolean observeRuntimeResources() {
        if (server==null || !server.isSameThread()) return false;
        var r=server.getResourceManager();
        var m=server.overworld().getRecipeManager();
        if (r==null || m==null) return false;
        if (resourceIdentity!=null && (resourceIdentity!=r || recipeIdentity!=m)) {
            if (publishedReload==Long.MAX_VALUE) return false;
            publishedReload++;
        }
        resourceIdentity=r; recipeIdentity=m;
        return true;
    }
    private void end(Status reason) {
        var old=binding;
        binding=null;
        if (old!=null) {
            totalLastSamples+=old.bridge.samples();
            try { old.lease.close(); } catch (Exception e) { status=Status.UNAVAILABLE; return; }
        }
        status=reason;
    }

    private Permit readPermit() {
        try {
            var root=game.resolve("saves").resolve(world);
            var dir=root.resolve("serverconfig");
            var file=dir.resolve(FILE);
            if (Files.isSymbolicLink(root) || Files.isSymbolicLink(dir) || Files.isSymbolicLink(file)
                    || !Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)) return null;
            try (var in=Files.newInputStream(file,StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS)) {
                byte[] raw=in.readNBytes(256);
                if (raw.length==0 || raw.length==256) return null;
                return parse(new String(raw,java.nio.charset.StandardCharsets.US_ASCII));
            }
        } catch (IOException|RuntimeException notEstablished) { return null; }
    }

    static Permit parse(String row) {
        var match=LINE.matcher(row);
        if (!match.matches() || !UUID_FIELD.matcher(match.group("owner")).matches()
                || !UUID_FIELD.matcher(match.group("body")).matches()) return null;
        UUID owner=UUID.fromString(match.group("owner")), body=UUID.fromString(match.group("body"));
        if (owner.equals(body) || owner.equals(new UUID(0,0)) || body.equals(new UUID(0,0))) return null;
        int seconds=Integer.parseInt(match.group("seconds"));
        if (seconds<1 || seconds>30) return null;
        return new Permit(match.group("world"),owner,body,Long.parseLong(match.group("generation")),seconds);
    }
    static boolean freshGeneration(long consumed,long requested) { return requested>consumed; }
    static boolean elapsed(long begin,long now,int seconds) {
        long distance=now-begin;
        return distance<0 || distance>=seconds*1_000_000_000L;
    }
}
