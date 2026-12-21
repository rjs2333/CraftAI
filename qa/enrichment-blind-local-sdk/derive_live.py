"""Pure local substitute fixture derived from the production-profile observation witness."""
import hashlib
import importlib.util
from pathlib import Path

from scorer import GOAL
HERE=Path(__file__).resolve().parent
OLD=HERE.parent/"enrichment-owner-profile"
ORIGINAL="3ae778c420b68fb12be88b0afa39423026233f3a95adef8db1f5d07dcc9587d7"

def baseline():
    source=OLD/"derive.py"
    if hashlib.sha256(source.read_bytes()).hexdigest()!=ORIGINAL: raise ValueError("unexpected_owner_profile_witness_source")
    spec=importlib.util.spec_from_file_location("known_owner_profile_witness_baseline",source)
    if spec is None or spec.loader is None: raise ValueError("unavailable_owner_profile_witness")
    m=importlib.util.module_from_spec(spec)
    spec.loader.exec_module(m)
    return m.witness()

def rep(x,a,b):
    if x.count(a)!=1: raise ValueError("unexpected_profile_observer_shape")
    return x.replace(a,b,1)

def derive():
    x=baseline().replace("craftai.ownerprofile","craftai.blindlocal").replace("OwnerLuaProfileWitness","BlindLocalSdkWitness")
    x=x.replace("craftai_owner_profile_witness","craftai_blind_local_sdk_witness")
    x=x.replace("locator-owner-profile-","locator-blind-local-")
    x=x.replace("enrichment_owner_profile_witness","enrichment_blind_local_fixture")
    x=x.replace("craftai.live.owner_profile_witness.explicit","craftai.live.blind_local_fixture.explicit")
    x=x.replace("import net.minecraft.client.Minecraft;","""import net.minecraft.client.Minecraft;
import net.minecraft.SharedConstants;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import mekanism.common.recipe.MekanismRecipeType;
import java.util.concurrent.CompletableFuture;""")
    x=rep(x,'    private static final Gson JSON=new Gson();','''    private static final Gson JSON=new Gson();
    private static final String GOAL="GOAL_TEXT";
    private final String localGoal=GOAL;
    static boolean localTip(String userGoal,String arm) {
        if (!GOAL.equals(userGoal)) throw new IllegalArgumentException("unexpected_local_goal");
        return switch (arm) {
            case "cold" -> true;     // local substitute is given the exact cell; no fake discovery round.
            case "warm","changed" -> false;
            default -> throw new IllegalArgumentException("unexpected_local_arm");
        };
    }
    private static final String IRON_ID="mekanism:processing/iron/dust/from_ore";
    private static final String PACK="craftai-blind-fixture-override";
    private int recipeGeneration;
    private Object originalResource,originalManager,originalRecipe;
    private CompletableFuture<Void> refresh;
'''.replace("GOAL_TEXT",GOAL))
    x=rep(x,'                row("launch",Map.of("world",world,"models",0));',
        '                row("launch",Map.of("world",world,"models",0,"actor","local_substitute","goal",localGoal));')
    x=rep(x,'                friend.getInventory().setItem(0,new ItemStack(Items.IRON_ORE));',
        '''                friend.getInventory().setItem(0,new ItemStack(Items.IRON_ORE));
                friend.getInventory().setItem(1,new ItemStack(Items.IRON_NUGGET));''')
    x=rep(x,'''                if (dispatcher==null)
                    dispatcher=new ToolDispatcher(body,()->ClientNumenLookup.resolve(body),(name,why)->fail("dispatcher"));''',
      '''                // Fresh SDK ToolDispatcher per arm; the user's natural input is identical, never used as a tool hint.
                dispatcher=new ToolDispatcher(body,()->ClientNumenLookup.resolve(body),(name,why)->fail("dispatcher"));''')
    x=rep(x,'                        send("owner_read",true,true,false,tick);',
        '                        captureTruth(s,level,friend,"cold",tick);\n                        send("cold",localTip(localGoal,"cold"),true,false,tick);')
    x=rep(x,'                case 2 -> send("owner_recall",false,true,false,tick);',
        '                case 2 -> { captureTruth(s,level,friend,"warm",tick); send("warm",localTip(localGoal,"warm"),true,false,tick); }')
    a=x.index('                case 3 -> {')
    b=x.index('                case 4 -> {',a)
    x=x[:a]+'''                case 3 -> {
                    if (!stationReady(level,human,friend,station,stagedPrimary)) {
                        fail("blind_site_drift"); return;
                    }
                    if (refresh==null) { refresh=reloadFixtureOnly(s); return; }
                    if (!refresh.isDone()) return;
                    refresh.join();
                    recipeGeneration=1;
                    captureTruth(s,level,friend,"changed",tick);
                    send("changed",localTip(localGoal,"changed"),true,false,tick);
                }
'''+x[b:]
    x=rep(x,'''                row(next.id,Map.of("tick",tick,"current",receipt.current,"sdk_ok",true,"access",next.direct?"read":"recall",
                        "before_expiry",step==0?approvalInputTime==0:beforeWindow(approvalInputTime,System.nanoTime())));''',
        '''                row(next.id,Map.of("tick",tick,"dispatchTick",next.tick,"current",receipt.current,"sdk_ok",true,"access",next.direct?"read":"recall",
                        "before_expiry",step==0?approvalInputTime==0:beforeWindow(approvalInputTime,System.nanoTime())));''')
    x=rep(x,'''                +" assert(r.recipe=='mekanism:processing/iron/dust/from_ore' and r.input=='minecraft:iron_ore'"''',
      '''                +" assert(r.recipe=='"+IRON_ID+"' and r.input=='"+(t.id.equals("changed")?"minecraft:iron_nugget":"minecraft:iron_ore")+"'"''')
    i=x.index('    private void send(')
    return x[:i]+'''    private void captureTruth(IntegratedServer s,ServerLevel level,NumenPlayer friend,String arm,long tick) throws Exception {
        // Independent station identity is checked in every arm before reading recipe data.
        need(s==server && s.isSameThread() && friend==stagedBody && friend.serverLevel()==level
                && level.hasChunkAt(station)&&level.getBlockEntity(station)==stagedPrimary
                && !stagedPrimary.isRemoved()&&stagedPrimary.getLevel()==level
                && stagedPrimary.getEnergyContainer().getEnergy()>0);
        var rm=s.getRecipeManager();
        var id=ResourceLocation.parse(IRON_ID);
        var exact=rm.byKey(id).orElseThrow().value();
        var resources=s.getResourceManager();
        var ore=friend.getInventory().getItem(0);
        var nugget=friend.getInventory().getItem(1);
        need(ore.is(Items.IRON_ORE)&&ore.getCount()==1&&nugget.is(Items.IRON_NUGGET)&&nugget.getCount()==1);
        var accepted=recipeGeneration==0?ore:nugget;
        var rejected=recipeGeneration==0?nugget:ore;
        var type=MekanismRecipeType.ENRICHING.getRecipeType();
        var good=rm.getRecipesFor(type,new SingleRecipeInput(accepted),level);
        var bad=rm.getRecipesFor(type,new SingleRecipeInput(rejected),level);
        var match=good.stream().filter(h->h.id().equals(id)&&h.value()==exact).findFirst().orElseThrow();
        need(bad.stream().noneMatch(h->h.id().equals(id))
             && match.value().getInput().getNeededAmount(accepted)==1);
        var output=match.value().getOutput(accepted);
        need(output.getCount()==2 && net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(output.getItem())
                .toString().equals("mekanism:dust_iron"));
        if (arm.equals("cold")) { originalManager=rm; originalResource=resources; originalRecipe=exact; }
        else if (arm.equals("warm")) need(rm==originalManager&&resources==originalResource&&exact==originalRecipe);
        else need(rm!=originalManager&&resources!=originalResource&&exact!=originalRecipe&&recipeGeneration==1);
        row("native_"+arm,Map.of("tick",tick,"generation",recipeGeneration,"id",IRON_ID,
                "material",recipeGeneration==0?"minecraft:iron_ore":"minecraft:iron_nugget","units",2,
                "same_body_and_station",true,"opposite_input_rejected",true));
    }

    // No public API: the fixture can exclusively create one pack inside its own current generated world.
    static Path createFixturePack(boolean localLogicalServer,Path game,Path world,Path actualData,Path expectedWorld,
                                  String nonce) throws java.io.IOException {
        need(localLogicalServer && nonce!=null && nonce.matches("[a-f0-9]{16}"));
        need(game!=null && game.isAbsolute() && game.equals(game.normalize()) && realDirectory(game));
        Path saves=game.resolve("saves");
        Path exact=saves.resolve("locator-blind-local-"+nonce);
        Path datapacks=exact.resolve("datapacks");
        // Path equality alone is not enough: every component must resolve to itself and be a real directory.
        // Mojang LevelResource.ROOT is "." at the locked version. No other lexical alias is allowed.
        need(exact.equals(expectedWorld) && (exact.equals(world)||exact.resolve(".").equals(world))
                && datapacks.equals(actualData) && realDirectory(saves) && realDirectory(exact)
                && realDirectory(datapacks) && world.toRealPath().equals(exact));
        Path pack=datapacks.resolve(PACK);
        need(!Files.exists(pack,LinkOption.NOFOLLOW_LINKS));
        return Files.createDirectory(pack); // exclusive; no recursive parent creation or replacement
    }

    private static boolean realDirectory(Path p) throws java.io.IOException {
        return Files.isDirectory(p,LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(p) && p.toRealPath().equals(p);
    }

    private CompletableFuture<Void> reloadFixtureOnly(IntegratedServer s) throws Exception {
        Path pack=createFixturePack(s==server && s.isSameThread() && !s.isPublished(),game,
                s.getWorldPath(LevelResource.ROOT),s.getWorldPath(LevelResource.DATAPACK_DIR),save(),run);
        int format=SharedConstants.getCurrentVersion().getPackVersion(PackType.SERVER_DATA);
        Files.writeString(pack.resolve("pack.mcmeta"),JSON.toJson(Map.of("pack",Map.of("pack_format",format,
                "description","Isolated read-only evidence fixture"))),StandardOpenOption.CREATE_NEW,LinkOption.NOFOLLOW_LINKS);
        Path parent=pack;
        for (String known:List.of("data","mekanism","recipe","processing","iron","dust"))
            parent=Files.createDirectory(parent.resolve(known)); // every new nested parent is exclusive as well
        Path changed=parent.resolve("from_ore.json");
        Files.writeString(changed,JSON.toJson(Map.of("type","mekanism:enriching",
                "input",Map.of("count",1,"item","minecraft:iron_nugget"),
                "output",Map.of("count",2,"id","mekanism:dust_iron"))),StandardOpenOption.CREATE_NEW,LinkOption.NOFOLLOW_LINKS);
        var repo=s.getPackRepository();
        var requested=new ArrayList<>(repo.getSelectedIds());
        repo.reload();
        String added="file/"+PACK;
        need(repo.getAvailableIds().contains(added)&&!requested.contains(added));
        requested.add(added);
        return s.reloadResources(requested);
    }

'''+x[i:]
