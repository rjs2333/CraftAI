#!/usr/bin/env python3
"""Compile-only overlay for an already pinned .268 shared witness. Never calls a launcher."""
from pathlib import Path

HERE = Path(__file__).resolve().parent
HOST = "src/craftai/wave/SharedFixture.java"

def need(ok, tag):
    if not ok: raise ValueError(tag)
def one(text, old, new):
    need(text.count(old)==1,"forge_base_hook")
    return text.replace(old,new,1)

def inject_host(text):
    """Applied after the pinned fourteen-case materializer, before any other line inserts private closeout fields."""
    text=one(text,"import craftai.wave.legacy.LegacyMekRecipeCase;",
                  "import craftai.wave.legacy.LegacyMekRecipeCase;\nimport craftai.wave.skillforge.SkillForgeCases;")
    text=one(text,"    private final List<Case> CASES=List.of(",
        '''    private SkillForgeCases.Room forgeRoom;
    private static boolean sharedForge(Case next){return next.id.startsWith("skillforge_");}
    private Case forge(SkillForgeCases.Case chosen){
        return new Case(chosen.id(),chosen.denied(),(level,body)->{
            var t=SkillForgeCases.prepare(forgeRoom,chosen,level,body);
            return new Program(()->SkillForgeCases.call(t),
                sink->SkillForgeCases.sink(t,r->sink.accept((v,b)->SkillForgeCases.verify(t,v,b,r))));
        });
    }
    private final List<Case> CASES=List.of(''')
    text=one(text,
        "            mek(MekSidesCases.Case.ENRICH),legacyRecipe()",
        "            forge(SkillForgeCases.Case.ORB_ID),forge(SkillForgeCases.Case.ORB_RECIPE),forge(SkillForgeCases.Case.FURNACE_LIMIT),\n"
        "            mek(MekSidesCases.Case.ENRICH),legacyRecipe()")
    text=one(text,"source(ArsSourceCases.Case.REVOKED));",
                  "source(ArsSourceCases.Case.REVOKED),forge(SkillForgeCases.Case.REVOKED));")
    text=one(text,'        System.out.println("CRAFTAI_WAVE_ENTRY_ACCEPTED");',
                  '        SkillForgeCases.install();\n        System.out.println("CRAFTAI_WAVE_ENTRY_ACCEPTED");')
    text=one(text,'                writePolicy(CASES.getFirst());',
                  '                forgeRoom=SkillForgeCases.stage(level,owner,body,mekOrigin);\n                writePolicy(CASES.getFirst());')
    text=one(text,'        var sites=chosenPolicy.id.startsWith("layout_")?',
                  '        var sites=sharedForge(chosenPolicy)?SkillForgeCases.policySites(forgeRoom):chosenPolicy.id.startsWith("layout_")?')
    return one(text,'                        Map.entry("ars_scene",ArsSourceCases.save(sourceRoom,level))));',
        '                        Map.entry("ars_scene",ArsSourceCases.save(sourceRoom,level)),\n'
        '                        Map.entry("forge_scene",SkillForgeCases.save(forgeRoom,level))));')


def inject_closeout(text):
    need("ARS_STATUS=" in text,"ars_base_required")
    old=11
    text=one(text,"HEAT=import_module(\"heat-closeout\")",
                  "HEAT=import_module(\"heat-closeout\")\nFORGE=import_module(\"skillforge-closeout\")")
    text=one(text,f"AUTHORIZED={old}",
                  f"CASES=CASES[:3]+FORGE.CASES[:3]+CASES[3:]+FORGE.CASES[3:]\nAUTHORIZED={old+3}")
    text=one(text,"    heat_rows=[]","    heat_rows=[]\n    forge_rows=[]")
    text=one(text,"        if (case,status)==LEGACY:","""
        if case in FORGE.IDS:
            forge_rows.append(row)
            last=b
            continue
        if (case,status)==LEGACY:""")
    text=one(text,"    HEAT.verify_results(heat_rows,revoked)",
                  "    HEAT.verify_results(heat_rows,revoked)\n    FORGE.verify_results(forge_rows,revoked)")
    marker="    need(HEAT.strict_same(json.loads(policy.read_text(),object_pairs_hook=strict),"
    text=one(text,marker,"    FORGE.verify_native(world,last[\"forge_scene\"],a,get_chunk,named_block)\n"
                  "    forge_sites=FORGE.last_policy_sites(last[\"forge_scene\"],a)\n"+marker)
    tail="sites=[dict(kind=\"station\",block=MEK,x=x,y=y,z=z),*heat_sites"+",*ars_sites"+"],layout_preview_plots=[]"
    return one(text,tail,"sites=forge_sites,layout_preview_plots=[]").replace(
        "if i==3 else (0,0)","if case==\"mek_sides_enrich\" else (0,0)")

