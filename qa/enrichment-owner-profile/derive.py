"""Narrow compile-only derivation of the historical locked geometry/witness; no host test API."""
import hashlib
from pathlib import Path

HERE=Path(__file__).resolve().parent
OLD=HERE.parent/"enrichment-owner-lua-seam"
INPUT=OLD/"src/craftai/ownerlua/OwnerLuaFixture.java"
ORIGINAL="2d7c73353a53f49de958f309f81ef0c4f1487aaca70f382f4a7955fa35ebb713"
HISTORICAL_MANIFEST=OLD/"resources/META-INF/neoforge.mods.toml"

def swap(x,a,b):
    if x.count(a)!=1: raise ValueError("witness_baseline_drift")
    return x.replace(a,b,1)

def witness():
    raw=INPUT.read_bytes()
    if hashlib.sha256(raw).hexdigest()!=ORIGINAL: raise ValueError("witness_baseline_drift")
    x=raw.decode("utf-8")
    x=x.replace("craftai.ownerlua","craftai.ownerprofile").replace("OwnerLuaFixture","OwnerLuaProfileWitness")
    x=x.replace("craftai_locator_owner_lua_acceptance","craftai_owner_profile_witness")
    x=x.replace("locator-owner-lua-","locator-owner-profile-")
    x=x.replace("import longlong.worksite.OwnerLuaInspection;","import net.neoforged.neoforge.client.event.InputEvent;")
    x=swap(x,"    private final OwnerLuaInspection host;","""    private TileEntityEnrichmentChamber stagedPrimary;
    private volatile long approvalInputTime,withdrawalInputTime;
    private volatile boolean approveQueueDrained,withdrawQueueDrained;
    private boolean approveFenceQueued,withdrawFenceQueued;
    private static final long ACTIVE_TEST_NANOS=20_000_000_000L;
    static boolean beforeWindow(long input,long now) { long elapsed=now-input; return input!=0 && elapsed>=0 && elapsed<ACTIVE_TEST_NANOS; }""")
    x=swap(x,'    private String priorBinding="none",priorApproval="none";\n','')
    x=swap(x,'&& "enrichment_owner_lua_seam".equals(System.getProperty("craftai.live.mode"))\n'
             '             && Boolean.getBoolean("craftai.live.owner_lua_seam.explicit")\n'
             '             && Boolean.getBoolean("craftai.live.owner_lua_pose.explicit"));',
             '&& "enrichment_owner_profile_witness".equals(System.getProperty("craftai.live.mode"))\n'
             '             && Boolean.getBoolean("craftai.live.owner_profile_witness.explicit"));')
    x=swap(x,"        host=new OwnerLuaInspection();\n","")
    x=swap(x,"        NeoForge.EVENT_BUS.addListener(this::confirmPointer);",
           "        NeoForge.EVENT_BUS.addListener(this::confirmPointer);\n        NeoForge.EVENT_BUS.addListener(this::observeWithdrawalKey);")
    x=swap(x,"            observeApproval();\n","")
    x=swap(x,'            if (ui==6 && wantWithdraw && mc.screen==null) { input("withdraw"); mark("ui","withdrawal_input_requested"); ui=7; }',
'''            if (ui==6 && confirmationKeyObserved && mc.screen==null && !approveFenceQueued) {
                approveFenceQueued=true;
                drainNaturalInput(mc,false);
            }
            if (ui==6 && wantWithdraw && mc.screen==null) {
                input("withdraw"); mark("ui","withdrawal_input_requested"); ui=7;
            }
            if (ui==7 && withdrawalInputTime!=0 && !withdrawFenceQueued && mc.screen==null) {
                withdrawFenceQueued=true;
                drainNaturalInput(mc,true);
            }''')
    a=x.index("    private void observeApproval()"); z=x.index("    private boolean isFocusedYes",a)
    x=x[:a]+'''    private void drainNaturalInput(Minecraft mc,boolean withdraw) {
        // Next actual client tick, enqueue only a fence. Production owns the earlier real key callback.
        var exact=server;
        need(exact!=null && mc.getSingleplayerServer()==exact && mc.isLocalServer() && mc.player!=null
                && owner.equals(mc.player.getUUID()) && mc.level!=null && mc.screen==null && mc.isWindowActive());
        exact.execute(()->{
            if (!exact.isSameThread() || exact!=server || exact.isPublished() || exact.isShutdown()
                    || !beforeWindow(approvalInputTime,System.nanoTime())) { fail("native_input_fence"); return; }
            if (withdraw) withdrawQueueDrained=true; else approveQueueDrained=true;
        });
    }

    private void observeWithdrawalKey(InputEvent.Key event) {
        if (event.getKey()!=296 || event.getAction()!=1 || (event.getModifiers()&3)!=3) return;
        var mc=Minecraft.getInstance();
        if (ui!=7 || !wantWithdraw || withdrawalInputTime!=0 || !mc.isSameThread() || !mc.isWindowActive()
                || mc.screen!=null || mc.getOverlay()!=null || mc.player==null || !owner.equals(mc.player.getUUID()) ||
                mc.getSingleplayerServer()!=server || !beforeWindow(approvalInputTime,System.nanoTime())) {
            fail("native_withdrawal_input");
            return;
        }
        withdrawalInputTime=System.nanoTime();
        mark("ui","withdrawal_key_seen");
    }

'''+x[z:]
    x=swap(x,'        mark("ui","approve_key_received");',
       '        approvalInputTime=System.nanoTime();\n        mark("ui","approve_key_received");')
    x=swap(x,'                stagedOther=(TileEntityEnrichmentChamber)level.getBlockEntity(other);',
       '''                stagedPrimary=(TileEntityEnrichmentChamber)level.getBlockEntity(station);
                stagedOther=(TileEntityEnrichmentChamber)level.getBlockEntity(other);''')
    x=swap(x,'&& level.getBlockState(stand.below()).isFaceSturdy(level,stand.below(),Direction.UP)\n'
             '                        && !host.bound() && host.reads()==0);',
             '&& level.getBlockState(stand.below()).isFaceSturdy(level,stand.below(),Direction.UP));')
    x=swap(x,'    private boolean otherReady(ServerLevel level,net.minecraft.server.level.ServerPlayer human,NumenPlayer friend,BlockPos other) {',
       '''    private boolean stationReady(ServerLevel level,net.minecraft.server.level.ServerPlayer human,NumenPlayer friend,
                                 BlockPos other,TileEntityEnrichmentChamber expected) {''')
    x=swap(x,"tile!=stagedOther","tile!=expected")
    x=x.replace("canAccess(owner,level,other,state,stagedOther)","canAccess(owner,level,other,state,expected)")
    x=x.replace("canAccess(body,level,other,state,stagedOther)","canAccess(body,level,other,state,expected)")
    x=x.replace("return stagedOther.getEnergyContainer().getEnergy()>0;",
                "return expected.getEnergyContainer().getEnergy()>0;")
    x=swap(x,'            var binding=host.bindingPhase();\n            if (!binding.equals(priorBinding)) { priorBinding=binding; mark("binding",binding); }',
       '''            if (approvalInputTime!=0 && step<=4 && !beforeWindow(approvalInputTime,System.nanoTime())) {
                fail("short_owner_window");
                return;
            }''')
    a=x.index("                long expected=step==0?0:step==1?1:2;")
    z=x.index('                mark("callback","validated");',a)
    x=x[:a]+'''                if (step==0 && !stationReady(level,human,friend,station,stagedPrimary)) {
                    fail("unconfirmed_competing_cause"); return;
                }
                if (step==4 && (!withdrawQueueDrained || !beforeWindow(approvalInputTime,withdrawalInputTime)
                        || !stationReady(level,human,friend,station,stagedPrimary))) {
                    fail("withdrawal_competing_cause");
                    return;
                }
                row(next.id,Map.of("tick",tick,"current",receipt.current,"sdk_ok",true,"access",next.direct?"read":"recall",
                        "before_expiry",step==0?approvalInputTime==0:beforeWindow(approvalInputTime,System.nanoTime())));
'''+x[z:]
    x=swap(x,'case 0 -> { if (cancelledUI) { need(!host.bound() && host.reads()==0); send("cancelled",false,false,false,tick); } }',
                 '''case 0 -> { if (cancelledUI) { need(approvalInputTime==0);
                        if (!stationReady(level,human,friend,station,stagedPrimary)) { fail("unconfirmed_competing_cause"); return; }
                        row("unconfirmed_a_valid",Map.of("same_live_a",true,"owner_not_confirmed",true));
                        send("cancelled",true,false,false,tick); } }''')
    x=swap(x,'                    if (host.bound()) {\n                        need(confirmationKeyObserved && host.reads()==0);\n'
             '                        row("fixture_pose_at_approval",Map.of("same_body",true,"near",true,"no_movement",true));',
       '''                    if (approveQueueDrained) {
                        need(confirmationKeyObserved && stationReady(level,human,friend,station,stagedPrimary));
                        row("fixture_after_confirm_input",Map.of("same_body",true,"near",true,"no_movement",true));''')
    x=swap(x,'                    need(host.bound() && host.reads()==2);\n                    if (!otherReady(level,human,friend,other)) { fail("fixture_other_site_invalid"); return; }',
       '''                    if (!stationReady(level,human,friend,other,stagedOther)
                            || !stationReady(level,human,friend,station,stagedPrimary)) {
                        fail("fixture_other_site_invalid"); return;
                    }''')
    x=swap(x,'case 4 -> { wantWithdraw=true; if (!host.bound() && host.withdrawals()==1) { mark("ui","native_withdrawal_seen"); need(host.reads()==2); send("withdrawn",false,false,false,tick); } }',
       '''case 4 -> {
                    wantWithdraw=true;
                    if (withdrawQueueDrained) {
                        need(stationReady(level,human,friend,station,stagedPrimary));
                        row("withdrawal_input",Map.of("physical_f7",true,"same_live_a",true,"within_20s",true));
                        send("withdrawn",true,false,false,tick);
                    }
                }''')
    x=swap(x,'need(!host.bound() && host.reads()==2 && host.withdrawals()==1 && s.saveEverything(true,true,true));',
       'need(withdrawQueueDrained && s.saveEverything(true,true,true));')
    x=swap(x,'need(closing && !host.bound() && host.reads()==2);','need(closing && step==5 && withdrawQueueDrained);')
    x=swap(x,'need(stopping && !host.bound() && host.reads()==2);','need(stopping && step==5 && withdrawQueueDrained);')
    x=x.replace("production LocatorOwnerInput.Loaded","the production bounded read surface")
    if any(deny in x for deny in ("OwnerLuaInspection","host.","LocatorOwnerInput","attachOwner","java.lang.reflect","NativePermit")):
        raise ValueError("witness_touches_host")
    return x
