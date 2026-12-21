package longlong.worksite;

import java.util.*;

/** Fixed, versioned preview recipes. All reads pass through the caller's scoped snapshot. */
final class LayoutPlanner {
    static final String POWAH = "powah", ARS = "ars", AE2 = "ae2";
    static final String ARS_RECIPE = "ars_nouveau:magebloom_crop";
    static final int MAX_GEOMETRY_READS = 96;
    static final int MAX_KEEP_OUT = 12;
    private static final Set<String> TIERS = Set.of("starter", "basic", "hardened", "blazing", "niotic", "spirited", "nitro");
    private static final int[][] DIRS = {{-1,0},{1,0},{0,-1},{0,1}};
    enum Role {
        CELL, ROD, ORB, CABLE, APPARATUS, CORE, PEDESTAL;
        boolean matches(String id) {
            return switch (this) {
                case CELL -> tier(id, "powah:energy_cell_") || "powah:energy_cell_creative".equals(id);
                case ROD -> tier(id, "powah:energizing_rod_");
                case ORB -> "powah:energizing_orb".equals(id);
                case CABLE -> "powah:energy_cable_starter".equals(id);
                case APPARATUS -> "ars_nouveau:enchanting_apparatus".equals(id);
                case CORE -> "ars_nouveau:arcane_core".equals(id);
                case PEDESTAL -> "ars_nouveau:arcane_pedestal".equals(id);
            };
        }
        char glyph() { return switch (this) {
            case CELL -> 'E'; case ROD -> 'R'; case ORB -> 'O'; case CABLE -> '=';
            case APPARATUS -> 'A'; case CORE -> 'C'; case PEDESTAL -> 'P';
        }; }
        private static boolean tier(String id, String prefix) {
            return id.startsWith(prefix) && TIERS.contains(id.substring(prefix.length()));
        }
    }
    enum Side { E, W, D, U }
    enum Access { SEEN, DENIED, UNLOADED, OUTSIDE }
    record Site(int x, int y, int z) {
        Site minus(Site b) { return new Site(x-b.x,y-b.y,z-b.z); }
        Site up() { return new Site(x, y+1, z); }
        Site down() { return new Site(x, y-1, z); }
        Site shift(Site b) { return new Site(x+b.x, y+b.y, z+b.z); }
        Policy.Cell policyCell() { return new Policy.Cell(x, y, z); }
        boolean validAbsolute() {
            return x>=-29_999_984 && x<=29_999_984 && z>=-29_999_984 && z<=29_999_984 && y>=-2048 && y<=2047;
        }
        boolean localOffset() { return x>=-2 && x<=4 && z>=-1 && z<=2 && y>=-2 && y<=1; }
        boolean ae2Offset() { return x>=-2 && x<=2 && z>=-2 && z<=2 && y>=-1 && y<=1; }
    }
    record Plot(String profile, Site anchor, boolean shared, Set<Site> keepOut, Set<String> ae2Faces) {
        Plot(String profile,Site anchor,boolean shared,Set<Site> keepOut){this(profile,anchor,shared,keepOut,Set.of());}
        Plot {
            if (!(supported(profile) || AE2.equals(profile)) || anchor==null || !anchor.validAbsolute() || keepOut==null
                    || keepOut.size()>MAX_KEEP_OUT || keepOut.stream().anyMatch(s->s==null || !(AE2.equals(profile)?s.ae2Offset():s.localOffset()))
                    || ae2Faces==null || (!AE2.equals(profile) && !ae2Faces.isEmpty())
                    || !Set.of("north","south","east","west","up","down").containsAll(ae2Faces)) {
                throw new IllegalArgumentException("layout plot");
            }
            keepOut=Set.copyOf(keepOut);ae2Faces=Set.copyOf(ae2Faces);
        }
    }
    record Sample(Access access, boolean air, boolean dry, boolean floor, String id) {
        Sample {
            Objects.requireNonNull(access); Objects.requireNonNull(id);
        }
        static Sample withheld(Access why) { return new Sample(why, false, false, false, ""); }
    }
    enum Fact { EXPECTED, WRONG, UNKNOWN, SIGNAL_DEPENDENT }
    interface World {
        /** Within the fixed owner-approved footprint only. No actual block IDs leave the planner. */
        Sample geometry(Site absolute);
        /** Live known faces require approved visible exact stations. */
        Fact face(Site absolute, Role role, String id, Side side);
        /** Read the rod's coordinate, not the contents of an unknown destination. */
        Fact binding(Site rod, String rodId, Site orb);
    }
    record Part(Site where, Role role, Side side) {}
    record Rect(int loX, int hiX, int loZ, int hiZ) {
        int area() { return (hiX-loX+1)*(hiZ-loZ+1); }
    }
    record Plan(String name, List<Part> parts, Rect footprint, Rect walk, List<Site> aisle, Site entrance,
                List<Site> covers, int cableCount, int exposed) {}
    record Candidate(String name, String status, List<String> reasons, String diagram,
                     int area, int walkingArea, int cableCount, int exposed, int serviceWalkSum) {}
    private enum Walk { OPEN, CLOSED, UNKNOWN }
    private static Site p(int x,int y,int z) { return new Site(x,y,z); }
    private static Part part(int x,int y,int z,Role r) { return new Part(p(x,y,z),r,null); }
    static boolean supported(String p) { return POWAH.equals(p) || ARS.equals(p); }

