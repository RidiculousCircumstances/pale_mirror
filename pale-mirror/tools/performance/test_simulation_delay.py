"""Exact accounting/causal semantics, no elapsed-time or performance assertions."""
import unittest
from simulation_delay.model import Trace
from simulation_delay.report import build


def event(name,start,end=None,**fields):
    return {"event":name if name.startswith("jdk.") else "pale_mirror."+name,"start":start,"end":start if end is None else end,
            "tid":1,"thread":"owner","fields":fields}

def turn(identifier,start,end,gate="NO_DEBT",dependency=0):
    return event("ClockTurn",start,end,id=identifier,world="w",beforeTick=start,afterTick=end,debt=1,gate=gate,dependency=dependency)

def point(identifier,at,phase,kind="EXACT",**fields):
    return event("DelayPoint",at,id=identifier,phase=phase,type=kind,world="w",**fields)

class DelayAnalysisTest(unittest.TestCase):
    def test_prefix_delivery_has_an_observer_but_does_not_finish_the_calculation(self):
        rows = [point(8, 1, "RUNNING", kind="ECONOMIC_FORECAST", cpuNanos=10),
                point(8, 2, "PREFIX_OBSERVED", kind="ECONOMIC_FORECAST", observedBy=12),
                point(8, 3, "SLICE_END", kind="ECONOMIC_FORECAST", cpuNanos=20)]
        for row in rows:
            row["event"] = "pale_mirror.EconomicPreparationPoint"
        trace = Trace(rows)
        build(trace)
        self.assertIn(("8", "12", "observed_by"), trace.edges)
        self.assertFalse(trace.nodes["8"]["terminal"])
        self.assertEqual(10, trace.nodes["8"]["workerCpuNs"])

    def test_late_recorded_assigned_key_does_not_require_creation_event(self):
        context = dict(operation="field-work:late", requester="settlement:1", operationTick=1,
                       assignedActionKey="executor:field/late")
        rows = [point(8,10,"RUNNING",kind="ASSIGNED_ACTION",cpuNanos=100,**context),
                point(8,20,"SLICE_END",kind="ASSIGNED_ACTION",cpuNanos=107,**context),
                point(8,25,"READY",kind="ASSIGNED_ACTION",**context),
                point(8,30,"OBSERVED",kind="ASSIGNED_ACTION",**context)]
        report = build(Trace(rows))
        preparation = report["deliveries"]["requests"][0]["preparations"][0]
        self.assertEqual("executor:field/late", preparation["actionKey"])
        self.assertIsNone(preparation["queueNs"])
        self.assertEqual(5, preparation["readyToObservedNs"])

    def test_assigned_continuation_keeps_worker_cpu_separate_from_wait_and_delivery(self):
        context=dict(operation="field-work:1",requester="settlement:1",operationTick=1)
        rows=[point(8,0,"QUEUED",kind="ASSIGNED_ACTION",**context),
              point(8,1,"ACTION_KEY",kind="ASSIGNED_ACTION",reference="executor:cargo-receiving/field-work/1",**context),
              point(8,10,"RUNNING",kind="ASSIGNED_ACTION",cpuNanos=100,**context),
              point(8,20,"SLICE_END",kind="ASSIGNED_ACTION",cpuNanos=107,**context),
              point(8,80,"RUNNING",kind="ASSIGNED_ACTION",cpuNanos=5,**context),
              point(8,85,"READY",kind="ASSIGNED_ACTION",**context),
              point(8,90,"SLICE_END",kind="ASSIGNED_ACTION",cpuNanos=9,**context),
              point(8,130,"OBSERVED",kind="ASSIGNED_ACTION",**context)]
        for e in rows[4:7]:e.update(tid=2,thread="other-worker")
        result=build(Trace(reversed(rows)))
        preparation=result["deliveries"]["requests"][0]["preparations"][0]
        self.assertEqual("executor:cargo-receiving/field-work/1",preparation["actionKey"])
        self.assertEqual(10,preparation["queueNs"])
        self.assertEqual(60,preparation["resumptionWaitNs"])
        self.assertEqual(45,preparation["readyToObservedNs"])
        self.assertEqual([7,4],[p["cpuNs"] for p in preparation["portions"]])
        node=next(n for n in result["graph"]["nodes"] if n["id"]=="8")
        self.assertEqual(11,node["workerCpuNs"],"READY before SLICE_END must not discard the final portion")

    def test_shared_route_and_partial_placement_keep_distinct_boundaries(self):
        first = dict(operation="fuel", requester="station/a", operationTick=1)
        second = dict(operation="bread", requester="station/b", operationTick=2)
        rows = [point(1, 1, "DEPENDENCIES_DECLARED", "ROUTE_WAIT", **first),
                point(1, 2, "DEPENDS_ON_ROUTE", "ROUTE_WAIT", dependency=3, **first),
                point(2, 3, "DEPENDENCIES_DECLARED", "ROUTE_WAIT", **second),
                point(2, 4, "DEPENDS_ON_ROUTE", "ROUTE_WAIT", dependency=3, **second),
                point(3, 0, "REQUESTED", "ROUTE_CALCULATION"),
                point(3, 5, "ADMITTED", "ROUTE_CALCULATION"),
                point(3, 9, "RESULT_PUBLISHED", "ROUTE_CALCULATION", reference="FOUND"),
                point(1, 10, "DEPENDENCY_READY", "ROUTE_WAIT", **first),
                point(4, 20, "PLACEMENT_CONFIRMED", "DELIVERY_JOB", reference="trip-1", value=2, **first),
                point(5, 30, "PLACEMENT_CONFIRMED", "DELIVERY_JOB", reference="trip-2", value=1, **first)]
        result = build(Trace(reversed(rows)))
        deliveries = result["deliveries"]
        routes = deliveries["routes"]
        self.assertEqual({"3"}, set(routes))
        self.assertEqual(5, routes["3"]["admissionWaitNs"])
        self.assertEqual(4, routes["3"]["admittedToPublishedNs"])
        requests = {r["request"]: r for r in deliveries["requests"]}
        self.assertEqual(["3"], requests["fuel"]["routeWaits"][0]["routes"])
        self.assertEqual(9, requests["fuel"]["routeWaits"][0]["waitNs"])
        self.assertEqual(["3"], requests["bread"]["routeWaits"][0]["routes"])
        self.assertIsNone(requests["bread"]["routeWaits"][0]["waitNs"])
        self.assertEqual({"trip-1": 2, "trip-2": 1}, {
            job["id"]: job["phases"][0]["quantity"] for job in requests["fuel"]["jobs"]})
        self.assertFalse(result["quality"]["causalClosureComplete"])

    def test_overlapping_work_is_not_added_to_wall_and_refilled_budget_ends_wait(self):
        rows=[turn(1,0,10,"EXACT_CALCULATION",2),turn(3,50,60,"BUDGET"),turn(4,90,100),
              point(2,5,"QUEUED"),point(2,15,"RUNNING"),point(2,30,"READY"),
              event("ClockState",70,world="w",gate="READY_DISPATCH",debt=1,dependency=0),
              event("ExecutionStage",0,10,world="w",stage="SCHEDULE_PLAN",kind="outer"),
              event("ExecutionStage",3,7,world="w",stage="VALIDATION",kind="inner"),
              event("ExecutionStage",50,60,world="w",stage="TRANSACTION",kind="commit"),
              event("ExecutionStage",90,100,world="w",stage="SCHEDULE_ALLOCATION",kind="next")]
        result=build(Trace(reversed(rows)));w=result["worlds"][0];gate=w["exclusiveWallNs"]
        self.assertEqual(100,w["accountedNs"]);self.assertEqual(10,gate["BUDGET"])
        self.assertEqual(5,gate["EXACT_QUEUED"]);self.assertEqual(15,gate["EXACT_RUNNING"])
        self.assertEqual(20,gate["EXACT_RESULT_READY_WAITING_OWNER"])
        self.assertEqual(30,gate["OWNER_STAGE"]);self.assertEqual(20,w["unexplainedNs"])
        self.assertEqual(4,sum(r["end"]-r["start"] for r in w["partition"] if "inner" in r["detail"]))

    def test_shared_dependency_counts_clock_once_and_retains_all_observers(self):
        rows=[turn(1,0,5,"EXACT_CALCULATION",8),turn(2,40,45,"EXACT_CALCULATION",8),turn(3,80,85),
              point(8,-1,"QUEUED"),point(8,10,"RUNNING"),point(8,70,"READY"),
              point(8,41,"OWNER_COMPLETION_BEGIN",observedBy=2,observedAdvance=20),
              point(8,81,"OWNER_COMPLETION_BEGIN",observedBy=3,observedAdvance=30)]
        result=build(Trace(rows));self.assertEqual(1,sum(n["id"]=="8" for n in result["graph"]["nodes"]))
        self.assertTrue(any(e["from"]=="8" and e["to"]=="2" for e in result["graph"]["edges"]))
        self.assertTrue(any(e["from"]=="8" and e["to"]=="3" for e in result["graph"]["edges"]))
        self.assertEqual(85,result["worlds"][0]["accountedNs"])

    def test_missing_capture_dependency_and_data_loss_never_claim_complete(self):
        rows=[turn(1,0,10,"EXACT_CALCULATION",999),turn(2,90,100),event("jdk.DataLoss",30)]
        result=build(Trace(rows));w=result["worlds"][0]
        self.assertEqual(80,w["exclusiveWallNs"]["EXACT_UNRESOLVED_DEPENDENCY"])
        self.assertIn("999",result["graph"]["missingNodes"])
        self.assertEqual("trace_incomplete",w["status"]);self.assertEqual(1,result["quality"]["jfrDataLossEvents"])

    def test_retry_and_cancellation_use_actual_latest_lifecycle_not_first_phase(self):
        rows=[turn(1,0,1,"EXACT_CALCULATION",8),turn(2,99,100),point(8,-1,"QUEUED"),
              point(8,10,"QUEUE_BUSY"),point(8,20,"QUEUED"),point(8,30,"RUNNING"),point(8,40,"CANCELLED")]
        gate=build(Trace(rows))["worlds"][0]["exclusiveWallNs"]
        self.assertEqual(19,gate["EXACT_QUEUED"]);self.assertEqual(10,gate["EXACT_SUBMISSION_BACKPRESSURE"])
        self.assertEqual(10,gate["EXACT_RUNNING"]);self.assertEqual(59,gate["EXACT_CANCELLED"])

    def test_gc_pause_is_exclusive_only_on_owner_path_and_not_concurrent_gc_duration(self):
        rows=[turn(1,0,100),event("ExecutionStage",0,100,world="w",stage="TRANSACTION",kind="commit"),
              event("jdk.GCPhasePause",20,30),event("jdk.GarbageCollection",0,100)]
        gate=build(Trace(rows))["worlds"][0]["exclusiveWallNs"]
        self.assertEqual(10,gate["OWNER_GC_PAUSE"]);self.assertEqual(90,gate["OWNER_STAGE"])

    def test_stalled_clock_with_no_completed_owner_turn_is_visible(self):
        rows=[event("ClockState",0,world="w",tick=10,debt=1,gate="EXACT_CALCULATION",dependency=8,reason="HOST_TICK"),
              event("ClockState",100,world="w",tick=10,debt=2,gate="EXACT_CALCULATION",dependency=8,reason="HOST_TICK"),
              point(8,-1,"RUNNING")]
        result=build(Trace(rows));w=result["worlds"][0]
        self.assertEqual(100,w["exclusiveWallNs"]["EXACT_RUNNING"]);self.assertEqual(0,w["ticksPerSecond"])
        self.assertEqual(0,w["debtBalanceDifferenceTicks"])

    def test_failed_result_readiness_is_not_relabelled_as_successful_computation(self):
        rows=[turn(1,0,1,"EXACT_CALCULATION",8),turn(2,99,100),point(8,-1,"RUNNING"),
              point(8,10,"FAILED"),point(8,20,"READY"),point(8,30,"NOTIFY_BEGIN")]
        gate=build(Trace(rows))["worlds"][0]["exclusiveWallNs"]
        self.assertEqual(10,gate["EXACT_FAILED"]);self.assertEqual(79,gate["EXACT_FAILED_RESULT_READY_WAITING_OWNER"])

    def test_cpu_time_does_not_include_worker_queue_or_nested_owner_twice(self):
        rows=[turn(1,0,100),turn(2,20,40),point(8,0,"QUEUED"),point(8,30,"RUNNING",cpuNanos=5),
              point(8,60,"COMPUTED",cpuNanos=15)]
        rows[0]["fields"].update(startedCpuNanos=10,endedCpuNanos=40)
        rows[1]["fields"].update(startedCpuNanos=15,endedCpuNanos=20)
        rows.extend([event("jdk.ExecutionSample",35),event("jdk.NativeMethodSample",50)])
        for e in rows[-2:]: e["stack"]=["example.frame"]
        result=build(Trace(rows));self.assertEqual(30,result["worlds"][0]["ownerCpuNs"])
        self.assertEqual({"jdk.ExecutionSample":1,"jdk.NativeMethodSample":1},result["stackSamples"]["byThread"]["owner"]["eventCounts"])
        node=next(n for n in result["graph"]["nodes"] if n["id"]=="8")
        self.assertEqual(10,node["workerCpuNs"])

    def test_long_park_before_recording_does_not_expand_the_closed_capture_window(self):
        rows=[{"event":"trace.metadata","recordingFirstNs":0,"recordingLastNs":100},
              turn(1,10,20),turn(2,80,90),event("jdk.ThreadPark",-1000,5)]
        w=build(Trace(rows))["worlds"][0]
        self.assertEqual(100,w["windowNs"]);self.assertEqual(100,w["accountedNs"])
        self.assertEqual(10,w["exclusiveWallNs"]["UNKNOWN_CLOCK_STATE"])
        self.assertEqual(10,w["exclusiveWallNs"]["UNKNOWN_CAPTURE_EDGE"])

    def test_yielded_owner_cpu_excludes_wait_and_keeps_a_new_dispatcher_thread_counter(self):
        rows=[turn(1,0,100),point(8,1,"RUNNING",kind="ADVICE",cpuNanos=100),
              point(8,11,"YIELDED",kind="ADVICE",cpuNanos=107),
              point(8,71,"RUNNING",kind="ADVICE",cpuNanos=5),
              point(8,81,"COMPUTED",kind="ADVICE",cpuNanos=9)]
        for e in rows[-2:]:e.update(tid=2,thread="other-worker")
        node=next(n for n in build(Trace(rows))["graph"]["nodes"] if n["id"]=="8")
        self.assertEqual(11,node["workerCpuNs"])

    def test_current_revalidation_and_publication_keep_distinct_cpu_totals(self):
        rows=[turn(1,0,100),point(8,1,"REVALIDATION_BEGIN",kind="ADVICE",cpuNanos=100),
              point(8,11,"REJECTED",kind="ADVICE",cpuNanos=107),
              point(9,51,"OWNER_COMPLETION_BEGIN",kind="PUBLICATION",cpuNanos=120),
              point(9,61,"OWNER_COMPLETION_END",kind="PUBLICATION",cpuNanos=125)]
        nodes={n["id"]:n for n in build(Trace(rows))["graph"]["nodes"]}
        self.assertEqual(7,nodes["8"]["revalidationCpuNs"])
        self.assertEqual(5,nodes["9"]["ownerCompletionCpuNs"])
        self.assertNotIn("workerCpuNs",nodes["8"])

    def test_missing_dependency_on_a_stalled_clock_is_not_causally_complete(self):
        rows=[event("ClockState",at,world="w",tick=10,debt=1,gate="EXACT_CALCULATION",dependency=999) for at in (0,100)]
        result=build(Trace(rows))
        self.assertIn("999",result["graph"]["missingNodes"])
        self.assertFalse(result["quality"]["causalClosureComplete"])
        self.assertFalse(result["quality"]["clockCorrelationsPresent"])

    def test_wal_members_use_world_and_sequence_and_require_observed_receipt(self):
        rows=[point(0,0,"APPENDED","TRANSACTION",reference="tx:a",value=17),
              point(8,1,"QUEUED","WAL"),point(8,2,"MEMBER","WAL",reference="w",value=17),
              point(8,3,"MEMBER","WAL",reference="other-world",value=17),point(8,4,"COMPUTED","WAL")]
        before=build(Trace(rows));self.assertFalse(before["wal"]["transactions"][0]["receiptObserved"])
        self.assertEqual(1,len(before["wal"]["missingAppends"]))
        after=build(Trace(rows+[point(8,5,"RECEIPT_OBSERVED","WAL",reference="w",value=17)]))
        self.assertTrue(after["wal"]["transactions"][0]["receiptObserved"])

if __name__=="__main__":unittest.main()
