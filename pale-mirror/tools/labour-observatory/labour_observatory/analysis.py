"""Disjoint authority exposure; phases, eligibility and decisions remain separate axes."""
from __future__ import annotations
from collections import Counter, defaultdict
import math
from .archive import EvidenceError, load
from .reliability import analyze_incidents

ECONOMIC = {"FIELD_HARVEST", "PRODUCTION", "EQUIPMENT_SERVICE", "COURIER", "FORESTRY", "EXTRACTION", "TRANSPORT", "TRADE_TRANSPORT"}


def scheduled(schedule, start, end):
    if schedule is None:
        return None
    day = schedule["day_ticks"]
    def through(tick):
        days, rest = divmod(tick, day)
        return days * sum(b-a for a, b in schedule["work"]) + sum(max(0, min(rest, b)-a) for a, b in schedule["work"])
    return through(end) - through(start)


def authority_state(event):
    if event is None or event["kind"] == "gap":
        return "UNKNOWN"
    state = event["state"]
    if not state.get("alive", True):
        return "DEAD"
    return "HANDOFF" if state.get("pending") else state.get("domain", "UNKNOWN")


def movement_recovery(events, start, end):
    """Relate exact refusal observations to later owner decisions and effects.

    No-path witnesses are scoped to an execution, order, origin and geometry.
    An incomplete archive may still prove a positive recovery; an absent
    decision or receipt cannot prove that an actor is permanently stuck.
    """
    attempts = {}
    outcomes = defaultdict(list)
    for event in events:
        if not start <= event["tick"] < end:
            continue
        execution = (event.get("settlement"), event.get("resident"),
                     event.get("execution"), event.get("generation"))
        if not all(execution[:3]) or execution[3] is None:
            continue
        if event["kind"] == "decision" and event.get("source") == "movement-refusal":
            facts = event.get("observed_inputs", {})
            if facts.get("failure") != "NO_PATH" or not facts.get("order") or not facts.get("origin"):
                continue
            key = execution + (facts["order"], facts["origin"], facts.get("geometryRevision"))
            row = attempts.setdefault(key, dict(settlement=execution[0], resident=execution[1],
                execution=execution[2], generation=execution[3], order=facts["order"], origin=facts["origin"],
                geometry_revision=facts.get("geometryRevision"), first_refusal_tick=event["tick"],
                last_refusal_tick=event["tick"], observations=0, truncated=False))
            row["observations"] += 1
            row["first_refusal_tick"] = min(row["first_refusal_tick"], event["tick"])
            row["last_refusal_tick"] = max(row["last_refusal_tick"], event["tick"])
            row["truncated"] |= facts.get("truncated", False)
        elif event["kind"] == "decision" and event.get("source") == "meal-pickup-recovery":
            outcomes[execution].append(event)
        elif event["kind"] == "effect" and event.get("confirmed") and event.get("outcome") == "meal-consequence:APPLIED":
            outcomes[execution].append(event)
    for observations in outcomes.values():
        observations.sort(key=lambda e: e["tick"])
    comparisons = 0
    for execution_order, row in attempts.items():
        for event in outcomes[execution_order[:4]]:
            comparisons += 1
            if comparisons > 250_000:
                raise EvidenceError("movement-recovery correlation work limit; narrow the capture")
            if event["tick"] < row["last_refusal_tick"]:
                continue
            if event["kind"] == "decision":
                facts = event.get("observed_inputs", {})
                # The same claim could have a new goal; check the exact
                # rejected station list as well as execution generation.
                rejected_goal = facts.get("rejectedGoal")
                if (rejected_goal and rejected_goal in row["order"]
                        and facts.get("geometryRevision") == row["geometry_revision"]
                        and facts.get("origin") == row["origin"]):
                    row.setdefault("recovery_tick", event["tick"])
                    row.setdefault("recovery_destination", facts.get("destination"))
            elif "recovery_tick" in row and event["tick"] >= row["recovery_tick"]:
                row.setdefault("effect_tick", event["tick"])
                row.setdefault("effect_key", event["result_key"])
                row.setdefault("effect_inputs", event.get("inputs", {}))
        row["repeated_same_attempt"] = row["observations"] > 1
        if "effect_tick" in row:
            row["status"] = "RECOVERY_AND_EFFECT_OBSERVED"
        elif "recovery_tick" in row:
            row["status"] = "RECOVERY_OBSERVED_EFFECT_UNKNOWN"
        elif row["repeated_same_attempt"]:
            row["status"] = "REPEATED_REFUSAL_NO_RECOVERY_OBSERVED"
        else:
            row["status"] = "RECOVERY_UNKNOWN"
    return list(attempts.values())


