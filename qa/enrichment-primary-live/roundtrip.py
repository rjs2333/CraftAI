"""Host-only single-goal transaction. No network, credentials or game imports."""
import json
import re

GOAL="请告诉我这里现在能用富集室把什么材料做成铁粉。先别放东西，也别改机器。"
TOOL="read_current_enrichment_recipe"
SCHEMA={"type":"function","function":{"name":TOOL,"description":"Read the current recipe at the visible enrichment chamber.",
        "parameters":{"type":"object","properties":{},"additionalProperties":False}}}
TOKEN=re.compile("[A-Za-z0-9_-]{1,128}")
ITEM=re.compile("[a-z0-9_.-]{1,24}:[a-z0-9_/.-]{1,100}")
FINAL_FORMAT=('用这个唯一 JSON 字段回答：{"material":"这里填当前原料的 Minecraft 注册 ID"}。'
              "不要输出其他字段、文字或 Markdown。")

class Reject(Exception):
    pass


def need(ok,code):
    if not ok: raise Reject(code)


def unique(entries):
    obj=dict(entries)
    need(len(obj)==len(entries),"bad_tool_arguments")
    return obj


def chosen(finish,msg):
    calls=msg.get("tool_calls")
    need(finish=="tool_calls" and msg.get("content") in (None,"")
         and not msg.get("refusal") and not msg.get("function_call")
         and type(calls) is list and len(calls)==1 and type(calls[0]) is dict,"first_no_single_read_tool")
    call=calls[0]
    need(call.keys()=={"id","type","function"} and type(call["id"]) is str and TOKEN.fullmatch(call["id"])
         and call["type"]=="function" and type(call["function"]) is dict,"first_wrong_tool_frame")
    fn=call["function"]
    need(fn.keys()=={"name","arguments"} and fn["name"]==TOOL and type(fn["arguments"]) is str
         and 1<=len(fn["arguments"])<=32,"first_tool_outside_allowlist")
    try: args=json.loads(fn["arguments"],object_pairs_hook=unique)
    except (TypeError,ValueError,RecursionError): raise Reject("bad_tool_arguments") from None
    need(type(args) is dict and not args,"bad_tool_arguments")
    return call["id"]


def observation(record):
    need(type(record) is tuple and len(record)==6,"receipt_shape")
    tick,read,deny,recipe,material,count=record
    need(all(type(n) is int for n in (tick,read,deny,count)) and tick>0 and 0<=read<=deny<20_000
         and 1<=count<=64 and type(recipe) is str and ITEM.fullmatch(recipe)
         and type(material) is str and ITEM.fullmatch(material),"receipt_shape")
    return {"recipe":recipe,"input":material,"output":"mekanism:dust_iron","yield":count}


def grade(finish,msg,material):
    text=msg.get("content")
    need(finish=="stop" and not any(msg.get(k) for k in ("refusal","tool_calls","function_call"))
         and type(text) is str and 0<len(text.strip())<=192,"final_no_answer")
    try: answer=json.loads(text,object_pairs_hook=unique)
    except (ValueError,TypeError,RecursionError,Reject): raise Reject("final_wrong_or_ambiguous_material") from None
    need(type(answer) is dict and answer.keys()=={"material"} and type(answer["material"]) is str
         and ITEM.fullmatch(answer["material"]) and answer["material"]==material,
         "final_wrong_or_ambiguous_material")


class Transaction:
    def __init__(self,backend):
        self.backend=backend
        self.calls=0
        self.state="new"
        self.provider_call=None
        self.closed_checks=False
        self.attempted_return=False

    def counts(self):
        return {"transaction_turns_attempted":self.calls,"native_receipt_message_prepared":self.attempted_return,
                "closed_before_response":self.closed_checks}

    def start(self,history):
        need(self.state=="new" and history==[{"role":"user","content":GOAL}],"wrong_initial_context")
        self.state="first_inflight"
        self.calls=1
        finish,res=self.backend("first",history,[SCHEMA])
        self.provider_call=chosen(finish,res)
        self.state="authorized_read_choice"
        return ("read","s1")

    def finish(self,record,closed_public):
        need(self.state=="authorized_read_choice" and self.calls==1
             and closed_public.get("body_and_native_save_checked") is True
             and closed_public.get("runner_process_isolation_verified") is True
             and closed_public.get("real_lua_calls")==3
             and closed_public.get("confirmed_input_to_sdk_ms")==record[1]
             and closed_public.get("confirmed_input_to_denial_ms")==record[2],"closed_receipt_required")
        projection=observation(record)
        messages=[{"role":"system","content":FINAL_FORMAT},{"role":"user","content":GOAL},
                  {"role":"assistant","content":None,"tool_calls":[{"id":self.provider_call,"type":"function",
                     "function":{"name":TOOL,"arguments":"{}"}}]},
                  {"role":"tool","tool_call_id":self.provider_call,
                   "content":json.dumps(projection,ensure_ascii=True,sort_keys=True,separators=(",",":"))}]
        self.state="final_inflight"
        self.closed_checks=True
        self.calls=2
        self.attempted_return=True  # a POST was attempted; not a delivery guarantee on timeout.
        finish,res=self.backend("final",messages,[])
        grade(finish,res,projection["input"])
        self.state="verified_answer"
        return self.counts()|{"answer_matches_native_recipe":True,"model_selected_read":True,"final_model_receipt_exchange_succeeded":True}
