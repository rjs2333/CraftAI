"""Dormant protected-host entry. No network at import; only exact approved Test-Lab run may instantiate."""
from hashlib import sha256
import json
import os
from pathlib import Path
import re
import stat
import sys

from roundtrip import Reject, Transaction, need

REPO="rjs2333/CraftAI-Test-Lab"
REF=REPO+"/.github/workflows/craftai-live-enrichment-primary.yml@refs/heads/main"
PINS={"client.py":"eb991872f1a973f2cf0e93a92d77c0a75db8f7c820c5f2ddeffe06ecbfcbe1e6",
      "wire.py":"4fffc4b95a439a5c5c716399f8496886ba9afbb4a10b975505272b7d98941f45"}
HEX=re.compile("[a-f0-9]{40}")
REASONS={
    "primary_configuration_missing":"primary_configuration_missing",
    "primary_configuration_invalid":"primary_configuration_invalid",
    "one_primary_attempt_not_delivered_or_unconfirmed":"primary_transport_unconfirmed",
    "primary_did_not_return_200":"primary_http_rejected",
    "primary_response_size":"primary_response_size",
    "invalid_json":"primary_json_rejected","duplicate_field":"primary_json_rejected",
    "wrong_or_unreported_model":"primary_model_identity",
    "usage_missing_or_out_of_bound":"primary_usage_rejected",
    "invalid_choices":"primary_choices_rejected","no_assistant_reply":"primary_role_rejected",
}
ALLOW={
    "workflow_not_approved","grant_not_exact","locked_adapter_invalid","phase_already_claimed","wire_shape",
    "first_no_single_read_tool","first_wrong_tool_frame","first_tool_outside_allowlist","bad_tool_arguments",
    "wrong_initial_context","closed_receipt_required","receipt_shape","final_no_answer","final_unrecognized_field",
    "final_wrong_or_ambiguous_material","request_body_cap",
} | set(REASONS.values())


def gate(env, candidate):
    required={"GITHUB_ACTIONS":"true","GITHUB_REPOSITORY":REPO,"GITHUB_REF":"refs/heads/main",
              "GITHUB_EVENT_NAME":"workflow_dispatch","GITHUB_RUN_ATTEMPT":"1","GITHUB_WORKFLOW_REF":REF,
              "GITHUB_JOB":"primary","RUNNER_ENVIRONMENT":"github-hosted","LIVE_APPROVAL":"success",
              "LIVE_KEYLESS_STAGE":"success","LIVE_BUDGET_APPROVED":"true"}
    sha=env.get("GITHUB_SHA","")
    run=env.get("GITHUB_RUN_ID","")
    need(all(env.get(k)==v for k,v in required.items()) and env.get("RUNNER_DEBUG")!="1"
         and HEX.fullmatch(sha) and HEX.fullmatch(candidate)
         and sha==env.get("GITHUB_WORKFLOW_SHA")==env.get("LIVE_REVIEWED_WORKFLOW_SHA")
         and candidate==env.get("LIVE_REVIEWED_GAME_SHA")
         and re.fullmatch("[1-9][0-9]{0,19}",run),"workflow_not_approved")
    need(env.get("LIVE_EXACT_GRANT")==f"{run}:{sha}:{candidate}","grant_not_exact")
    return run,sha


def locked(root):
    need(root.is_absolute() and root.resolve()==root and all(
        (root/n).is_file() and not (root/n).is_symlink()
        and sha256((root/n).read_bytes()).hexdigest()==expect for n,expect in PINS.items()),"locked_adapter_invalid")
    sys.path.insert(0,str(root))
    import client,wire
    sys.path.pop(0)
    need(Path(client.__file__)==root/"client.py" and Path(wire.__file__)==root/"wire.py"
         and (client.INPUT_CAP,client.OUTPUT_CAP,client.BODY_CAP,client.RESPONSE_CAP)==(4096,128,3072,32768),"locked_adapter_invalid")
    return client,wire


class Protected:
    def __init__(self,env,candidate,adapters,fence):
        self.run,self.sha=gate(env,candidate) # no credential value has been touched at this point
        self.client,self.wire=locked(adapters)
        self.fence=fence
        mode=fence.stat()
        need(fence.is_absolute() and fence.resolve()==fence and mode.st_uid==os.getuid()
             and stat.S_IMODE(mode.st_mode)==0o700,"workflow_not_approved")
        self.model,self.key=env.get("APPROVED_PRIMARY_MODEL"),env.get("APPROVED_PRIMARY_KEY")
        try: self.host,self.path=self.client.primary_route(env.get("APPROVED_PRIMARY_URL"),self.model,self.key)
        except self.wire.Rejected as err: raise Reject(REASONS.get(err.args[0],"wire_shape")) from None
        self.started=0
        self.accepted=0

    def __call__(self,phase,messages,tools):
        need((self.started,self.accepted,phase) in {(0,0,"first"),(1,1,"final")},"phase_already_claimed")
        data={"model":self.model,"messages":messages,"max_tokens":128,"stream":False}
        if phase=="first": data|={"tools":tools,"tool_choice":"auto"}
        body=self.wire.canonical(data)
        need(len(body)<=3072,"request_body_cap")
        try: self.wire.save(self.fence/(phase+".claimed"),self.wire.canonical({"run":self.run,"phase":phase}))
        except OSError: raise Reject("phase_already_claimed") from None
        self.started+=1
        try:
            # Existing pinned client: one direct HTTPS 443 with system certificate checks, no proxy/redirect/retry/backup.
            response=self.client.send(self.host,self.path,self.key,body)
            finish,msg,_=self.client.extract(response,self.model)
        except self.wire.Rejected as err: raise Reject(REASONS.get(err.args[0],"wire_shape")) from None
        self.accepted+=1
        return finish,msg


def masked_failure(exc):
    return exc.args[0] if type(exc) is Reject and len(exc.args)==1 and type(exc.args[0]) is str and exc.args[0] in ALLOW else "native_or_local_failure"


def main(args):
    # Fixed CLI provided by the reviewed protected workflow, never task text or artifact-controlled options.
    account=None
    transaction=None
    try:
        need(len(args)==1,"workflow_not_approved")
        candidate=args[0]
        gate(os.environ,candidate)
        from prepare import fixed_plan,plan_contents
        enclosing,work,src,j21,j25,fence,nonce=plan_contents(fixed_plan(),candidate)
        adapters=Path(os.environ.get("LIVE_ADAPTERS_DIR",""))
        # Enclosing/game only ever run through the audited launcher with static environment and close_fds.
        need(fence!=work and work not in fence.parents and enclosing.parent not in fence.parents,"workflow_not_approved")
        account=Protected(os.environ,candidate,adapters,fence)
        transaction=Transaction(account)
        sys.path.insert(0,str(Path(__file__).resolve().parent.parent/"enrichment-single-isolated"))
        import outer
        outer.main(enclosing,work,src,j21,j25,nonce,transaction)
        return 0
    except Exception as exc:
        print(json.dumps({"result":"failed_closed","reason":masked_failure(exc),
                          "provider_attempts_started":account.started if account else 0,
                          "provider_responses_passed_wire_contract":account.accepted if account else 0,
                          "fresh_native_receipt_prepared_for_final":bool(transaction and transaction.attempted_return)},
                         sort_keys=True,separators=(",",":")))
        return 1


if __name__=="__main__":
    raise SystemExit(main(sys.argv[1:]))