def patch_closeout_test(text):
    marker="    if (case,status)==v.LEGACY:"
    return one(text,marker,"""
    if case in v.FORGE.IDS:
        n=next(j for j,(k,_) in enumerate(v.FORGE.CASES) if k==case)
        deny=n==3
        r=dict(caseId=case,status=status,luaCalls=1,nativeReads=0 if deny else 1,authChecks=2,
               authorizedBefore=not deny,authorizedAfter=not deny,scopeStable=True,fixtureUnchanged=True,
               generatedCandidate=n==1,modelUsed=False,nativeApi="workshop.powah.orb" if n%2 else "numen.scan.block",
               observationTick=-1 if deny else t)
    elif (case,status)==v.LEGACY:""").replace("PASS fourteen-case order: previous nine plus five Ars receipts, one shared exact-scope revocation",
                   "PASS eighteen-case aggregate order and single revocation").replace(
                       "6 if i==3 else 0","6 if case==\"mek_sides_enrich\" else 0").replace(
                       "5 if i==3 else 0","5 if case==\"mek_sides_enrich\" else 0")

def sources():
    result={x.relative_to(HERE).as_posix():x.read_text() for x in sorted((HERE/"src").rglob("*.java"))}
    prototype=(HERE/"prototype/MachineSkillForge.java").read_text()
    result["src/craftai/wave/skillforge/MachineSkillForge.java"]=one(prototype,"package longlong.worksite;",
                                                                         "package craftai.wave.skillforge;")
    return result

def pin_product_to_build(text):
    # Witness packaging includes only freshly compiled QA classes, not the supplied mod JAR.
    return one(text,"*(p for k,p in inputs.items() if k!=PATCHED),*mods]",
        '*(p for k,p in inputs.items() if k!=PATCHED),*mods,Path(os.environ["CRAFTAI_SKILLFORGE_PRODUCT"])]')

def attach_manifest(text):
    need("modId=\"craftai_wave_shared_witness\"" in text,"forge_manifest_base")
    # Product is already installed in the .268 profile; this adds ordering, not another mod.
    if 'modId="longlong_worksite_observer"' not in text:
        text+='\n[[dependencies.craftai_wave_shared_witness]]\nmodId="longlong_worksite_observer"\ntype="required"\nversionRange="[0.2.1-flint-trial-nf268]"\nordering="AFTER"\nside="BOTH"\n'
    return text

def overlay_outputs(base):
    """Parent materializer may call this exact hook. Still requires a reviewed new run ID/ref and locked hashes."""
    out=dict(base)
    out[HOST]=inject_host(out[HOST])
    for key,val in sources().items():
        need(key not in out,"forge_source_collision")
        out[key]=val
    out["build-witness.py"]=pin_product_to_build(out["build-witness.py"])
    out["resources/META-INF/neoforge.mods.toml"]=attach_manifest(out["resources/META-INF/neoforge.mods.toml"])
    out["verify-shared.py"]=inject_closeout(out["verify-shared.py"])
    out["test-closeout.py"]=patch_closeout_test(out["test-closeout.py"])
    out["skillforge-closeout.py"]=(HERE/"closeout.py").read_text()
    return out
