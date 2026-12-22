"""Read-only qualification of observed execution obligations and wake events.

The native trace carries current owner publications. This analysis distinguishes
positive witnesses from absent observations, and never directs owner mutations.
"""


def obligation_key(event):
    return event.get("settlement"), event.get("resident"), event.get("execution")


def exact_key(event):
    return (*obligation_key(event), event.get("generation"))


def incident(kind, key, tick, **fields):
    return dict(kind=kind, settlement=key[0], resident=key[1], execution=key[2],
                first_tick=tick, last_tick=tick, **fields)


def analyze_incidents(events, start, end, complete):
    attempts = {}
    obligations = {}
    waits = {}
    stock_waits = {}
    current_stock_wait = {}
    seen_effects = set()
    releases = {}
    equipment = {}
    exclusions = {}
    gaps = []
    result = []
    for event in events:
        tick = event["tick"]
        if tick < start or tick >= end:
            continue
        kind = event["kind"]
        key = obligation_key(event)
        precise = exact_key(event)
        facts = event.get("facts", {})
        if kind == "gap":
            gaps.append(tick)
            continue
        if kind == "obligation" and key[2] and facts.get("authorityKnown") and facts.get("domain") != "NO_CURRENT_GRANT":
            row = obligations.setdefault(key, incident("OBLIGATION_AGE", key, facts.get("obligationStartedAt", tick),
                                                       last_effect_tick=None, last_physical_progress_tick=None,
                                                       previous_position=None, previous_work=None, previous_completed=None))
            row["last_tick"] = tick
            row["generation"] = event.get("generation")
            row["phase"] = facts.get("phase")
            row["job_observed"] = facts.get("jobObserved")
            row["body_phase"] = facts.get("bodyPhase")
            row["availability"] = facts.get("available")
            position = facts.get("position")
            if position and row["previous_position"] and position != row["previous_position"]:
                row["last_physical_progress_tick"] = tick
            if position:
                row["previous_position"] = position
            work = facts.get("workKey")
            done = facts.get("completedMilliWork")
            if work is not None and work == row["previous_work"] and done is not None and row["previous_completed"] is not None and done > row["previous_completed"]:
                row["last_effect_tick"] = tick
            row["previous_work"] = work
            row["previous_completed"] = done
            # A retained stock request and its registration come from the
            # producer/consumer publications, not an inferred idle period.
            request = facts.get("stockWaitKey")
            wait_key = (*precise, request)
            previous_wait = current_stock_wait.get(precise)
            if previous_wait is not None and previous_wait != wait_key and (request or facts.get("jobObserved")):
                stock_waits[previous_wait]["resolved_tick"] = tick
                current_stock_wait.pop(precise)
            if request:
                current_stock_wait[precise] = wait_key
                prior = stock_waits.setdefault(wait_key, incident("STOCK_WAIT", key, tick,
                        generation=precise[-1], dependency=request, owner=facts.get("stockWaitOwner"),
                        no_registration_observations=0, ready_without_service_observations=0))
                prior["last_tick"] = tick
                registration = facts.get("stockWaitRegistration")
                ready = facts.get("stockResultReady")
                prior["registration"] = registration
                prior["result_ready"] = ready
                if registration == "NOT_OBSERVED":
                    prior["no_registration_observations"] += 1
                    if ready is True:
                        prior["ready_without_service_observations"] += 1
                else:
                    prior["last_registered_tick"] = tick
                    prior["no_registration_observations"] = 0
                    prior["ready_without_service_observations"] = 0
        elif kind in ("effect", "result", "operation") and event.get("confirmed") and key in obligations:
            row = obligations[key]
            effect_key = (*key, event.get("result_key"))
            if effect_key not in seen_effects:
                seen_effects.add(effect_key)
                row["last_effect_tick"] = tick
                row["last_effect_key"] = event.get("result_key")
                row["last_tick"] = max(row["last_tick"], tick)
        elif kind == "decision" and event.get("source") == "movement-refusal":
            detail = event.get("observed_inputs", {})
            if detail.get("failure") != "NO_PATH":
                continue
            targets = detail.get("targets")
            # Old trace formats preserve only the exact formatted order. Do
            # not silently collapse different revisions into one target set.
            target = tuple(targets) if targets else (detail.get("order"),)
            physical_key = (*key, target, detail.get("origin"), detail.get("profile"), detail.get("geometryRevision"))
            row = attempts.setdefault(physical_key, incident("ROUTE_ATTEMPT", key, tick,
                         targets=list(target), origin=detail.get("origin"), geometry_revision=detail.get("geometryRevision"),
                         profile=detail.get("profile"), structured_target=bool(targets), publications=set(), revisions=set()))
            publication = (precise[-1], detail.get("lastTick", tick), detail.get("order"))
            row["publications"].add(publication)
            row["revisions"].add((precise[-1], detail.get("goalRevision", detail.get("order"))))
            row["last_tick"] = tick
        elif kind == "decision" and event.get("source") == "admission-exclusion":
            detail = event.get("observed_inputs", {})
            selector = detail.get("selectionKey")
            subject = detail.get("subject")
            if not selector or not subject:
                continue
            ekey = (key[0], selector, subject, detail.get("subjectRevision"), detail.get("predicate"))
            exclusions.setdefault(ekey, dict(kind="ADMISSION_EXCLUSION", settlement=key[0], resident=key[1],
                   selection=selector, subject=subject, predicate=detail.get("predicate"),
                   revision=detail.get("subjectRevision"), first_tick=tick, last_tick=tick,
                   status="EXCLUDED_AT_OBSERVED_ADMISSION", observed=detail.get("observed", {})))
        elif kind == "wait_transition" and facts.get("resultKey") and key[2]:
            wait_key = (*precise, facts.get("consumer"), facts.get("channel"), facts["resultKey"], facts.get("sinceTick"))
            row = waits.setdefault(wait_key, incident("OWNER_WAIT", key, facts.get("sinceTick", tick),
                        generation=precise[-1], owner=facts.get("consumer"), channel=facts.get("channel"),
                        dependency=facts["resultKey"], expected=facts.get("expectedResult"),
                        producers=facts.get("producers", []), reason=event.get("reason"),
                        deadline=facts.get("deadlineTick"), phases=[]))
            phase = event.get("phase")
            if not row["phases"] or row["phases"][-1] != phase:
                row["phases"].append(phase)
            row["last_tick"] = tick
            if phase in ("CONDITION_READY", "DEADLINE_READY"):
                row.setdefault("ready_tick", tick)
            elif phase in ("CONSUMED", "REVIEWING", "REPLACED", "SUPERSEDED"):
                row["resolved_tick"] = tick
        elif kind == "authority" and facts.get("releasedObligation") and not event["state"].get("pending"):
            closed = (key[0], key[1], facts["releasedObligation"], facts.get("releasedGeneration"))
            continued = any((item.get("obligation"), item.get("generation")) == closed[2:]
                            for item in facts.get("continuationExecutions", []))
            if "continuationExecutions" in facts and not continued:
                releases[closed] = tick
        elif kind == "equipment_observation" and event.get("equipment"):
            item_key = (key[0], event["equipment"])
            existing = equipment.get(item_key)
            if existing is not None and (not facts.get("reserved") or existing["execution"] != key[2] or existing["generation"] != precise[-1]):
                existing["resolved_tick"] = tick
                result.append(existing)
                equipment.pop(item_key)
            released = releases.get(precise)
            if released is not None and released <= tick and facts.get("reserved") is True and facts.get("holder") == key[1] and facts.get("nativePending") is False:
                row = equipment.setdefault(item_key, incident("RELEASED_GRANT_HELD_EQUIPMENT", key, released,
                          generation=precise[-1], equipment=event["equipment"], holder=facts["holder"],
                          custody=facts.get("custody"), condition=facts.get("condition")))
                row["last_tick"] = tick

    for row in obligations.values():
        row["observed_age_ticks"] = row["last_tick"] - row["first_tick"]
        row["status"] = "AGE_OBSERVATION"
        for name in ("previous_position", "previous_work", "previous_completed"):
            row.pop(name)
        result.append(row)
    for row in attempts.values():
        row["observations"] = len(row.pop("publications"))
        row["different_revisions"] = len(row.pop("revisions"))
        row["status"] = "REPEATED_REFUSED_TARGET" if row["observations"] > 1 else "REFUSAL_OBSERVED"
        result.append(row)
    for row in waits.values():
        if "resolved_tick" in row:
            row["status"] = "WAIT_RESOLVED"
        elif not complete:
            row["status"] = "WAIT_COVERAGE_INCOMPLETE"
        elif "ready_tick" in row:
            row["status"] = "READY_NO_REVIEW_OBSERVED"
        elif row["deadline"] is not None and row["deadline"] < end:
            row["status"] = "DEADLINE_PASSED_NO_WAKE_OBSERVED"
        else:
            row["status"] = "DECLARED_WAIT"
        result.append(row)
    for row in stock_waits.values():
        if "resolved_tick" in row:
            row["status"] = "STOCK_WAIT_RESOLVED"
        elif not complete:
            row["status"] = "STOCK_WAIT_COVERAGE_INCOMPLETE"
        elif row["ready_without_service_observations"] >= 2 and row["registration"] == "NOT_OBSERVED" and row["result_ready"] is True:
            row["status"] = "READY_WITHOUT_RETAINED_WAKE_OBSERVED"
        elif row["no_registration_observations"] >= 2 and row["registration"] == "NOT_OBSERVED":
            row["status"] = "REGISTRATION_NOT_OBSERVED"
        else:
            row["status"] = "STOCK_WAIT_OBSERVATION"
        result.append(row)
    result.extend(exclusions.values())
    result.extend(equipment.values())
    for row in result:
        if row["kind"] == "RELEASED_GRANT_HELD_EQUIPMENT":
            # Absence of a replacement/continuation publication is meaningful
            # only within a complete recorded interval. Retention or a missing
            # end marker can make a trace incomplete without a local gap row.
            row["status"] = ("HOLD_COVERAGE_INCOMPLETE" if not complete or any(row["first_tick"] <= gap <= row["last_tick"] for gap in gaps)
                             else "HOLD_RELEASED" if "resolved_tick" in row
                             else "RELEASED_GRANT_HOLD_OBSERVED")
    return sorted(result, key=lambda row: (row["settlement"] or "", row["kind"], row["first_tick"], row.get("resident") or ""))
