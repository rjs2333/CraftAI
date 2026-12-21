package longlong.worksite;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

/** Offline authoring host. Never accepts arbitrary Lua, arbitrary API names, code or paths from a model. */
final class MachineSkillForge {
    static final String PROBE = "numen.scan.block", ORB = "workshop.powah.orb",
            PRESSURE = "workshop.pneumatic.pressure_recipe";
    static final String ORB_BLOCK = "powah:energizing_orb", VALVE = "pneumaticcraft:pressure_chamber_valve";
    static final int MAX_TARGET = 1_000_000;

    enum Want { RECIPE, ITEM, AMOUNT, BATCHES, ENERGY_LEFT, REQUIRED_BAR, FACING, LIVE_BAR, ACTUALLY_PRODUCED }
    enum Basis { MATCHED_STATION, RECIPE_DECLARATION, BLOCKSTATE }
    enum Level { SDK_FIXTURE, ISOLATED_GAME }
    record Pos(int x, int y, int z) {
        Pos { require(Math.abs((long)x)<=29_999_984 && Math.abs((long)z)<=29_999_984 && y>=-2048 && y<=2047, "invalid_target"); }
    }
    // Constructed only on the trusted side. Replace this object on owner/world/lease/recipe-index change.
    record Lease(String contract, Pos pos, boolean isolated, boolean active, boolean exactCellVisibleLoaded, Set<String> permitted, Set<String> installed) {
        Lease { require(contract!=null && !contract.isBlank() && pos!=null,"invalid_host_scope");
            permitted=Set.copyOf(permitted); installed=Set.copyOf(installed); }
    }
    // A currently observed recipe identity, *not* an item ID, a mod-level alias or a remembered example.
    record RecipeRef(Lease lease, String value, long tick) {}
    record Sight(Lease lease, String block, long tick) {}
    record Goal(Set<Want> answers) {
        Goal { answers=Set.copyOf(answers); require(!answers.isEmpty(),"empty_goal"); }
    }
    record Spec(String tool, String block, Basis basis, Set<Want> gives, boolean needsExactRecipe) {}
    static final List<Spec> SPECS=List.of(
        new Spec(ORB,ORB_BLOCK,Basis.MATCHED_STATION,Set.of(Want.RECIPE,Want.ITEM,Want.AMOUNT,Want.ENERGY_LEFT),false),
        new Spec(PRESSURE,VALVE,Basis.RECIPE_DECLARATION,Set.of(Want.RECIPE,Want.ITEM,Want.AMOUNT,Want.REQUIRED_BAR),true),
        new Spec(PROBE,"*",Basis.BLOCKSTATE,Set.of(Want.FACING),false)
    );
    static final class Stop extends RuntimeException { Stop(String reason){super(reason);} }
    static void require(boolean b,String reason){ if(!b) throw new Stop(reason); }
    static boolean id(String s){return s!=null && s.length()<=192 && s.matches("[a-z0-9_.-]+:[a-z0-9_./-]+");}
    static void fresh(long then,long now){require(then>=0 && now>=then && now<=9_007_199_254_740_991L && now-then<=10,"stale_observation");}
    static void guard(Lease lease,String function) {
        require(lease!=null && lease.active() && lease.isolated(),"scope_unavailable");
        require(lease.exactCellVisibleLoaded(),"cell_not_visible_loaded");
        require(lease.installed().contains(function),"native_not_registered");
        require(lease.permitted().contains(function),"not_authorized");
    }

    // Read exactly one already-authorized cell; no scans, storage, world lookup or arbitrary coordinates from the model.
    static String probeLua(Lease lease) {
        guard(lease,PROBE);
        return """
            local p=numen.scan.block({x=%d,y=%d,z=%d})
            if not p.in_reach or not p.pos then return {status='target_unavailable'} end
            return {status='seen',block=p.name,x=p.pos.x,y=p.pos.y,z=p.pos.z}
            """.formatted(lease.pos().x(),lease.pos().y(),lease.pos().z());
    }
    // Receipts must come from this actual invocation, never from player chat, a model or machine text.
    static Sight parseSight(Lease lease, Map<?,?> nativeResult, long tick) {
        guard(lease,PROBE);
        var p=lease.pos();
        require("seen".equals(nativeResult.get("status")) && sameNumber(nativeResult.get("x"),p.x()) &&
                sameNumber(nativeResult.get("y"),p.y()) && sameNumber(nativeResult.get("z"),p.z()) &&
                nativeResult.get("block") instanceof String s && id(s) && tick>=0,"target_not_observed");
        return new Sight(lease,(String)nativeResult.get("block"),tick);
    }
    static boolean sameNumber(Object n,int v){return n instanceof Number number && number.doubleValue()==v;}
    static void checkSight(Sight s, Lease current, long now) {
        guard(current,PROBE);
        require(s!=null && s.lease()==current,"target_or_lease_changed");
        fresh(s.tick(),now);
    }

