#!/usr/bin/env python3
"""Closeout must have real Anvil barrel contents after the native process exits."""
import json
from pathlib import Path
import re
import sys
from read_native import WorldReader, nbt, not_locked, need

TICKS = 1200
ENERGY = 2_000_000
MAX_PAIRS = 96
CASES = ("surface", "trench", "wrong_face")
SURFACE = ((1,0,0),(2,0,0))
TRENCH = ((0,-1,0),(0,-2,0),(1,-2,0),(2,-2,0),(3,-2,0),(3,-1,0))

def strict(pairs):
    result = {}
    for k,v in pairs:
        need(k not in result, "duplicate_key")
        result[k] = v
    return result

def plus(xyz, d):
    return tuple(a+b for a,b in zip(xyz,d,strict=True))

def coords(v):
    need(type(v) is list and len(v)==3 and all(type(i) is int and abs(i)<=30_000_000 for i in v)
         and -2048<=v[1]<=2047,"bad_coords")
    return tuple(v)

def integer(value, lower, upper):
    need(type(value) is int and lower<=value<=upper,"bad_number")
    return value

def verify(game, run):
    need(re.fullmatch(r"[a-f0-9]{16}",run),"bad_run")
    world_name="craftai-powah-wire-"+run
    game=game.resolve(strict=True)
    trace=game/"powah-wiring-private.jsonl"
    need(trace.is_file() and not trace.is_symlink() and trace.stat().st_size < 96*1024,"bad_private_trace")
    rows=[json.loads(line,object_pairs_hook=strict) for line in trace.read_text().splitlines()]
    need([r["event"] for r in rows]==["launch","fixture","start","lane","lane","lane","saved"],"bad_private_trace_order")
    launch,fixture,clock,*values=[r["data"] for r in rows]
    need(launch==dict(run=run,world=world_name,mode="single_thin_creative",models=0),"wrong_launch")
    scale=integer(fixture["scaled_fe"],1,ENERGY//MAX_PAIRS)
    need(fixture==dict(recipe="powah:energizing/energized_steel",scaled_fe=scale,output_count=2,
                      initial_source_per_lane=ENERGY,window=TICKS,input_limit=MAX_PAIRS,
                      source_setup="precharged_normal_cell_only"),"wrong_fixture")
    start=integer(clock["tick"],1,10_000)
    stop=start+TICKS
    need(values[-1]==dict(tick=stop,window=TICKS),"wrong_closed_window")
    lanes=values[:-1]
    need([r["lane"] for r in lanes]==list(CASES),"bad_lanes")
    anchors=[coords(n["anchor_xyz"]) for n in lanes]
    need(anchors[1]==plus(anchors[0],(0,0,16)) and anchors[2]==plus(anchors[0],(0,0,-16)),"wrong_parallel_layout")
    world=game/"saves"/world_name
    saves=world.parent
    need(not saves.is_symlink() and world.is_dir() and not world.is_symlink()
         and len([x for x in saves.iterdir() if x.is_dir()])==1 and not_locked(world/"session.lock"),"save_locked_or_not_unique")
    level=nbt(world/"level.dat")["Data"]
    need(level["GameType"]==1 and not level["allowCommands"] and level["LevelName"]==world_name,"wrong_closed_world")
    native=WorldReader(world)
    verdicts=[]
    for a,r,case in zip(anchors,lanes,CASES,strict=True):
        wrong=case=="wrong_face"; trench=case=="trench"
        profile=TRENCH if trench else SURFACE
        expected_face="up" if wrong else "down" if trench else "west"
        dest=plus(a,(4,0,2))
        need(coords(r["barrel_xyz"])==dest and r["start"]==start and r["end"]==stop
             and r["cables"]==len(profile) and r["exposed"]==(0 if trench else 2)
             and r["clear_maintenance_cells"]==5 and r["isolated_backing_cables"]==(1 if wrong else 0) and r["bound"] is True
             and r["live_receiver"] is (not wrong) and r["face"]==expected_face
             and r["source_side"]==("down" if trench else "east"),"wrong_frozen_lane")
        need(native.block(a)["Name"]=="powah:energy_cell_nitro","wrong_saved_source")
        rod=native.block(plus(a,(3,0,0)))
        need(rod["Name"]=="powah:energizing_rod_starter" and rod["Properties"]["facing"]==expected_face,
             "wrong_saved_rod")
        need(native.block(plus(a,(4,0,0)))["Name"]=="powah:energizing_orb","wrong_saved_orb")
        for p in profile:
            need(native.block(plus(a,p))["Name"]=="powah:energy_cable_starter","wrong_saved_cable")
        if wrong:
            backing=(3,1,0)
            need(native.block(plus(a,backing))["Name"]=="powah:energy_cable_starter","wrong_negative_backing")
            # The sole non-air adjacent cell below the stub is the wrong-facing rod.
            for p in ((2,1,0),(4,1,0),(3,2,0),(3,1,-1),(3,1,1)):
                need(native.block(plus(a,p))["Name"]=="minecraft:air","saved_negative_backing_not_isolated")
            need(all(sum(abs(x-y) for x,y in zip(p,backing,strict=True))>1 for p in profile),
                 "negative_backing_touches_powered_cable")
        for x in range(5):
            for y,k in ((-1,"stone"),(0,"air"),(1,"air")):
                need(native.block(plus(a,(x,y,1)))["Name"]==f"minecraft:{k}","saved_access_not_clear")
        if trench:
            for x in (1,2):
                need(native.block(plus(a,(x,-1,0)))["Name"]=="minecraft:stone","uncovered_trench")
        need(native.block(dest)["Name"]=="minecraft:barrel","wrong_saved_barrel")
        barrel=native.tile(dest,"minecraft:barrel")
        persisted=barrel.get("Items",[])
        need(type(persisted) is list and len(persisted)<=27,"saved_barrel_shape")
        slots=set()
        saved=0
        for row in persisted:
            slot=integer(row["Slot"],0,26)
            need(slot not in slots and row["id"]=="powah:steel_energized" and not row.get("components"),
                 "unrelated_or_duplicate_saved_output")
            saved+=integer(row["count"],1,64)
            slots.add(slot)
        batch=integer(r["batches"],0,MAX_PAIRS)
        fed=integer(r["fed_pairs"],1,MAX_PAIRS)
        got=integer(r["collected"],0,2*MAX_PAIRS)
        need(saved==got==r["barrel_count"]==batch*2,"actual_delivery_disagrees")
        need(r["iron_left"]==r["gold_left"]==fed-batch and fed-batch in (0,1),"material_accounting")
        first=integer(r["first_elapsed"],-1,TICKS)
        last=integer(r["last_elapsed"],-1,TICKS)
        need((batch==0 and first==last==-1) or (batch>0 and 1<=first<=last<=TICKS),"bad_completion_clock")
        residual=[integer(r[k],0,ENERGY) for k in ("rod_end","orb_end","cable_end")]
        peaks=[integer(r[k],0,ENERGY) for k in ("rod_peak","orb_peak","cable_peak")]
        backing=[integer(r[k],0,ENERGY) for k in ("backing_end","backing_peak")]
        need(backing==[0,0],"negative_backing_energized")
        need(all(x<=y for x,y in zip(residual,peaks,strict=True)),"bad_live_energy_series")
        drawn=ENERGY-integer(r["source_end"],0,ENERGY)
        balanced=drawn==batch*scale+sum(residual)
        if wrong:
            state="wrong_face_blocked" if got==0 and peaks[0]==peaks[1]==0 and balanced else "negative_failed"
        else:
            state=("verified_native_production" if got>0 and drawn>=batch*scale and balanced
                   and (peaks[0]>0 or peaks[1]>0) else "not_proved")
        verdicts.append((case,state,got,batch,drawn,balanced,len(profile),r["exposed"],5,first,last,fed-batch))
    # A live save opened again or replaced before closeout cannot pass.
    need(not_locked(world/"session.lock"),"world_relocked")
    print(f"PASS powah_saved_barrels_and_layout same_server_window_ticks={TICKS} live_recipe_fe={scale}")
    for case,state,got,batch,drawn,balanced,cables,visible,maintenance,first,last,left in verdicts:
        print(f"MEASURE {case} status={state} steel={got} batches={batch} source_draw_fe={drawn} "
              f"energy_conserved={str(balanced).lower()} cables={cables} exposed={visible} maintenance_cells={maintenance} "
              f"isolated_unpowered_backing={str(case=='wrong_face').lower()} "
              f"first_tick={first} last_tick={last} unfinished_pairs={left} items_per_1000_ticks={got*1000/TICKS:.3f}")
    passed=[r[1] for r in verdicts]==["verified_native_production","verified_native_production","wrong_face_blocked"]
    if not passed:
        print("RESULT comparison_not_proved")
        return 2
    print("PASS powah_both_layouts_produced_and_wrong_face_blocked")
    return 0

if __name__=="__main__":
    if len(sys.argv)!=3: raise SystemExit("usage: verify.py CLEAN_EXIT_GAME_DIR RUN_ID")
    try:
        raise SystemExit(verify(Path(sys.argv[1]),sys.argv[2]))
    except Exception:
        print("FAIL wiring_native_closeout",file=sys.stderr)
        raise SystemExit(1) from None
