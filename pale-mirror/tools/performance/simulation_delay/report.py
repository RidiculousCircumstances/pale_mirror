"""Artifact composition; all causal joins live in model and wall accounting in analysis."""
from collections import Counter, defaultdict
from bisect import bisect_right
from .analysis import analyze_world

TERMINAL={"OWNER_COMPLETION_END","ACCEPTED","REJECTED","CANCELLED","FAILED","FINISHED","RECEIPT_OBSERVED"}


def lifecycle(trace):
    spans=[]
    for node in trace.nodes.values():
        if node["type"] in ("ClockTurn","ClockAttempt","TRANSACTION","ACTION"): continue
        points=sorted(node["points"],key=lambda e:(e["start"],e["fields"].get("sequence",0)))
        previous=None; running={}; node["terminal"]=False
        for e in points:
            phase=e["fields"].get("phase","")
            if phase in ("COALESCED","MEMBER","NOTIFY_BEGIN","DEPENDS_ON_ROUTE"): continue
            if phase == "RUNNING": running[e["tid"]] = e
            elif phase in ("SLICE_END", "COMPUTED", "YIELDED", "FAILED"):
                started = running.pop(e["tid"], None)
                if started is not None:
                    a=started["fields"].get("cpuNanos",-1);b=e["fields"].get("cpuNanos",-1)
                    if a>=0 and b>=a: node["workerCpuNs"]=node.get("workerCpuNs",0)+b-a
            if previous:
                old=previous["fields"].get("phase","")
                if e["start"]>previous["start"]:
                    # RUNNING belongs to its actual worker; queue/ready phases
                    # retain their emitting thread, never inferred from names.
                    a=previous["fields"].get("cpuNanos",-1);b=e["fields"].get("cpuNanos",-1)
                    if old in ("OWNER_COMPLETION_BEGIN","REVALIDATION_BEGIN") and a>=0 and b>=a and previous["tid"]==e["tid"]:
                        field={"OWNER_COMPLETION_BEGIN":"ownerCompletionCpuNs",
                               "REVALIDATION_BEGIN":"revalidationCpuNs"}[old]
                        node[field]=node.get(field,0)+b-a
                    spans.append({"start":previous["start"],"end":e["start"],"node":node["id"],"phase":old,
                                  "tid":previous["tid"],"thread":previous["thread"],"world":node["fields"].get("world","")})
            previous=e
            if phase in TERMINAL: node["terminal"]=True
        node["phaseCount"]=len(points)
    return spans


def samples(trace, spans, worlds):
    by_thread=defaultdict(list)
    for row in spans:
        if row["phase"]=="RUNNING": by_thread[row["tid"]].append(row)
    indices={}
    for tid,rows in by_thread.items():
        rows.sort(key=lambda r:r["start"]);indices[tid]=[r["start"] for r in rows]
    aggregate=defaultdict(Counter);counts=Counter();event_counts=defaultdict(Counter);clock_context=defaultdict(Counter)
    clock_rows=[]
    for w in worlds:
        tids={e["tid"] for e in trace.worlds[w["world"]]["turns"]}
        rows=w["partition"]; clock_rows.append((w["world"],tids,rows,[r["start"] for r in rows]))
    for e in trace.events:
        if e["event"] not in ("jdk.ExecutionSample","jdk.NativeMethodSample"): continue
        counts[e["thread"]]+=1;event_counts[e["thread"]][e["event"]]+=1
        for world,tids,parts,starts in clock_rows:
            if e["tid"] not in tids: continue
            i=bisect_right(starts,e["start"])-1
            if i<0 or e["start"]>=parts[i]["end"] or not parts[i]["owner"]: continue
            row=parts[i];label=world+" / "+row["category"]+" / "+row["detail"]
            frame=next((f for f in e.get("stack",[]) if f.startswith("io.farfrontier.")),"NO_PM_FRAME")
            clock_context[label][frame]+=1
        rows=by_thread.get(e["tid"],[])
        at=bisect_right(indices.get(e["tid"],[]),e["start"])-1
        if at>=0 and rows[at]["start"]<=e["start"]<rows[at]["end"]:
            node=trace.nodes[rows[at]["node"]]
            node["sampledStackCount"]=node.get("sampledStackCount",0)+1
            kinds=node.setdefault("sampledEventCounts",{});kinds[e["event"]]=kinds.get(e["event"],0)+1
        if e.get("stack"): aggregate[e["thread"]][e["stack"][0]]+=1
    return {"byThread":{thread:{"sampleCount":counts[thread],"eventCounts":dict(event_counts[thread]),"leafSamples":dict(rows.most_common(12))} for thread,rows in aggregate.items()},
            "ownerIntervalContext":{label:{"sampleCount":sum(rows.values()),"firstPmFrameSamples":dict(rows.most_common(12))} for label,rows in clock_context.items()}}