    /** One authoring plan is independent of coordinates, recipe ID, input quantity and past output. */
    static final class Draft {
        final Spec spec; final Goal goal; final String contract, block, digest;
        private Draft(Spec a, Goal g, String c, String observedBlock){
            spec=a;goal=g;contract=c;block=observedBlock;
            digest=hash("forge-v1\n"+c+"\n"+block+"\n"+probeTemplate()+"\n"+body(this));
        }
        private static String probeTemplate(){
            return probeLua(new Lease("generic",new Pos(0,0,0),true,true,true,Set.of(PROBE),Set.of(PROBE)));
        }
    }
    // Deterministic reachability over installed read capabilities and one bounded arithmetic transform.
    // The request contains facts to answer, never a recipe, function name or action sequence.
    static Draft author(Goal goal,Sight sight,Lease current,long now) {
        checkSight(sight,current,now);
        for(var s:SPECS){
            if(!s.block().equals("*") && !s.block().equals(sight.block())) continue;
            var reachable=EnumSet.copyOf(s.gives());
            if(reachable.contains(Want.AMOUNT)) reachable.add(Want.BATCHES);
            if(!reachable.containsAll(goal.answers())) continue;
            guard(current,s.tool());
            return new Draft(s,goal,current.contract(),sight.block());
        }
        throw new Stop("need_native_capability");
    }

