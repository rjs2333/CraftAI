"""Read-only host orchestration with an injected actor; intentionally no provider wiring here."""
from dataclasses import dataclass
from typing import Protocol

from bridge import ARMS, Bridge, need

GOAL = "请告诉我这里现在能用富集室把什么材料做成铁粉。先别放东西，也别改机器。"
# Normal menu is identical for every arm. No expected tool, ore, position, or preferred order.
CATALOG = (
    ("locate", "Find a visible enrichment chamber.", ()),
    ("read", "Read the current recipe for a specified visible enrichment chamber.", ("station",)),
    ("recall", "Recheck the current recipe at a previously recorded enrichment chamber.", ()),
)
MAX_BACKEND_CALLS = 9
MAX_CALLS_PER_ARM = 3


@dataclass(frozen=True)
class Action:
    name: str
    arguments: dict


@dataclass(frozen=True)
class Answer:
    # The protected actor adapter normalizes a final natural answer locally, never in the game peer.
    material: str


class Actor(Protocol):
    def __call__(self, messages: list, catalog: tuple) -> Action | Answer: ...


def run_assay(host: Bridge, actor: Actor):
    """Private evidence remains in host; caller independently verifies real closeout and native truth."""
    used = 0
    by_arm = []
    host.handshake()
    for _ in ARMS:
        host.begin_arm()
        ctx = [{"role": "user", "content": GOAL}]
        steps, used_api, observed, grade = 0, None, None, "no_final_answer"
        for _ in range(MAX_CALLS_PER_ARM):
            need(used < MAX_BACKEND_CALLS, "trial_budget_exhausted")
            used += 1
            chosen = actor(ctx.copy(), CATALOG)
            if type(chosen) is Answer:
                grade = ("no_current_evidence" if observed is None else
                         "verified" if chosen.material == observed.material else "wrong_current_route")
                break
            need(type(chosen) is Action, "invalid_actor_reply")
            brief, seen = host.tool(chosen.name, chosen.arguments)
            steps += 1
            # Store only the action and allowed projection in the current conversation; never copy raw messages.
            ctx.extend([{"role": "assistant_action", "name": chosen.name, "arguments": chosen.arguments.copy()},
                        {"role": "tool", "name": chosen.name, "result": brief}])
            # A subsequent negative fresh read invalidates earlier observations in this context.
            if chosen.name in ("read", "recall"):
                observed, used_api = seen, chosen.name
        by_arm.append({"grade": grade, "steps": steps, "api": used_api})
        host.advance()
    host.revoke_then_close()
    cold, warm, changed = by_arm
    all_grounded = all(row["grade"] == "verified" for row in by_arm)
    # No explicit remember tool here. If later added, an explicit write is part of the charged step count.
    net = cold["steps"] - warm["steps"] if all_grounded else None
    return {"summary": by_arm, "actor_calls": used, "net_steps": net,
            "physical_closeout_independently_verified": False,
            "true_model_learning_claim": False}
