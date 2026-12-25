"""Normalize existing ActivityTrace JSONL. Missing signals remain unavailable."""
from __future__ import annotations
import bisect
import datetime
from pathlib import Path
from .archive import EvidenceError, lines, read_json, save


def seconds(value):
    return datetime.datetime.fromisoformat(value.replace("Z", "+00:00")).timestamp()


def import_trace(source: Path, output: Path, control=None):
    raw = []
    issues = []
    summary_path = Path(str(source).removesuffix(".events.jsonl") + ".summary.json")
    integrity = read_json(summary_path) if summary_path.exists() else None
    if integrity is None:
        issues.append("JFR integrity summary unavailable")
    elif not integrity.get("completeCapture"):
        issues.append("JFR integrity check incomplete: " + str({k:v for k,v in integrity.items()
                      if k in ("eventsTruncated", "jfrDataLossEvents", "producerErrors", "missingSequencesInsideWindow", "limitReached", "dedupCacheEvictions")}))
    try:
        for event in lines(source):
            raw.append(event)
    except EvidenceError as failure:
        issues.append(str(failure))
    if integrity is not None and integrity.get("events") != len(raw):
        issues.append("export integrity event count differs from retained JSONL")
    if not raw:
        raise EvidenceError("no retained ActivityTrace points")
    identities = {(x["world"], x["incarnation"], x["capture"]) for x in raw}
    if len(identities) != 1:
        raise EvidenceError("mixed captures or rollback branches")
    world, incarnation, capture = identities.pop()
    by_sequence = {}
    for point in raw:
        seq = point["sequence"]
        if seq in by_sequence and by_sequence[seq] != point:
            raise EvidenceError("conflicting trace sequence")
        by_sequence[seq] = point
    raw = sorted(by_sequence.values(), key=lambda x:x["sequence"])
    starts = [e for e in raw if e["component"] == "capture" and e["phase"] == "START"]
    ends = [e for e in raw if e["component"] == "capture" and e["phase"] == "END"]
    stops = [e for e in raw if e["component"] == "labour-control" and e["phase"] == "STOP"]
    if len(starts) != 1:
        raise EvidenceError("capture metadata missing; use legacy import with its retained roster")
    meta = starts[0]["facts"]
    if not meta.get("processInstance"):
        raise EvidenceError("process identity unavailable; do not merge unrelated sources")
    if not ends:
        issues.append("missing terminal trace seal")
    if ends and (ends[-1]["facts"].get("limitReached") or ends[-1]["facts"].get("droppedEvents")):
        issues.append("native event limit")
    if any(e["phase"] in ("PRODUCER_ERROR", "SAMPLE_FAILED") for e in raw):
        issues.append("producer observation failure")
    if ends and ends[-1]["facts"].get("evictedKeys",0):
        issues.append("bounded observation cache evictions")
    stop_reason = stops[-1]["reason"] if stops else "UNSEALED"
    if stop_reason not in ("DURATION", "OPERATOR_STOP"):
        issues.append("capture termination: " + stop_reason)
    # Several towns can publish within one tick. Collapse those anchors before
    # interpolation, and seal the last segment with the controller's terminal tick.
    anchor_times = {}
    for e in raw:
        if e["tick"] >= 0 and (e["component"] in ("labour-cohort", "labour-control")
                or e["component"] == "capture" and e["phase"] == "HEARTBEAT"):
            anchor_times.setdefault(e["tick"], []).append(seconds(e["at"]))
    anchors = sorted((sum(values)/len(values), tick) for tick, values in anchor_times.items())
    if len(anchors) < 2:
        if not control or control["endTick"] <= control["startTick"]:
            raise EvidenceError("insufficient clock observations; raw capture preserved")
        anchors = [(seconds(starts[0]["at"]), control["startTick"]),
                   (seconds((stops or ends or raw)[-1]["at"]), control["endTick"])]
        issues.append("insufficient heartbeat anchors; estimated clock from control endpoints")
    if any(b[1] < a[1] for a,b in zip(anchors, anchors[1:])):
        raise EvidenceError("game clock rewound inside a capture")
    times = [a[0] for a in anchors]
    def tick_at(point):
        if point["tick"] >= 0:
            return point["tick"]
        t = seconds(point["at"])
        i = max(0, min(len(anchors)-2, bisect.bisect_right(times,t)-1))
        a,b = anchors[i:i+2]
        return a[1] if b[0] == a[0] else a[1] + (t-a[0])*(b[1]-a[1])/(b[0]-a[0])
    residents = {}
    first_home_sample = {}
    for point in raw:
        if point["component"] != "labour-resident":
            continue
        home, actor = point["settlement"], point["facts"]["resident"]
        first_home_sample.setdefault(home, point["tick"])
        residents.setdefault(actor, dict(resident=actor, settlement=home, first_seen=point["tick"],
                                        schedule=dict(day_ticks=meta["dayTicks"], work=[[0,meta["workTicks"]]])))
    if not residents:
        raise EvidenceError("resident roster missing; raw capture retained as SAVED_INCOMPLETE, denominator unavailable")
    begin = meta["startTick"]
    finish = stops[-1]["facts"]["endTick"] if stops else max(e["tick"] for e in raw)
    if control:
        begin, finish = control["startTick"], control["endTick"]
    members = []
    for actor, member in residents.items():
        if member["first_seen"] > first_home_sample[member["settlement"]]:
            member["from_tick"] = member["first_seen"]
            issues.append("roster changed; membership begins at first observed publication")
        members.append(member)
    if len(members) != meta.get("selectedResidents", len(members)):
        issues.append("selected resident roster incomplete or changed")
    manifest = dict(schema=1, identity=dict(world=world, incarnation=incarnation, process=meta["processInstance"],
                    capture=capture, version=meta.get("modVersion", "unknown"),source_tree=meta.get("sourceTree", "unavailable")), window=dict(start=begin,end=finish),
                    members=members, complete=not issues, termination=stop_reason, issues=sorted(set(issues)),
                    accuracy=dict(authority="owner publications with snapshot recovery; negative ticks calibrated from heartbeat",
                                  phases="on-demand samples; held only to next100tick cadence plus50tick tolerance",
                                  availability="confirmed eligibility points, estimated durations, not final work admission"))
    events = []
    previous_transition = {}
    previous_seq = None
    previous_point = None
    for point in raw:
        tick = tick_at(point)
        if previous_seq is not None and point["sequence"] != previous_seq + 1:
            gap_tick = tick_at(previous_point)
            events.append(dict(id=f"gap:{previous_seq}",kind="gap",tick=gap_tick,sequence=previous_seq+0.5,reason="TRACE_SEQUENCE_GAP"))
            manifest["complete"] = False
            manifest["issues"].append("trace sequence gap")
        previous_seq, previous_point = point["sequence"], point
        component, facts, phase = point["component"], point["facts"], point["phase"]
        actor = point["actor"] or facts.get("resident", "")
        if not actor and component == "authority":
            actor = point["reference"]
        base = dict(id=f"{capture}:{point['sequence']}",tick=tick,sequence=point["sequence"],
                    settlement=point["settlement"],resident=actor,execution=point["execution"],
                    generation=point.get("generation"))
        if phase in ("PRODUCER_ERROR", "SAMPLE_FAILED"):
            events.append(dict(base, kind="gap", resident="", reason="PRODUCER_OBSERVATION_FAILED"))
        elif component == "labour-resident":
            previous_transition.setdefault(actor, facts.get("transitionKey", ""))
            state = dict(domain=facts["domain"],pending=facts["pending"],alive=facts["alive"],execution=point["execution"])
            if facts["authorityKnown"]:
                events.append(dict(base,kind="authority",state=state))
            else:
                events.append(dict(base,kind="gap",reason="AUTHORITY_NOT_OBSERVED"))
            events.append(dict(base,id=base["id"]+":availability",kind="availability",available=facts.get("available"),
                               valid_until=tick+150,basis=facts["availabilityBasis"]))
            if facts.get("requestKey"):
                events.append(dict(base, id=base["id"]+":assignment", kind="assignment", request_key=facts["requestKey"]))
            action = facts["phase"]
            if "routeArrivalTick" in facts:
                action = ("ROUTE_TIMER:" if tick < facts["routeArrivalTick"] else "OVERDUE_ROUTE_CONFIRMATION:") + action
            events.append(dict(base,id=base["id"]+":phase",kind="phase",state=action,valid_until=tick+150))
            events.append(dict(base,id=base["id"]+":obligation",kind="obligation",facts=facts,valid_until=tick+150))
        elif component == "authority" and actor in residents:
            transition = "PUBLICATION"
            key = facts.get("transitionKey")
            if key and actor in previous_transition and key != previous_transition[actor]:
                transition = facts.get("transitionKind","OTHER")
            if key:
                previous_transition[actor] = key
            events.append(dict(base,kind="authority",transition=transition,transition_key=key,
                               state=dict(domain=point["activity"] if phase in ("ACTIVE","HANDOFF") else "NO_CURRENT_GRANT",
                                          pending=phase=="HANDOFF",alive=phase!="DEAD",execution=point["execution"]),
                               facts=facts))
        elif component == "labour-request" and phase in ("ADMITTED", "RETAINED_PLAN"):
            events.append(dict(base, kind="request", request_key=facts["requestKey"], quantity=facts["quantity"],
                               item=facts["item"], accepted=True, admission_observed=phase=="ADMITTED", producer=facts["producer"], plan=facts["plan"],
                               captured_tick=facts.get("capturedTick")))
        elif component in ("owner-continuation", "owner-service"):
            events.append(dict(base,kind="wait_transition",phase=phase,source=component,
                               reason=point["reason"],facts=facts))
        elif component == "equipment":
            events.append(dict(base,kind="equipment_observation",phase=phase,
                               equipment=point["reference"],revision=point["revision"],facts=facts))
        elif point["kind"] == "DECISION":
            events.append(dict(base,kind="decision",reason=point["reason"] or "UNSPECIFIED",source=component,
                               decision_key=facts.get("resultKey",point["reference"]),observed_inputs=facts,
                               phase=phase,revision=point["revision"],reference=point["reference"]))
        elif component == "economic-calculation":
            service = facts.get("service",{})
            events.append(dict(base,kind="planning",calculation_key=facts["resultKey"],phase=phase,
                               captured_tick=facts.get("capturedTick"),scope=facts.get("scope"),
                               failure=facts.get("failure"),reply_ready=facts.get("replyReady"),uncertain=facts.get("uncertain"),
                               queued_nanos=service.get("queuedNanos"),running_nanos=service.get("runningNanos"),
                               cpu_nanos=service.get("completedSliceCpuNanos"),ready_nanos=service.get("readyUnobservedNanos"),
                               work_limit=True if "WORK_LIMIT" in phase else None,
                               stale=True if "STALE" in phase else None, rejected=True if "REJECT" in phase else None,
                               admitted=True if "ADMIT" in phase else None))
        elif component == "field-effect" and point["kind"] == "EVENT":
            events.append(dict(base,kind="operation",confirmed=point["reason"]=="OWNER_APPLIED",
                               outcome=phase,result_key=point["reference"],request_key=facts.get("sourceRequest"),work_result_key=facts.get("workResultKey")))
        elif component == "resource" and point["kind"] == "EVENT" and phase in ("STATION_RECIPE", "STATION_MANUFACTURE"):
            events.append(dict(base,kind="result",confirmed=point["reason"]=="APPLIED",outcome=phase,
                               result_key=facts["resultKey"],item=facts["item"],quantity=facts["quantity"],
                               intent_key=facts.get("intentKey"),lot=facts.get("output"),time_basis="PRODUCTION_OPERATION_TICK"))
        elif point["kind"] == "EVENT" and (component in ("transfer", "resource-consumption", "meal-consequence")
                or component == "resource" and phase in ("STATION_FUEL", "STATION_REPAIR")):
            applied = point["reason"] in ("APPLIED", "STOCK_CONFIRMED", "NUTRITION_APPLIED")
            if applied:
                events.append(dict(base, kind="effect", result_key=facts.get("resultKey", point["reference"]),
                                   outcome=component+":"+phase, confirmed=True, inputs=facts))
        elif component == "resource" and point["kind"] == "EVENT" and phase == "EXTRACTION_ACCRUED":
            events.append(dict(base,kind="result",confirmed=point["reason"]=="APPLIED",outcome="EXTRACTION",
                               result_key=facts.get("resultKey",point["reference"]),item=facts.get("item","UNKNOWN_ITEM"),
                               quantity=facts.get("quantity",0),lot=facts.get("lot"),request_key=facts.get("sourceRequest"),
                               work_result_key=facts.get("workResultKey"),time_basis="STOCK_PUBLICATION_INTERPOLATED" if point["tick"] < 0 else "OWNER_TICK"))
    effects = {e["work_result_key"]: e for e in events if e["kind"] == "operation" and e.get("work_result_key")}
    for event in events:
        if event["kind"] == "result" and event.get("work_result_key") in effects:
            effect = effects[event["work_result_key"]]
            if event["settlement"] != effect["settlement"]:
                raise EvidenceError("work/result owner mismatch")
            event.update(tick=effect["tick"], effect_correlated=True, time_basis="FIELD_EFFECT_TICK")
    if not ends or (integrity and integrity.get("eventsTruncated")):
        events.append(dict(id="truncated-tail", kind="gap", tick=max(tick_at(e) for e in raw), reason="UNSEALED_TAIL"))
    return save(output,manifest,events)