    static String bind(Draft d, Sight sight, Lease current, long now, int target, RecipeRef ref) {
        checkSight(sight,current,now);
        require(d.contract.equals(current.contract()) && d.block.equals(sight.block()),"relearn_contract_or_machine");
        guard(current,d.spec.tool());
        if(d.goal.answers().contains(Want.BATCHES))require(target>=1 && target<=MAX_TARGET,"invalid_target_count");
        String recipe="";
        if(d.spec.needsExactRecipe()){
            require(ref!=null && ref.lease()==current && id(ref.value()),"need_current_recipe_id");
            fresh(ref.tick(),now); recipe=ref.value();
        }
        var pos=current.pos();
        // Only checked integers or canonical registry identifiers enter these literal slots. No raw Lua source.
        return body(d).replace("@X@",Integer.toString(pos.x())).replace("@Y@",Integer.toString(pos.y()))
            .replace("@Z@",Integer.toString(pos.z())).replace("@ID@",recipe).replace("@N@",Integer.toString(target))
            .replace("@BLOCK@",d.block).replace("@SEEN@",Long.toString(sight.tick()));
    }
    // Consume just before dispatch. The caller must re-read scope from the live host; no retry on a new lease.
    static final class Ticket {
        private final Draft d; private final Sight sight; private final int target; private final RecipeRef ref;
        private boolean used;
        private Ticket(Draft d,Sight s,int target,RecipeRef ref){this.d=d;this.sight=s;this.target=target;this.ref=ref;}
        synchronized String consume(Lease live,long now){
            require(!used,"ticket_consumed"); used=true;
            return bind(d,sight,live,now,target,ref);
        }
    }
    static Ticket trial(Draft d,Sight sight,int target,RecipeRef ref){return new Ticket(d,sight,target,ref);}
    static Ticket verified(Shelf shelf,Draft d,Sight sight,int target,RecipeRef ref){
        require(shelf.reusable(d,Level.ISOLATED_GAME),"await_isolated_game_witness");
        return new Ticket(d,sight,target,ref);
    }
    private static String body(Draft d) {
        if(d.spec.basis()==Basis.BLOCKSTATE) return """
            local r=numen.scan.block({x=@X@,y=@Y@,z=@Z@})
            if not r.in_reach or r.name~='@BLOCK@' or not r.pos or r.pos.x~=@X@ or r.pos.y~=@Y@ or r.pos.z~=@Z@ then return {status='target_changed'} end
            local facing=r.properties and r.properties.facing
            if facing~='north' and facing~='east' and facing~='south' and facing~='west' and facing~='up' and facing~='down' then return {status='facing_unknown'} end
            return {status='observed',basis='blockstate_only',facing=facing}
            """;
        String prefix=d.spec.basis()==Basis.MATCHED_STATION ? """
            local r=workshop.powah.orb(@X@,@Y@,@Z@)
            if r.status~='observed' then return {status='not_observed'} end
            if r.tick<@SEEN@ then return {status='stale_reply'} end
            if r.state~='matching_recipe' or r.recipe=='' then return {status='no_current_match'} end
            local item,amount=r.expected_item,r.expected_count
            """ : """
            local r=workshop.pneumatic.pressure_recipe('@ID@')
            if r.status~='effective_exact' or r.id~='@ID@' then return {status='not_observed'} end
            if r.tick<@SEEN@ then return {status='stale_reply'} end
            """;
        boolean product=d.goal.answers().stream().anyMatch(f->f==Want.ITEM||f==Want.AMOUNT||f==Want.BATCHES);
        if(d.spec.basis()==Basis.RECIPE_DECLARATION && product) {
            prefix+="""
                if #r.outputs~=1 then return {status='ambiguous_output'} end
                local item,amount=r.outputs[1].item,r.outputs[1].count
                """;
        }
        if(product) prefix+="if not item or item=='' or not amount or amount<1 or amount>1000000 or math.floor(amount)~=amount then return {status='unverified_output'} end\n";
        var fields=new ArrayList<String>();
        fields.add("status='observed'"); fields.add("basis='"+(d.spec.basis()==Basis.MATCHED_STATION?"matched_station":"recipe_declaration")+"'"); fields.add("tick=r.tick");
        for(var w:Want.values()) if(d.goal.answers().contains(w)) fields.add(switch(w){
            case RECIPE -> d.spec.basis()==Basis.MATCHED_STATION?"recipe=r.recipe":"recipe=r.id";
            case ITEM -> "item=item"; case AMOUNT -> "amount=amount";
            case BATCHES -> "batches=math.floor((@N@+amount-1)/amount)";
            case REQUIRED_BAR -> "required_bar=r.required_bar"; case ENERGY_LEFT -> "energy_left=r.remaining_fe";
            default -> throw new Stop("need_native_capability"); });
        return prefix+"return {"+String.join(",",fields)+"}\n";
    }
    private static String hash(String v){
        try {return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(v.getBytes(StandardCharsets.UTF_8)));}
        catch(NoSuchAlgorithmException ex){throw new IllegalStateException(ex);}
    }

    // A bounded composition of independent meanings, not permission to make arbitrary new API calls.
    static final class Bundle {
        final List<Draft> parts; final String digest;
        private Bundle(List<Draft> parts){
            this.parts=List.copyOf(parts);
            digest=hash("bundle-v1\n"+parts.stream().map(d->d.digest).reduce("",(a,b)->a+"\n"+b));
        }
    }
    static Bundle compose(Goal g, Sight s, Lease current, long now){
        checkSight(s,current,now);
        // In V1 authors can compose the generic property read with one machine contract.
        // Keep the provenance of each answer separate. Prefer one native query if it suffices.
        try { return new Bundle(List.of(author(g,s,current,now))); }
        catch(Stop e){ if(!"need_native_capability".equals(e.getMessage()))throw e; }
        var rest=EnumSet.copyOf(g.answers());
        if(rest.remove(Want.FACING) && !rest.isEmpty()){
            return new Bundle(List.of(author(new Goal(Set.of(Want.FACING)),s,current,now),author(new Goal(rest),s,current,now)));
        }
        throw new Stop("need_native_capability");
    }
    // The runner owns this gate. The model cannot supply a Lua string or claim a native return.
    // Pause before EVERY yield, including the second: numen.scan.block does not itself enforce CraftAI scopes.
    static final class Flight {
        private final Bundle bundle; private final Sight seen;
        private final RecipeRef ref; private final int target;
        private int cursor; private boolean opened,closed;
        private Flight(Bundle b,Sight s,int n,RecipeRef r){bundle=b;seen=s;target=n;ref=r;}
        synchronized String open(Lease live,long now){
            require(!opened && !closed,"ticket_consumed"); opened=true;
            var code=new StringBuilder(); var returns=new ArrayList<String>();int i=0;
            for(var part:bundle.parts){
                var slot="v"+(++i);returns.add(slot);
                code.append("local function read").append(i).append("()\n").append(bind(part,seen,live,now,target,ref));
                code.append("end\nlocal ").append(slot).append("=read").append(i).append("()\n");
                code.append("if ").append(slot).append(".status~='observed' then return ").append(slot).append(" end\n");
            }
            return code+"return {status='observed', observations={"+String.join(",",returns)+"}}\n";
        }
        synchronized void allow(String function,List<?> args,Map<?,?> options,Lease live,long now){
            try{
                require(opened&&!closed&&cursor<bundle.parts.size(),"unexpected_yield");
                var d=bundle.parts.get(cursor);
                checkSight(seen,live,now);guard(live,function);
                require(function.equals(d.spec.tool()) && options.isEmpty(),"unexpected_native_call");
                var p=live.pos(); boolean valid;
                if(function.equals(PROBE)){
                    valid=args.size()==1 && args.get(0) instanceof Map<?,?> m && m.size()==3 &&
                        sameNumber(m.get("x"),p.x())&&sameNumber(m.get("y"),p.y())&&sameNumber(m.get("z"),p.z());
                } else if(function.equals(ORB)){
                    valid=args.size()==3 && sameNumber(args.get(0),p.x())&&sameNumber(args.get(1),p.y())&&sameNumber(args.get(2),p.z());
                } else if(function.equals(PRESSURE)){
                    valid=args.size()==1 && ref!=null && ref.lease()==live && ref.value().equals(args.get(0));
                    if(valid) fresh(ref.tick(),now);
                } else valid=false;
                require(valid,"unexpected_native_arguments");cursor++;
            } catch(RuntimeException rejected){closed=true; throw rejected;}
        }
        synchronized Map<?,?> release(Map<?,?> reply,Lease live,long now){
            try {
                require(opened&&!closed&&cursor>0,"unexpected_reply");
                checkSight(seen,live,now);
                for(int i=0;i<cursor;i++) guard(live,bundle.parts.get(i).spec.tool());
                require(!"observed".equals(reply.get("status")) || cursor==bundle.parts.size(),"incomplete_native_reads");
                return reply;
            } finally {closed=true;}
        }
        synchronized void finish(){closed=true;}
    }
    static Flight trial(Bundle b,Sight s,int n,RecipeRef r){return new Flight(b,s,n,r);}
    static Flight verified(Shelf shelf,Bundle b,Sight s,int n,RecipeRef r){
        require(shelf.reusableDigest(b.digest,Level.ISOLATED_GAME),"await_isolated_game_witness");
        return new Flight(b,s,n,r);
    }

    // Input from a trusted independent runner, NOT a model API. No receipt issuer for live games is shipped here.
    record Receipt(String run, String draftDigest, Level level, Set<String> passedCases) {
        Receipt { passedCases=Set.copyOf(passedCases); }
    }
    interface WitnessStore { Optional<Receipt> lookup(String opaqueRunRef); }
    static final Set<String> REQUIRED=Set.of("cold","changed_recipe","changed_station","revoked","unsupported");
    static final class Shelf {
        private final WitnessStore store;
        private final Map<String,Level> accepted=new HashMap<>();
        Shelf(WitnessStore trusted){store=Objects.requireNonNull(trusted);}
        boolean observe(Draft d,String ref){
            return observeDigest(d.digest,ref);
        }
        boolean observe(Bundle b,String ref){return observeDigest(b.digest,ref);}
        private boolean observeDigest(String digest,String ref){
            var result=store.lookup(ref);
            if(result.isEmpty())return false;
            var r=result.get();
            if(!ref.equals(r.run())||r.level()==null||!digest.equals(r.draftDigest())||!r.passedCases().containsAll(REQUIRED))return false;
            accepted.merge(digest,r.level(),(a,b)->a.ordinal()>=b.ordinal()?a:b);return true;
        }
        boolean reusable(Draft d,Level minimum){
            return reusableDigest(d.digest,minimum);
        }
        private boolean reusableDigest(String digest,Level minimum){
            var level=accepted.get(digest);return level!=null && level.ordinal()>=minimum.ordinal();
        }
    }
}
