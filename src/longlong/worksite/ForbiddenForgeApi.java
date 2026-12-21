package longlong.worksite;

import longlong.worksite.WorkshopFeatures.Feature;

import com.dwinovo.numen.sdk.Doc;
import com.dwinovo.numen.sdk.Example;
import com.dwinovo.numen.sdk.Fn;
import com.dwinovo.numen.sdk.Note;
import com.dwinovo.numen.sdk.Omitted;
import com.dwinovo.numen.sdk.ServerCall;
import java.lang.reflect.InvocationTargetException;
import java.util.Optional;
import java.util.function.IntSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModInfo;

/** Read-only snapshot of one exact authorized original Hephaestus Forge on the logical server. */
public final class ForbiddenForgeApi {
    private static final String MOD = "forbidden_arcanus";
    private static final String PREFIX = MOD + ":hephaestus_forge_tier_";
    private static final String FA = "com.stal111.forbidden_arcanus.";
    private static final String FORGE = "common.block.entity.forge.";
    private static final String RITUAL = FORGE+"ritual.";
    private static final long MAX_TICK = 9_007_199_254_740_991L;
    private static final Essences UNKNOWN = new Essences(-1,-1,-1,-1);

    private ForbiddenForgeApi() {}

    public record Query(@Doc("X of exactly one visible, owner-approved original forge.") int x,
                        @Doc("Y of the forge.") int y,
                        @Doc("Z of the forge.") int z,
                        @Doc("Optional exact ID to read in the native ritual registry; separate from current ritual.")
                        @Omitted("do not fetch an extra declaration") Optional<String> ritual_id) {}
    public record Essences(@Doc("Native Aureal amount, or -1 unknown.") int aureal,
                           @Doc("Native Souls amount, or -1 unknown.") int souls,
                           @Doc("Native Forbidden Arcanus Blood essence; not an EvilCraft fluid amount.") int blood,
                           @Doc("Native Experience essence, not the player's experience.") int experience) {
        boolean known() { return aureal >= 0 && souls >= 0 && blood >= 0 && experience >= 0; }
    }
    public record Declaration(@Doc("declared, not_found, not_requested, invalid_id or unknown.") String status,
                              @Doc("Exact native ritual ID when known and authorized.") String id,
                              @Doc("Native base ritual essence amounts; not adjusted by enhancers.") Essences base_essences,
                              @Doc("Native predicate's tier, or -1 unknown.") int tier,
                              @Doc("exact, minimum or unknown.") String tier_rule,
                              @Doc("Declared duration in game ticks, or -1 unknown.") int duration_ticks) {}
    public record Current(@Doc("running, candidate, idle or unknown; candidate does not start a ritual.") String state,
                          @Doc("Raw running counter in game ticks; -1 when not running or unavailable.") int elapsed_ticks,
                          @Doc("The current ritual's own declaration only, not the optional requested ritual.")
                          Declaration declaration) {}
    public record Snapshot(@Doc("observed, partial, unavailable, mod_unavailable, version_unsupported, adapter_unavailable.")
                           String status,
                           @Doc("Actual original forge block ID, or empty if withheld.") String block,
                           @Doc("Actual native tier, 1–5 or -1 unknown.") int tier,
                           @Doc("activated, not_activated or unknown from the native block; not a geometry rescan.")
                           String structure,
                           @Doc("Live stored values on this forge; zero is an actual reading.") Essences stored,
                           @Doc("Declared capacity of this native tier, separate from contents.")
                           Essences tier_capacity,
                           @Doc("Actual native runtime status; not inferred from a recipe or target.") Current current,
                           @Doc("Independent exact loaded declaration requested by ID.") Declaration requested,
                           @Doc("read_only.") String write_policy,
                           @Doc("Logical server observation tick, or -1 unknown.") long tick) {}

