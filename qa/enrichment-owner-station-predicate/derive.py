"""Compile-only source derivatives of exact R3; product sources and existing entrypoints stay unchanged."""
import hashlib
from pathlib import Path

HERE=Path(__file__).resolve().parent
BASE=HERE.parent/"enrichment-owner-lua-seam"
ROOT=HERE.parents[1]

INPUTS={
    "LocatorOwnerInput.java":(ROOT/"src/longlong/worksite/LocatorOwnerInput.java","c732c0facf1d0e9ac1014a2d3ea17174c694d5d4e5d3feeaa30b1f8d04b95bbe"),
    "MekanismOwnerInputStation.java":(HERE.parent/"enrichment-owner-input/overlay/longlong/worksite/MekanismOwnerInputStation.java","e67921e2e9f77d0953783e7b6b9b6c07b1e35567f472a8281dad8adacecbbd7c"),
    "OwnerLuaInspection.java":(BASE/"overlay/longlong/worksite/OwnerLuaInspection.java","6b89aa5fb16d1e0e10ed25e085c9156b4723f51ed0231826b517ec79eed3c353"),
    "OwnerLuaFixture.java":(BASE/"src/craftai/ownerlua/OwnerLuaFixture.java","58fc9ad210458a0a0352f01fcae1490e5c24c8075d2bdf2851d6ada63005e5dc"),
}

def replace(text, before, after):
    if text.count(before)!=1: raise ValueError("non_exact_r3_source")
    return text.replace(before,after,1)

def owner(x):
    x=replace(x,"    private static final double RANGE=5.0;",
      "    volatile BlockPos stationDiagnosticExpected;\n    private static final double RANGE=5.0;")
    x=replace(x,"""        if (!onOwnerRay(owner,at,boundary)) return denied(ApprovalStep.owner_ray_denied);
        var tile=visibleStation(owner,body,level,at,boundary);""","""        var expected=stationDiagnosticExpected;
        if (expected!=null) StationProbe.begin(at,expected);
        BlockEntity tile;
        try {
            if (!onOwnerRay(owner,at,boundary)) {
                StationProbe.finish(false);
                return denied(ApprovalStep.owner_ray_denied);
            }
            tile=visibleStation(owner,body,level,at,boundary);
            StationProbe.finish(tile!=null);
        } finally {
            StationProbe.abort();
        }""")
    x=replace(x,"""        if (!boundary.present(at) || !level.getWorldBorder().isWithinBounds(at)
                || !level.mayInteract(owner,at) || !level.mayInteract(body,at)
                || !visible(owner,at,boundary) || !visible(body,at,boundary)) return null;
        var tile=level.getBlockEntity(at);
        return tile!=null && !tile.isRemoved() && tile.getLevel()==level && at.equals(tile.getBlockPos())
                && station.allowed(owner,body,level,at,tile) ? tile:null;""","""        if (!boundary.present(at)) { StationProbe.no(StationProbe.Code.not_loaded); return null; }
        if (!level.getWorldBorder().isWithinBounds(at)) { StationProbe.no(StationProbe.Code.world_border); return null; }
        if (!level.mayInteract(owner,at)) { StationProbe.no(StationProbe.Code.owner_interact); return null; }
        if (!level.mayInteract(body,at)) { StationProbe.no(StationProbe.Code.companion_interact); return null; }
        if (!visible(owner,at,boundary,true) || !visible(body,at,boundary,false)) return null;
        var tile=level.getBlockEntity(at);
        if (tile==null) { StationProbe.no(StationProbe.Code.no_block_entity); return null; }
        if (tile.isRemoved()) { StationProbe.no(StationProbe.Code.removed_block_entity); return null; }
        if (tile.getLevel()!=level) { StationProbe.no(StationProbe.Code.other_level); return null; }
        if (!at.equals(tile.getBlockPos())) { StationProbe.no(StationProbe.Code.wrong_block_entity_position); return null; }
        return station.allowed(owner,body,level,at,tile) ? tile:null;""")
    return replace(x,"""    private static boolean visible(ServerPlayer actor,BlockPos at,Loaded boundary) {
        Vec3 eye=actor.getEyePosition();
        if (eye.distanceToSqr(Vec3.atCenterOf(at))>RANGE*RANGE) return false;
        for (Vec3 face:Sight.faces(boundary,eye,at))
            if (Sight.trace(boundary,eye,face,at).clear(null)) return true;
        return false;
    }""","""    private static boolean visible(ServerPlayer actor,BlockPos at,Loaded boundary,boolean owner) {
        Vec3 eye=actor.getEyePosition();
        if (eye.distanceToSqr(Vec3.atCenterOf(at))>RANGE*RANGE)
            return StationProbe.no(owner?StationProbe.Code.owner_range:StationProbe.Code.companion_range);
        for (Vec3 face:Sight.faces(boundary,eye,at))
            if (Sight.trace(boundary,eye,face,at).clear(null)) return true;
        return StationProbe.no(owner?StationProbe.Code.owner_sight:StationProbe.Code.companion_sight);
    }""")