def analyze(path):
    manifest, events, integrity = load(path)
    start, end = manifest["window"]["start"], manifest["window"]["end"]
    by_person = defaultdict(list)
    global_gaps = [e for e in events if e["kind"] == "gap" and not e.get("resident")]
    for event in events:
        if event.get("resident"):
            by_person[event["resident"]].append(event)
    if "coverage_end_tick" in manifest:
        global_gaps.append(dict(kind="gap", tick=manifest["coverage_end_tick"]))
    if len(global_gaps)*len(manifest["members"]) + len(events) > 250_000:
        raise EvidenceError("derived interval work limit; narrow the next capture, raw archive retained")
    people = []
    timeline = []
    phase_rows = []
    for member in manifest["members"]:
        actor = member["resident"]
        lo = max(start, member.get("from_tick", start))
        hi = min(end, member.get("to_tick", end))
        if hi <= lo:
            continue
        authority = [e for e in by_person[actor] if e["kind"] in ("authority", "gap")] + global_gaps
        if manifest.get("intervals_unknown"):
            authority = []
        phase = [e for e in by_person[actor] if e["kind"] == "phase"]
        availability = [e for e in by_person[actor] if e["kind"] == "availability"]
        for sequence in (authority, phase, availability):
            sequence.sort(key=lambda e: (e["tick"], e.get("sequence", 0)))
        boundaries = {lo, hi}
        for event in authority + phase + availability:
            if lo < event["tick"] < hi:
                boundaries.add(event["tick"])
            if event["kind"] in ("phase", "availability"):
                expiry = event.get("valid_until", event["tick"])
                if lo < expiry < hi:
                    boundaries.add(expiry)
        boundaries = sorted(boundaries)
        ai = pi = vi = 0
        current = current_phase = current_available = None
        domains = Counter()
        phases = Counter()
        available = Counter()
        starts = completions = interruptions = 0
        gap_order = (-math.inf, 0)
        transitions_seen = set()
        for event in authority:
            if not (lo <= event["tick"] < hi) or event["kind"] != "authority":
                continue
            transition_key = event.get("transition_key") or event["id"]
            if transition_key in transitions_seen:
                continue
            transitions_seen.add(transition_key)
            transition = event.get("transition")
            starts += transition == "START"
            completions += transition == "COMPLETE"
            interruptions += transition == "INTERRUPT"
        for a, b in zip(boundaries, boundaries[1:]):
            while ai < len(authority) and authority[ai]["tick"] <= a:
                current = authority[ai]
                if current["kind"] == "gap":
                    gap_order = (current["tick"], current.get("sequence", 0))
                ai += 1
            while pi < len(phase) and phase[pi]["tick"] <= a:
                current_phase = phase[pi]
                pi += 1
            while vi < len(availability) and availability[vi]["tick"] <= a:
                current_available = availability[vi]
                vi += 1
            domain = authority_state(current)
            p = "UNKNOWN"
            if current_phase is not None and (current_phase["tick"], current_phase.get("sequence", 0)) >= gap_order and b <= current_phase.get("valid_until", current_phase["tick"]):
                p = current_phase["state"]
            v = "UNKNOWN"
            if current_available is not None and (current_available["tick"], current_available.get("sequence", 0)) >= gap_order and b <= current_available.get("valid_until", current_available["tick"]):
                v = "AVAILABLE" if current_available["available"] is True else "UNAVAILABLE" if current_available["available"] is False else "UNKNOWN"
            if domain == "UNKNOWN":
                p = v = "UNKNOWN"
            domains[domain] += b-a
            phases[domain, p] += b-a
            available[v] += b-a
            execution = current.get("state", {}).get("execution", "") if domain != "UNKNOWN" and current else ""
            if timeline and timeline[-1]["resident"] == actor and timeline[-1]["domain"] == domain and timeline[-1]["phase"] == p and timeline[-1]["availability"] == v and timeline[-1]["execution"] == execution:
                timeline[-1]["end"] = b
            else:
                timeline.append(dict(resident=actor, settlement=member["settlement"], start=a, end=b,
                                     domain=domain, phase=p, availability=v, execution=execution))
                if len(timeline) > 100_000:
                    raise EvidenceError("derived timeline limit; raw archive retained")
        if not math.isclose(sum(domains.values()), hi-lo, abs_tol=1e-6):
            raise EvidenceError("interval balance does not close")
        economic = sum(v for k, v in domains.items() if k in ECONOMIC)
        person = dict(resident=actor, settlement=member["settlement"], name=member.get("name", actor),
                      calendar_ticks=hi-lo, scheduled_ticks=scheduled(member.get("schedule"), lo, hi),
                      domains=dict(domains), economic_ticks=economic, no_assignment_ticks=domains["NO_CURRENT_GRANT"],
                      unknown_ticks=domains["UNKNOWN"], availability_estimated_ticks=dict(available),
                      availability_confirmed_points=sum(lo <= e["tick"] < hi and e["available"] is True for e in availability),
                      availability_continuous_confirmed_ticks=None,
                      starts=starts, completions=completions, interruptions=interruptions,
                      lifecycle_basis="observed committed transition keys only; no missing-event inference",
                      average_economic_concurrency=economic/(hi-lo))
        people.append(person)
        for (domain, p), duration in phases.items():
            phase_rows.append(dict(resident=actor, settlement=member["settlement"], domain=domain, phase=p, ticks=duration))
    settlements = []
    for home in sorted({p["settlement"] for p in people}):
        members = [p for p in people if p["settlement"] == home]
        domains = Counter()
        for member in members:
            domains.update(member["domains"])
        economic = sum(p["economic_ticks"] for p in members)
        settlements.append(dict(settlement=home, residents=len(members), calendar_ticks=sum(p["calendar_ticks"] for p in members),
                                scheduled_ticks=None if any(p["scheduled_ticks"] is None for p in members) else sum(p["scheduled_ticks"] for p in members),
                                domains=dict(domains), economic_ticks=economic,
                                average_economic_concurrency=economic/(end-start)))
    blockers = Counter()
    decisions = []
    for e in events:
        if e["kind"] == "decision" and start <= e["tick"] < end:
            blockers[e["settlement"], e.get("reason", "UNKNOWN")] += 1
            decisions.append(e)
    # A source publication or a transfer is never another productive result.
    results = {}
    duplicate_results = 0
    for e in events:
        if e["kind"] != "result" or not e.get("confirmed") or not start <= e["tick"] < end:
            continue
        key = (e["settlement"], e["result_key"])
        value = (e["item"], e["quantity"], e.get("outcome"))
        if key in results:
            if results[key][0] != value:
                raise EvidenceError("conflicting productive result")
            duplicate_results += 1
        else:
            results[key] = (value, e)
    productivity = []
    for home in sorted({s["settlement"] for s in settlements} | {e["settlement"] for _, e in results.values()}):
        items = Counter()
        counts = Counter()
        correlated = Counter()
        receipt_only = Counter()
        for _, e in results.values():
            if e["settlement"] == home:
                items[e["item"]] += e["quantity"]
                counts[e.get("outcome", "PRODUCED")] += 1
                if e.get("effect_correlated"):
                    correlated[e["item"]] += e["quantity"]
                elif e.get("time_basis") == "STOCK_PUBLICATION_INTERPOLATED":
                    receipt_only[e["item"]] += e["quantity"]
        productivity.append(dict(settlement=home, confirmed_output=dict(items), confirmed_results=dict(counts),
                                 effect_correlated_output=dict(correlated), receipt_time_only_output=dict(receipt_only)))
    requests = {}
    planning = {}
    for event in events:
        if event["kind"] == "request" and event.get("accepted") and event["tick"] < end:
            key = event["settlement"], event["request_key"]
            prior = requests.get(key, {})
            first = prior.get("first_admitted_tick")
            if first is None and event.get("admission_observed", True):
                first = event["tick"]
            requests[key] = dict(event, first_admitted_tick=first,
                                 first_observed_tick=prior.get("first_observed_tick", event["tick"]))
        elif event["kind"] == "planning" and start <= event["tick"] < end:
            key = event["settlement"], event["calculation_key"]
            row = planning.setdefault(key, dict(settlement=key[0], calculation_key=key[1], phases=[], observations=0))
            row["observations"] += 1
            row["scope"] = event.get("scope")
            row["first_observed_tick"] = row.get("first_observed_tick", event["tick"])
            row["last_observed_tick"] = event["tick"]
            for detail in ("captured_tick", "failure", "reply_ready", "uncertain"):
                if event.get(detail) is not None:
                    row[detail] = event[detail]
            if event["phase"] not in row["phases"]:
                row["phases"].append(event["phase"])
            for metric in ("queued_nanos", "running_nanos", "cpu_nanos", "ready_nanos"):
                if event.get(metric) is not None:
                    row[metric] = max(row.get(metric, 0), event[metric])
            for flag in ("work_limit", "stale", "rejected", "admitted"):
                if event.get(flag) is not None:
                    row[flag] = row.get(flag, False) or event[flag]
    # Correlation uses stable request/execution/result identifiers. Never guess lineage from item proximity.
    operations = {}
    for e in events:
        if e["kind"] == "operation" and e.get("confirmed") and start <= e["tick"] < end:
            key = e["settlement"], e["result_key"]
            prior = operations.get(key)
            if prior and (prior.get("outcome"), prior.get("execution")) != (e.get("outcome"), e.get("execution")):
                raise EvidenceError("conflicting completed operation")
            operations.setdefault(key, e)
    linked_results = defaultdict(list)
    linked_starts = defaultdict(list)
    linked_observations = defaultdict(list)
    execution_exposure = Counter()
    for _, e in results.values():
        if e.get("request_key"):
            linked_results[e["settlement"], e["request_key"]].append(e)
    for e in events:
        if e.get("request_key") and e.get("settlement"):
            key = e["settlement"], e["request_key"]
            if e["kind"] == "authority" and e.get("transition") == "START":
                linked_starts[key].append(e)
            elif e["kind"] == "assignment":
                linked_observations[key].append(e)
    for row in timeline:
        execution_exposure[row["settlement"], row["execution"]] += row["end"]-row["start"]
    correlations = []
    for key, request in requests.items():
        home, request_key = key
        admitted = request["first_admitted_tick"]
        origin = admitted if admitted is not None else request["first_observed_tick"]
        linked = linked_results[key]
        assignments = linked_starts[key]
        assigned = min((e["tick"] for e in assignments if e["tick"] >= origin), default=None)
        first_result = min((e["tick"] for e in linked if e["tick"] >= origin), default=None)
        # Owner samples prove a current assignment, not its exact start; preserve that distinction.
        observed = [e for e in linked_observations[key] if e["tick"] >= origin]
        first_observed = min((e["tick"] for e in observed), default=None)
        executions = {e.get("execution") for e in linked + assignments + observed if e.get("execution")}
        exposure = sum(execution_exposure[home, execution] for execution in executions)
        units = sum(e["quantity"] for e in linked if e.get("item") == request.get("item"))
        correlations.append(dict(settlement=home, request_key=request_key, item=request.get("item"),
                                 authorized_quantity=request.get("quantity"), captured_tick=request.get("captured_tick"),
                                 admitted_tick=admitted, first_request_observation_tick=request["first_observed_tick"], observed_assignments=len({e.get("execution") for e in observed}),
                                 confirmed_starts=len(assignments), confirmed_output_quantity=units,
                                 admission_to_start_ticks=None if assigned is None or admitted is None else assigned-admitted,
                                 admission_to_first_assignment_observation_ticks=None if first_observed is None or admitted is None else first_observed-admitted,
                                 admission_to_first_result_ticks=None if first_result is None or admitted is None else first_result-admitted,
                                 correlated_execution_exposure_ticks=exposure if executions else None,
                                 exposure_ticks_per_unit=exposure/units if units and executions else None,
                                 exposure_basis="whole correlated executions; may include other requests, never pure work"))
    effects = {}
    for e in events:
        if e["kind"] == "effect" and e.get("confirmed") and start <= e["tick"] < end:
            key = e["settlement"], e["outcome"], e["result_key"]
            if key in effects and effects[key].get("inputs") != e.get("inputs"):
                raise EvidenceError("conflicting confirmed consequence")
            effects.setdefault(key, e)
    for row in productivity:
        home = row["settlement"]
        row["confirmed_consequences"] = dict(Counter(e["outcome"] for e in effects.values() if e["settlement"] == home))
        row["confirmed_operations"] = dict(Counter(e.get("outcome", "UNKNOWN") for (town, _), e in operations.items() if town == home))
        row["correlated_requests"] = [r for r in correlations if r["settlement"] == home]
    for row in planning.values():
        row["clock_basis"] = "cumulative calculation lifetime wall/CPU nanoseconds; not clipped person-time"
        row["unavailable_metrics"] = [k for k in ("queued_nanos", "running_nanos", "cpu_nanos", "ready_nanos", "work_limit", "stale", "rejected", "admitted") if k not in row]
    return dict(schema=1, identity=manifest["identity"], window=manifest["window"],
                complete=manifest.get("complete", False) and not integrity["issues"],
                accuracy=manifest.get("accuracy", {}), integrity=integrity,
                residents=people, settlements=settlements, timeline=timeline, domain_phases=phase_rows,
                blockers=[dict(settlement=k[0], reason=k[1], observations=n, explained_ticks=None) for k, n in blockers.items()],
                decision_evidence=decisions, movement_recovery=movement_recovery(events, start, end),
                reliability=analyze_incidents(events, start, end, manifest.get("complete", False) and not integrity["issues"]),
                productivity=productivity, requests=list(requests.values()),
                planning=list(planning.values()), correlations=correlations, duplicate_results=duplicate_results,
                knowledge_limits=["Refusals are observations, not explanations of entire idle intervals.",
                                  "Authority exposure is not useful work, travel completion or CPU time.",
                                  "Availability duration is sampled unless an explicit validity interval is supplied.",
                                  "Queue, running, ready and CPU clocks are separate; none is added to person-ticks."])