def deliveries(trace):
    """Measure transitions with paired observations; shared routes stay separate."""
    groups = {}
    requests = defaultdict(set)
    slices = defaultdict(list)
    for parent, child, relation in trace.edges:
        if relation == "awaits_route":
            requests[parent].add(child)
        elif relation == "created_by" and trace.nodes.get(child, {}).get("type") == "NAVIGATION_SLICE":
            slices[parent].append(child)

    def ordered(node):
        return sorted(node["points"], key=lambda e: (e["start"], e["fields"].get("sequence", 0)))

    def phase_time(points, *phases):
        return next((e["start"] for e in points if e["fields"].get("phase") in phases), None)

    def elapsed(start, end):
        return end - start if start is not None and end is not None and end >= start else None

    routes = {}
    for node in trace.nodes.values():
        fields = node["fields"]
        if node["type"] == "ROUTE_CALCULATION":
            events = ordered(node)
            requested = phase_time(events, "REQUESTED")
            admitted = phase_time(events, "ADMITTED")
            published = phase_time(events, "RESULT_PUBLISHED")
            children = [trace.nodes[i] for i in sorted(slices[node["id"]])]
            routes[node["id"]] = {
                "id": node["id"],
                "demand": next((e["fields"].get("reference") for e in events if e["fields"].get("phase") in ("REQUESTED", "OBSERVED_PENDING")), None),
                "admissionWaitNs": elapsed(requested, admitted),
                "admittedToPublishedNs": elapsed(admitted, published),
                "sliceIds": [child["id"] for child in children],
                "observedSliceCpuNs": sum(child["workerCpuNs"] for child in children if "workerCpuNs" in child) if any("workerCpuNs" in child for child in children) else None,
                "result": next((e["fields"].get("reference") for e in events if e["fields"].get("phase") == "RESULT_PUBLISHED"), None),
                "invalidated": phase_time(events, "INVALIDATED") is not None,
            }
        if not fields.get("operation") or node["type"] not in (
                "DELIVERY_REQUEST", "DELIVERY_PREPARATION", "OWNER_PREPARATION", "ASSIGNED_ACTION", "ROUTE_WAIT", "DELIVERY_JOB"):
            continue
        key = (fields["world"], fields["requester"], fields["operation"])
        result = groups.setdefault(key, {"world": key[0], "requester": key[1], "request": key[2],
                                        "demandEvents": [], "preparations": [], "routeWaits": [], "jobs": {}, "attempts": []})
        events = ordered(node)
        if node["type"] == "DELIVERY_REQUEST":
            result["demandEvents"].extend({"id": node["id"], "phase": e["fields"]["phase"],
                                           "atNs": e["start"], "tick": e["fields"]["operationTick"]} for e in events)
        elif node["type"] == "DELIVERY_PREPARATION":
            result["attempts"].append(node["id"])
        elif node["type"] in ("OWNER_PREPARATION", "ASSIGNED_ACTION"):
            portions=[]; running={}; previous_end=None; resumption_wait=0
            for event in events:
                phase=event["fields"].get("phase")
                if phase == "RUNNING":
                    running[event["tid"]]=event
                    if previous_end is not None: resumption_wait+=max(0,event["start"]-previous_end)
                elif phase in ("SLICE_END", "COMPUTED", "YIELDED", "FAILED"):
                    started=running.pop(event["tid"],None)
                    if started is not None:
                        a=started["fields"].get("cpuNanos",-1);b=event["fields"].get("cpuNanos",-1)
                        portions.append({"wallNs":event["start"]-started["start"],
                                         "cpuNs":b-a if a>=0 and b>=a else None,"tid":event["tid"]})
                        previous_end=event["start"]
            result["preparations"].append({"id": node["id"],
                "kind":node["type"],"actionKey":next((e["fields"]["assignedActionKey"] for e in events if e["fields"].get("assignedActionKey")),
                    next((e["fields"].get("reference") for e in events if e["fields"].get("phase")=="ACTION_KEY"),None)),
                "portions":portions,"resumptionWaitNs":resumption_wait,
                "queueNs": elapsed(phase_time(events, "QUEUED"), phase_time(events, "RUNNING")),
                "readyToObservedNs": elapsed(phase_time(events, "READY"), phase_time(events, "OBSERVED"))})
        elif node["type"] == "ROUTE_WAIT":
            result["routeWaits"].append({"id": node["id"], "routes": sorted(requests[node["id"]]),
                "parked": phase_time(events, "CONTINUATION_PARKED") is not None,
                "waitNs": elapsed(phase_time(events, "DEPENDENCIES_DECLARED"), phase_time(events, "DEPENDENCY_READY"))})
        else:
            for event in events:
                point = event["fields"]
                job = result["jobs"].setdefault(point["reference"], {"id": point["reference"], "phases": []})
                job["phases"].append({"atNs": event["start"], "tick": point["operationTick"],
                                      "phase": point["phase"], "quantity": point.get("value", 0)})
    for result in groups.values():
        result["demandEvents"].sort(key=lambda event: event["atNs"])
        result["jobs"] = list(result["jobs"].values())
        for job in result["jobs"]:
            job["phases"].sort(key=lambda phase: phase["atNs"])
    return {"requests": list(groups.values()), "routes": routes}