def station(x):
    x=replace(x,""".filter("10.7.19"::equals).isPresent() || tile.getClass()!=TileEntityEnrichmentChamber.class
                    || level.getBlockEntity(point)!=tile) return false;""",""".filter("10.7.19"::equals).isPresent())
                return StationProbe.no(StationProbe.Code.mekanism_version);
            if (tile.getClass()!=TileEntityEnrichmentChamber.class)
                return StationProbe.no(StationProbe.Code.wrong_native_type);
            if (level.getBlockEntity(point)!=tile)
                return StationProbe.no(StationProbe.Code.native_entity_replaced);""")
    x=replace(x,"                return false;","                return StationProbe.no(StationProbe.Code.wrong_registry_block);")
    return replace(x,"""            return !host.equals(partner)
                    && IBlockSecurityUtils.INSTANCE.canAccess(host,level,point,state,tile)
                    && IBlockSecurityUtils.INSTANCE.canAccess(partner,level,point,state,tile);""","""            if (host.equals(partner)) return StationProbe.no(StationProbe.Code.duplicate_identity);
            if (!IBlockSecurityUtils.INSTANCE.canAccess(host,level,point,state,tile))
                return StationProbe.no(StationProbe.Code.owner_native_acl);
            if (!IBlockSecurityUtils.INSTANCE.canAccess(partner,level,point,state,tile))
                return StationProbe.no(StationProbe.Code.companion_native_acl);
            return true;""")

def inspection(x):
    return replace(x,"    public String approvalPhase()", """    public void expectedStation(net.minecraft.core.BlockPos point) {
        if (host.stationDiagnosticExpected!=null) throw new IllegalStateException("station_expected_repeated");
        host.stationDiagnosticExpected=Objects.requireNonNull(point).immutable();
    }

    public String[] takeStationPredicate() {
        var observed=StationProbe.consume();
        return observed==null?null:new String[]{observed.first().name(), observed.expected()?"yes":"no"};
    }

    public String approvalPhase()""")

def fixture(x):
    x=replace(x,'&& Boolean.getBoolean("craftai.live.owner_lua_seam.explicit"));','''&& Boolean.getBoolean("craftai.live.owner_lua_seam.explicit")
             && Boolean.getBoolean("craftai.live.owner_station_predicate.explicit"));''')
    x=replace(x,'                row("staged",Map.of("owner",owner,"body",body));',
              '                host.expectedStation(station);\n                row("staged",Map.of("owner",owner,"body",body));')
    x=replace(x,'pending=null; receipt=null; step++;','pending=null; receipt=null; step++;')
    start=x.index("                case 1 -> { wantApprove=true;")
    end=x.index('                default -> throw new IllegalStateException("seam_stage");',start)
    x=x[:start]+"""                case 1 -> {
                    wantApprove=true;
                    var approval=host.approvalPhase();
                    if (!Set.of("owner_scope_denied","companion_missing","companion_ambiguous",
                            "owner_ray_denied","station_denied","lease_denied","attach_denied","server_bound").contains(approval)) return;
                    need(confirmationKeyObserved && host.reads()==0 && host.withdrawals()==0);
                    var seen=host.takeStationPredicate();
                    if (seen!=null) {
                        mark("predicate",seen[0]);
                        mark("captured_expected",seen[1]);
                    }
                    mark("approval_terminal",approval);
                    row("approval",Map.of("tick",tick,"terminal",approval,"first",seen==null?"unobserved":seen[0],
                            "captured_expected",seen==null?"unobserved":seen[1]));
                    need(s.saveEverything(true,true,true));
                    row("saved",Map.of("tick",tick,"body",body));
                    canClose=true;
                }
"""+x[end:]
    # No SSH/GUI escape hatch. Staging, cancelled ToolDispatcher and actual owner ConfirmScreen stay intact.
    x=replace(x,'''            if (ui==6 && wantWithdraw && mc.screen==null) { input("withdraw"); mark("ui","withdrawal_input_requested"); ui=7; }\n''',"")
    x=replace(x,"wantApprove,wantWithdraw,canClose","wantApprove,canClose")
    x=replace(x,"need(closing && !host.bound() && host.reads()==2);","need(closing && host.reads()==0);")
    x=replace(x,"need(stopping && !host.bound() && host.reads()==2);","need(stopping && !host.bound() && host.reads()==0);")
    return x

def derive(path):
    path.mkdir()
    for name,fun in zip(INPUTS,(owner,station,inspection,fixture),strict=True):
        src,sha=INPUTS[name]; raw=src.read_bytes()
        if hashlib.sha256(raw).hexdigest()!=sha: raise ValueError("non_exact_r3_source")
        (path/name).write_text(fun(raw.decode("utf-8")),encoding="utf-8")