    @Fn("Read a nearby exact original Hephaestus Forge and optionally a named native ritual declaration.")
    @Example("return workshop.forbidden_forge.inspect(12, 64, -8, {ritual_id='forbidden_arcanus:upgrade_tier_5'})")
    @Note("Forbidden and Arcanus 2.6.2 for MC 1.21.1. No ritual starts, owner UUIDs, or item writes.")
    @Note("Current stock, native current/candidate ritual, base declaration, and tier capacity are distinct. A candidate or base cost does not promise execution or effective enhancer-adjusted consumption.")
    public static Snapshot inspect(ServerCall call, Query query) {
        if (call == null || query == null || call.isReplay()) return withheld("unavailable");
        var body=call.her();
        if(body==null) return withheld("unavailable");
        var level=body.serverLevel();
        if(!level.getServer().isSameThread()) return withheld("unavailable");
        var settings=Observer.authorized(body, Feature.MACHINES);
        if(settings==null)return withheld("unavailable");
        var mod=ModList.get().getModContainerById(MOD);
        if(mod.isEmpty())return withheld("mod_unavailable");

        var cell=new Policy.Cell(query.x(),query.y(),query.z());
        String expected=null;
        for(var site:settings.scope().approved()) {
            if(site.kind()!=Policy.Kind.STATION || !site.at().equals(cell)) continue;
            if(expected!=null || expectedTier(site.expectedBlock())<1)return withheld("unavailable");
            expected=site.expectedBlock();
        }
        if(expected==null || !Observer.visibleStation(body,settings,cell,expected)) return withheld("unavailable");

        try {
            var version=IModInfo.class.getMethod("getVersion").invoke(mod.get().getModInfo());
            if(version==null || !"2.6.2".equals(version.toString())) return withheld("version_unsupported");
            var pos=new BlockPos(query.x(),query.y(),query.z());
            var tile=level.getBlockEntity(pos);
            if(tile==null || tile.isRemoved() || tile.getLevel()!=level || !tile.getBlockPos().equals(pos))
                return withheld("unavailable");
            return nativeRead(level,tile,expected,query.ritual_id()==null ? Optional.empty() : query.ritual_id());
        } catch(ReflectiveOperationException | RuntimeException | LinkageError problem) {
            if(problem instanceof InvocationTargetException callFailed && callFailed.getCause() instanceof Error fatal
                    && !(fatal instanceof LinkageError)) throw fatal;
            return withheld("adapter_unavailable");
        }
    }

    private static Class<?> fa(String name) throws ClassNotFoundException {
        return Class.forName(FA+name,false,ForbiddenForgeApi.class.getClassLoader());
    }

    static Snapshot nativeRead(ServerLevel level,BlockEntity tile,String expected,Optional<String> requestedId)
            throws ReflectiveOperationException {
        var forge=fa(FORGE+"HephaestusForgeBlockEntity");
        var block=fa("common.block.HephaestusForgeBlock");
        var state=tile.getBlockState();
        if(!forge.isInstance(tile) || !block.isInstance(state.getBlock()))return withheld("unavailable");
        var active=(BooleanProperty)block.getField("ACTIVATED").get(null);
        if(!state.hasProperty(active)) return withheld("adapter_unavailable");
        var tier=block.getMethod("getLevel").invoke(state.getBlock());
        int actual=((IntSupplier)tier).getAsInt();
        if(actual!=expectedTier(expected))return withheld("adapter_unavailable");
        var cap=essences(tier.getClass().getMethod("getMaxEssences").invoke(tier));
        var stored=essences(forge.getMethod("getEssences").invoke(tile));
        var mgr=forge.getMethod("getRitualManager").invoke(tile);
        var api=fa(RITUAL+"RitualManager");
        Current current;
        if (Boolean.TRUE.equals(api.getMethod("isRitualActive").invoke(mgr))) {
            // Public manager serialization into a new in-memory tag only; never return stored actor UUID or raw NBT.
            var tag=(CompoundTag)api.getMethod("save",CompoundTag.class,HolderLookup.Provider.class)
                    .invoke(mgr,new CompoundTag(),level.registryAccess());
            var activeTag=tag.getCompound((String)api.getField("TAG_ACTIVE_RITUAL").get(null));
            var id=activeTag.contains("ritual",Tag.TAG_STRING) ? ResourceLocation.tryParse(activeTag.getString("ritual")) : null;
            var elapsed=activeTag.contains("counter",Tag.TAG_INT) ? activeTag.getInt("counter") : -1;
            current=new Current("running",Math.max(-1,elapsed),id==null ? declaration("unknown")
                    : findDeclaration(level,id).orElse(new Declaration("unknown",id.toString(),UNKNOWN,-1,"unknown",-1)));
        } else if (state.getValue(active)) {
            var candidate=(Optional<?>)api.getMethod("getValidRitual").invoke(mgr);
            if(candidate.orElse(null) instanceof Holder<?> holder) {
                var id=holder.unwrapKey().map(k->k.location().toString()).orElse("");
                current=new Current("candidate",-1,id.isEmpty() ? declaration("unknown") : nativeDeclaration(holder.value(),id));
            } else current=new Current("idle",-1,declaration("not_requested"));
        } else current=new Current("idle",-1,declaration("not_requested"));

        var request=declaration("not_requested");
        if (requestedId.isPresent()) {
            var id=parseId(requestedId.get());
            request=id==null ? declaration("invalid_id")
                    : findDeclaration(level,id).orElse(new Declaration("not_found",id.toString(),UNKNOWN,-1,"unknown",-1));
        }
        return project(expected,actual,state.getValue(active),stored,cap,current,request,level.getGameTime());
    }