def build(trace):
    trace.join_wal()
    worlds=[analyze_world(trace,name,data) for name,data in sorted(trace.worlds.items()) if name]
    phases=lifecycle(trace); cpu=samples(trace,phases,worlds)
    graph=[]
    for node in trace.nodes.values():
        row={k:v for k,v in node.items() if k!="points"}
        row["phases"]=[{"at":e["start"],"phase":e["fields"].get("phase",""),"tid":e["tid"],
                        "observedBy":e["fields"].get("observedBy",0),"value":e["fields"].get("value",0),
                        "reference":e["fields"].get("reference","")} for e in sorted(node["points"],key=lambda e:(e["start"],e["fields"].get("sequence",0)))]
        graph.append(row)
    correlations=any(w["turns"] for w in trace.worlds.values()) and all(e["fields"].get("id",0)>0 for w in trace.worlds.values() for e in w["turns"]+w["attempts"])
    states=all(bool(w["states"]) for w in trace.worlds.values() if w["turns"] or w["attempts"] or w["states"])
    return {"schema":2,"clockUnit":"canonical_tick","timeUnit":"nanosecond","worlds":worlds,
            "wal":trace.wal,"deliveries":deliveries(trace),"graph":{"nodes":graph,"edges":[{"from":a,"to":b,"relation":kind} for a,b,kind in sorted(trace.edges)],
                     "missingNodes":trace.missing},"phaseSpans":phases,"stackSamples":cpu,
            "quality":{"jfrDataLossEvents":trace.loss,"graphReferencesClosed":not trace.missing,"clockCorrelationsPresent":correlations,
                       "dependencyLinksClosed":not trace.missing and not trace.loss and not trace.wal["missingAppends"] and correlations and states,
                       "causalClosureComplete":not trace.missing and not trace.loss and not trace.wal["missingAppends"] and correlations and states and all(w["status"]=="accounted" for w in worlds),
                       "eventCount":len(trace.events),"clockCoverage":bool(worlds)},
            "limits":["Window includes normalized recording bounds; unobserved capture edges are explicit unknown time.",
                      "Container/observer edges describe scope and joins; they are not all execution precedence edges.",
                      "Exclusive wall partition is measured; sampled stacks are separate statistical context, not CPU counter durations.",
                      "NativeMethodSample can include blocking native calls (e.g. epoll/fsync); sample counts do not prove CPU occupancy.",
                      "GC overlaps are shown but concurrent GC duration is not declared a stop-the-world pause.",
                      "Business holds and future deadlines are not clock-blocking dependencies without an observed gate.",
                      "A complete arithmetic partition does not imply complete causal explanation."]}


def perfetto(result):
    events=[]
    def add(name,start,end,lane,args):
        if end>start: events.append({"name":name,"ph":"X","ts":start/1000,"dur":(end-start)/1000,"pid":1,"tid":lane,"args":args})
    for w in result["worlds"]:
        for row in w["partition"]:
            add(row["category"],row["start"],row["end"],"clock / "+w["world"],{"detail":row["detail"],**row["cause"]})
    for row in result["phaseSpans"]:
        add(row["phase"],row["start"],row["end"],str(row["tid"])+" / "+row["thread"],{"node":row["node"]})
    return {"traceEvents":events,"displayTimeUnit":"ms","metadata":{"schema":2,"limits":result["limits"]}}
