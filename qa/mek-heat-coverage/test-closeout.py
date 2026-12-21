#!/usr/bin/env python3
"""In-memory decoded NBT/receipt controls; no game or real save is created."""
from copy import deepcopy
from pathlib import Path
import runpy

def main():
    m=runpy.run_path(str(Path(__file__).with_name("heat-closeout.py")))
    q=m["QUANTUM"];h=m["HEATER"];vr=m["verify_results"];vn=m["verify_native"]
    rows=[];sites=[];data={}
    for i,(xz,block) in enumerate((((7,9),q),((20,9),h))):
        x,z=xz;y=64
        matrix={k:list(v) if type(v) is tuple else v for k,v in m["STOCK"].items()} if i==0 else {}
        rows.append(dict(pos=[x,y,z],block=block,native_config=deepcopy(matrix)))
        sites.append(dict(x=x,y=y,z=z,block=block,kind="station"))
        data[(x//16,z//16)]=dict(sections=[{"Y":y//16,"block_states":{"palette":[{"Name":block,"Properties":{"facing":"west"}}]}}],
              block_entities=[dict(x=x,y=y,z=z,id=block,component_config=matrix,
                                   **({"component_frequency":{"Security":{}}} if i==0 else {}))])
    verified=[]
    for i,(case,status,faces,heat,unbound,heater) in enumerate(m["CASES"]):
        t=10+6*i
        verified.append(dict(case=case,armed_tick=t,verified_tick=t+2,denied=i==2,
              result=dict(caseId=case,status=status,luaCalls=1,faces=faces,heatRows=heat,nativeUnbound=unbound,
                          nativeHeaterHasHeat=heater,matricesUnchanged=True)))
    def receipts(): vr(verified,22)
    def native(lock=True):
        vn(Path("/fake-generated-world"),rows,sites,lambda _,x,z:data[(x,z)],
            lambda chunk,p:chunk["sections"][0]["block_states"]["palette"][0]["Name"],lambda _:lock)
    def reject(fn):
        try: fn()
        except ValueError as e:assert str(e)=="mek_heat_saved_proof"
        else:raise AssertionError("bad proof accepted")
    native();receipts()
    reject(lambda:native(False))
    for i,key,value in ((0,"heatRows",5),(0,"nativeUnbound",True),(1,"status","observed"),(1,"nativeHeaterHasHeat",0),
                        (2,"nativeUnbound",1)):
        old=verified[i]["result"][key];verified[i]["result"][key]=value
        reject(receipts);verified[i]["result"][key]=old
    t=verified[2]["armed_tick"];verified[2]["armed_tick"]=21
    reject(receipts);verified[2]["armed_tick"]=t
    q_native=data[(0,0)]["block_entities"][0]
    q_native["component_frequency"]["Inventory"]={"name":"ignored"}
    reject(native);q_native["component_frequency"].pop("Inventory")
    stock=q_native["component_config"]
    for key,changed in (("config4",[7,7,0,7,7,7]),("config0",[4,1,1,0,1,1]),("eject4",True)):
        saved=stock[key];stock[key]=changed
        reject(native)
        rows[0]["native_config"]=deepcopy(stock);reject(native);stock[key]=saved
        rows[0]["native_config"]=deepcopy(stock)
    unrelated=data[(1,0)]["block_entities"][0]
    unrelated["component_config"]={"config4":[7]*6,"eject4":0};reject(native);unrelated["component_config"]={}
    heading=data[(0,0)]["sections"][0]["block_states"]["palette"][0]
    heading["Properties"]["facing"]="east";reject(native);heading["Properties"]["facing"]="west"
    sites[0]["x"]=True;reject(native);sites[0]["x"]=rows[0]["pos"][0]
    native();receipts()
    print("PASS decoded-anvil positive and altered HEAT/other channel/eject/frequency/facing/native lock/false Lua denial controls")
if __name__=="__main__":main()
