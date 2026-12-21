"""Fixed process-status diagnostics, separate from proof. No raw log, status number or path is exported."""
import subprocess

NBT_STAGES=("level_file","level_missing","level_gzip","level_parse","level_root_fields","player_directory",
            "player_file","player_missing","player_gzip","player_parse","world_metadata","pack_directory","pack_metadata",
            "lock_recheck","player_identity")
NBT_CODES={name:73+i for i,name in enumerate(NBT_STAGES)}
PROGRESS=("receipt_order","receipt_values","locks","policy_absent","nbt_checked","inventory_checked",*NBT_STAGES)
CODES={
    61:"inner_input_driver",62:"inner_client_wait_timeout",63:"inner_client_nonzero",
    64:"inner_input_ledger",65:"inner_cleanup",
    66:"inner_save_receipt",67:"inner_save_values",68:"inner_save_lock",
    69:"inner_save_policy",70:"inner_save_nbt",71:"inner_save_inventory",
    72:"inner_supervisor_unclassified",
    **{number:"inner_"+name for name,number in NBT_CODES.items()},
}
STAGES={"input":61,"client_wait_timeout":62,"client_exit":63,"input_ledger":64,"cleanup":65}
INDEPENDENT={
    "none":"independent_receipt","receipt_order":"independent_values","receipt_values":"independent_lock",
    "locks":"independent_policy","policy_absent":"independent_nbt","nbt_checked":"independent_inventory",
    "inventory_checked":"independent_completed",
    **{name:"independent_"+name for name in NBT_STAGES},
}

def fail_code(report):
    if report.stage == "save_readback":
        if report.save in NBT_CODES: return NBT_CODES[report.save]
        return {"none":66,"receipt_order":67,"receipt_values":68,"locks":69,"policy_absent":70,
                "nbt_checked":71,"inventory_checked":72}.get(report.save,72)
    return STAGES.get(report.stage,72)

def wait_stage(proc,seconds=70):
    try: code=proc.wait(timeout=seconds)
    except subprocess.TimeoutExpired: return "outer_native_close_timeout"
    if type(code) is not int: return "outer_wrapper_unclassified"
    if code==0: return None
    if code<0: return "outer_wrapper_signaled"
    return CODES.get(code,"outer_wrapper_unclassified")