    private static List<Plan> plans(Plot plot) { return plot.profile.equals(POWAH)?power():shrine(); }

    static List<Candidate> run(Plot plot, World view) {
        if(!supported(plot.profile))throw new IllegalArgumentException("unsupported layout diagram");
        var engine=new LayoutPlanner(plot,view);
        return plans(plot).stream().map(engine::evaluate).toList();
    }

    /** Exact positions that this opt-in authorizes for layout geometry, including the ray's headroom. */
    static Set<Site> observationCells(Plot plot) {
        var result=new HashSet<Site>();
        if(AE2.equals(plot.profile)) {
            // It is a permission mask, not a scan: only the actual eye ray + anchor + selected neighboring chunk are queried.
            for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++)for(int y=-1;y<=1;y++)result.add(p(x,y,z));
            return Set.copyOf(result);
        }
        for(var plan:plans(plot)){
            if(plan.name.equals("shared_hall") && !plot.shared)continue;
            for(var part:plan.parts)result.add(part.where);
            result.addAll(plan.covers);
            for (int x=plan.walk.loX;x<=plan.walk.hiX;x++) for(int z=plan.walk.loZ;z<=plan.walk.hiZ;z++) {
                var base=p(x,0,z);result.addAll(List.of(base.down(),base,base.up()));
            }
        }
        if(result.size()>MAX_GEOMETRY_READS || result.stream().anyMatch(s->!s.localOffset())) {
            throw new IllegalStateException("layout observation scope");
        }
        return Set.copyOf(result);
    }

    private static List<Plan> power() {
        var display = new Rect(0,4,0,1);
        var aisle=List.of(p(0,0,1),p(1,0,1),p(2,0,1),p(3,0,1),p(4,0,1));
        var surface=List.of(new Part(p(0,0,0),Role.CELL,Side.E),new Part(p(3,0,0),Role.ROD,Side.W),
                part(4,0,0,Role.ORB),part(1,0,0,Role.CABLE),part(2,0,0,Role.CABLE));
        var trench=List.of(new Part(p(0,0,0),Role.CELL,Side.D),new Part(p(3,0,0),Role.ROD,Side.D),
                part(4,0,0,Role.ORB),part(0,-1,0,Role.CABLE),part(0,-2,0,Role.CABLE),part(1,-2,0,Role.CABLE),
                part(2,-2,0,Role.CABLE),part(3,-2,0,Role.CABLE),part(3,-1,0,Role.CABLE));
        return List.of(new Plan("surface",surface,display,display,aisle,aisle.getFirst(),List.of(),2,2),
                       new Plan("trench",trench,display,display,aisle,aisle.getFirst(),List.of(p(1,-1,0),p(2,-1,0)),6,0));
    }

    private static List<Plan> shrine() {
        var entry=p(0,0,2);
        var clear=List.of(entry,p(0,0,1));
        var shared=List.of(new Part(p(0,0,0),Role.APPARATUS,Side.U),new Part(p(0,-1,0),Role.CORE,Side.U),
                part(-1,0,0,Role.PEDESTAL),part(1,0,0,Role.PEDESTAL),
                part(-1,0,1,Role.PEDESTAL),part(1,0,1,Role.PEDESTAL));
        var closed=List.of(new Part(p(0,0,0),Role.APPARATUS,Side.U),new Part(p(0,-1,0),Role.CORE,Side.U),
                part(-2,0,0,Role.PEDESTAL),part(2,0,0,Role.PEDESTAL),
                part(-1,0,1,Role.PEDESTAL),part(1,0,1,Role.PEDESTAL));
        var room=new Rect(-2,2,0,2);
        return List.of(new Plan("shared_hall",shared,new Rect(-1,1,0,2),new Rect(-2,2,-1,2),clear,entry,List.of(),0,0),
                       new Plan("closed_room",closed,room,room,clear,entry,List.of(),0,0));
    }

    private final Plot plot;
    private final World world;
    private record FaceKey(Site position,Role role,String id,Side side) {}
    private final Map<Site, Sample> snapshot=new HashMap<>();
    private final Map<FaceKey, Fact> faces=new HashMap<>();
    private Fact orbBinding;
    private LayoutPlanner(Plot plot, World world) { this.plot=plot;this.world=world; }

    private Sample get(Site offset) {
        if (plot.keepOut.contains(offset)) return Sample.withheld(Access.DENIED);
        return snapshot.computeIfAbsent(offset,key-> {
            if (!key.localOffset() || !plot.anchor.shift(key).validAbsolute()
                    || snapshot.size()>=MAX_GEOMETRY_READS) return Sample.withheld(Access.OUTSIDE);
            return world.geometry(plot.anchor.shift(key));
        });
    }

    private static final class Findings {
        final Set<String> rejected=new LinkedHashSet<>(), unknown=new LinkedHashSet<>();
        int missing;
        boolean seen(Sample sample) {
            if (sample.access==Access.SEEN) return true;
            if (sample.access==Access.DENIED) rejected.add("protected_or_not_permitted");
            else unknown.add(sample.access==Access.UNLOADED?"chunk_unloaded":"outside_observation");
            return false;
        }
        void fact(Fact f, String wrong, String unsure) {
            if (f==Fact.WRONG) rejected.add(wrong);
            if (f==Fact.UNKNOWN) unknown.add(unsure);
            if (f==Fact.SIGNAL_DEPENDENT) unknown.add("powah_redstone_signal_unobserved");
        }
    }

    private Candidate evaluate(Plan plan) {
        var f=new Findings();
        if ("shared_hall".equals(plan.name) && !plot.shared) {
            f.rejected.add("shared_walkway_not_approved");
            return result(plan,f,-1,Map.of()); // critically: do not read the shared strip
        }
        var blocked=new HashSet<Site>();
        var installed=new EnumMap<Role,Sample>(Role.class);
        for (var part : plan.parts) {
            blocked.add(part.where);
            var s=get(part.where);
            if (!f.seen(s)) continue;
            if (!s.dry) f.rejected.add("reserved_cell_has_fluid");
            else if (s.air) f.missing++;
            else if (!part.role.matches(s.id)) f.rejected.add(part.role==Role.CABLE?"cable_slot_occupied_or_wrong_tier":"reserved_cell_occupied");
            else {
                installed.put(part.role,s);
                if (part.side!=null) {
                    var key=new FaceKey(plot.anchor.shift(part.where),part.role,s.id,part.side);
                    f.fact(faces.computeIfAbsent(key,k->world.face(k.position,k.role,k.id,k.side)),
                            part.role==Role.APPARATUS || part.role==Role.CORE ? "mount_axis_or_facing_wrong" : "port_facing_or_direction_wrong",
                            part.role==Role.APPARATUS || part.role==Role.CORE ? "mount_orientation_unobserved" : "port_face_unobserved");
                }
            }
        }
        if (installed.containsKey(Role.ROD) && installed.containsKey(Role.ORB)) {
            if (orbBinding==null) orbBinding=world.binding(plot.anchor.shift(p(3,0,0)), installed.get(Role.ROD).id, plot.anchor.shift(p(4,0,0)));
            f.fact(orbBinding,
                    "other_or_out_of_range_bound_target","binding_or_live_range_unobserved");
        }

        for (var cover : plan.covers) {
            var s=get(cover);
            if (!f.seen(s)) continue;
            if (!s.floor || !s.dry) f.rejected.add("trench_cover_not_observed"); // no excavation or simulated cover
        }
        var walk=new LinkedHashMap<Site,Walk>();
        for (int x=plan.walk.loX;x<=plan.walk.hiX;x++) for (int z=plan.walk.loZ;z<=plan.walk.hiZ;z++) {
            Site at=p(x,0,z);
            if (blocked.contains(at)) { walk.put(at,Walk.CLOSED); continue; }
            var feet=get(at);var head=get(at.up());var floor=get(at.down());
            var tri=List.of(feet,head,floor);
            boolean unseen=tri.stream().anyMatch(s->s.access==Access.UNLOADED || s.access==Access.OUTSIDE);
            if(unseen){
                // A shorter visible path does not prove the full walking envelope.
                f.unknown.add("maintenance_area_unobserved");
                for(var s:tri)if(s.access!=Access.DENIED)f.seen(s);
            }
            if (tri.stream().anyMatch(s->s.access==Access.DENIED)
                    || seenObstruction(feet,head,floor)) walk.put(at,Walk.CLOSED);
            else walk.put(at,unseen?Walk.UNKNOWN:Walk.OPEN);
        }
        for (var road:plan.aisle) {
            var w=walk.get(road);
            if (w==Walk.CLOSED) f.rejected.add("maintenance_aisle_blocked");
            else if(w!=Walk.OPEN) {
                for(var relative:List.of(road,road.up(),road.down())) {
                    var s=get(relative);
                    if(s.access==Access.UNLOADED)f.unknown.add("chunk_unloaded");
                    if(s.access==Access.OUTSIDE)f.unknown.add("outside_observation");
                }
                f.unknown.add("maintenance_aisle_unobserved");
            }
        }
        var certain=reach(walk,plan.entrance,false); var possible=reach(walk,plan.entrance,true);
        int total=0;
        for (var part:plan.parts) {
            if (part.where.y!=0 || part.role==Role.CABLE) continue;
            int closest=closest(certain,part.where);
            if (closest>=0) total+=closest;
            else if (closest(possible,part.where)>=0) f.unknown.add("maintenance_access_unobserved");
            else f.rejected.add("station_access_blocked");
        }
        return result(plan,f,total,walk);
    }

    private static boolean seenObstruction(Sample feet,Sample head,Sample floor) {
        return (feet.access==Access.SEEN && (!feet.air || !feet.dry))
                ||(head.access==Access.SEEN && (!head.air || !head.dry))
                ||(floor.access==Access.SEEN && (!floor.floor || !floor.dry));
    }
    private static List<Site> neighbors(Site p) {
        return Arrays.stream(DIRS).map(d->new Site(p.x+d[0],0,p.z+d[1])).toList();
    }
    private static Map<Site,Integer> reach(Map<Site,Walk> walk, Site entry, boolean possible) {
        var steps=new HashMap<Site,Integer>();var queue=new ArrayDeque<Site>();
        if (canWalk(walk.get(entry),possible)) { steps.put(entry,0);queue.add(entry); }
        while(!queue.isEmpty()){
            var at=queue.removeFirst();
            for(var n:neighbors(at))if(!steps.containsKey(n)&&canWalk(walk.get(n),possible)){
                steps.put(n,steps.get(at)+1);queue.add(n);
            }
        }
        return steps;
    }
    private static boolean canWalk(Walk w,boolean possible) { return w==Walk.OPEN || possible && w==Walk.UNKNOWN; }
    private static int closest(Map<Site,Integer> steps, Site target) {
        return neighbors(target).stream().filter(steps::containsKey).mapToInt(steps::get).min().orElse(-1);
    }
    private static Candidate result(Plan plan, Findings f, int distance, Map<Site,Walk> walk) {
        var status=!f.rejected.isEmpty()?"cannot_place":!f.unknown.isEmpty()?"unknown":f.missing>0?"blueprint_only":"local_facts_observed";
        var reasons=new ArrayList<>(f.rejected); reasons.addAll(f.unknown);
        if (f.missing>0) reasons.add("some_planned_blocks_not_built");
        if (plan.name.equals("shared_hall") || plan.name.equals("closed_room")) reasons.add("pedestal_inventory_and_surroundings_unverified");
        if (plan.cableCount>0) reasons.add("cable_modes_net_membership_and_flow_unverified");
        // Only show successful geometric options as a picture. Never emit action records or hidden world block identities.
        var map=status.equals("cannot_place")||status.equals("unknown")?"":diagram(plan,walk);
        return new Candidate(plan.name,status,List.copyOf(reasons),map,plan.footprint.area(),plan.walk.area(),
                plan.cableCount,status.equals("cannot_place")||status.equals("unknown")?-1:plan.exposed,
                status.equals("cannot_place")||status.equals("unknown")?-1:distance);
    }
    private static String diagram(Plan plan, Map<Site,Walk> walk) {
        var b=new StringBuilder();
        int bottom=plan.parts.stream().mapToInt(k->k.where.y).min().orElse(0);
        for (int y=0;y>=bottom;--y) {
            if(y!=0)b.append('\n');
            b.append("y").append(y==0?"=+0":"="+y).append('\n');
            for (int z=plan.footprint.loZ;z<=plan.footprint.hiZ;z++) {
                for (int x=plan.footprint.loX;x<=plan.footprint.hiX;x++) {
                    var at=p(x,y,z);
                    char c=at.equals(plan.entrance)?'@':plan.aisle.contains(at)?':':walk.get(at)==Walk.CLOSED?'X':'.';
                    for(var part:plan.parts) if(part.where.equals(at)){c=part.role.glyph();break;}
                    if(plan.covers.contains(at))c='#';
                    b.append(c);
                }
                if(z!=plan.footprint.hiZ)b.append('\n');
            }
        }
        return b.toString();
    }
}