    private static ResourceLocation parseId(String text) {
        return text.length()<=140 && Policy.registryId(text) ? ResourceLocation.tryParse(text) : null;
    }

    @SuppressWarnings("unchecked")
    private static Optional<Declaration> findDeclaration(ServerLevel level,ResourceLocation id)
            throws ReflectiveOperationException {
        var type=(ResourceKey<? extends Registry<Object>>)fa("core.registry.FARegistries").getField("RITUAL").get(null);
        var lookup=level.registryAccess().lookup(type);
        if(lookup.isEmpty())return Optional.of(declaration("unknown"));
        var found=lookup.get().get(ResourceKey.create(type,id));
        return found.isPresent()?Optional.of(nativeDeclaration(found.get().value(),id.toString())):Optional.empty();
    }

    private static Declaration nativeDeclaration(Object ritual,String id) throws ReflectiveOperationException {
        var nativeRitual=fa(RITUAL+"Ritual");
        var nativeRequirements=fa(RITUAL+"RitualRequirements");
        var predicate=fa(FORGE+"TierPredicate");
        var requirements=nativeRitual.getMethod("requirements").invoke(ritual);
        var tier=nativeRequirements.getMethod("tier").invoke(requirements);
        var base=essences(nativeRequirements.getMethod("essences").invoke(requirements));
        return declared(id,base,(Integer)predicate.getMethod("tier").invoke(tier),
                (Boolean)predicate.getMethod("matchExact").invoke(tier),
                (Integer)nativeRitual.getMethod("duration").invoke(ritual));
    }

    private static Essences essences(Object raw) throws ReflectiveOperationException {
        var type=fa(FORGE+"essence.EssencesDefinition");
        if(!type.isInstance(raw))return UNKNOWN;
        return new Essences((Integer)type.getMethod("aureal").invoke(raw),(Integer)type.getMethod("souls").invoke(raw),
                (Integer)type.getMethod("blood").invoke(raw),(Integer)type.getMethod("experience").invoke(raw));
    }

    static int expectedTier(String id) {
        if(id==null || !id.startsWith(PREFIX) || id.length()!=PREFIX.length()+1)return -1;
        int value=id.charAt(PREFIX.length())-'0';
        return value>=1 && value<=5 ? value : -1;
    }
    static Declaration declared(String id,Essences amounts,int tier,boolean exact,int duration) {
        if(!Policy.registryId(id) || amounts==null || !amounts.known() || tier<1 || duration<=0)
            return declaration("unknown");
        return new Declaration("declared",id,amounts,tier,exact?"exact":"minimum",duration);
    }
    static Declaration declaration(String state) {
        return new Declaration(state,"",UNKNOWN,-1,"unknown",-1);
    }
    static Snapshot project(String block,int tier,boolean active,Essences stored,Essences cap,
                            Current current,Declaration requested,long tick) {
        if(tier<1 || tier!=expectedTier(block) || tick<0 || tick>MAX_TICK)
            return withheld("adapter_unavailable");
        if(stored==null || !stored.known())stored=UNKNOWN;
        if(cap==null || !cap.known())cap=UNKNOWN;
        boolean partial=stored==UNKNOWN || cap==UNKNOWN
                || "running".equals(current.state()) && (current.elapsed_ticks()<0 || !"declared".equals(current.declaration().status()))
                || "candidate".equals(current.state()) && !"declared".equals(current.declaration().status());
        return new Snapshot(partial?"partial":"observed",block,tier,active?"activated":"not_activated",
                stored,cap,current,requested,"read_only",tick);
    }
    static Snapshot withheld(String status) {
        return new Snapshot(status,"",-1,"unknown",UNKNOWN,UNKNOWN,new Current("unknown",-1,declaration("unknown")),
                declaration("unknown"),"read_only",-1);
    }
}
