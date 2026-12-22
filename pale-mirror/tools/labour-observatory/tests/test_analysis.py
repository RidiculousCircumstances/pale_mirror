import contextlib
import copy
import io
import json
from pathlib import Path
import random
import sys
import tempfile
import unittest
from unittest.mock import patch
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
from labour_observatory.archive import EvidenceError, save, load
from labour_observatory.analysis import analyze, scheduled
from labour_observatory.cli import main


def manifest():
    return dict(schema=1,identity=dict(world="test:world",incarnation="one",process="process",capture="capture"),
                window=dict(start=0,end=12),complete=True,
                members=[dict(resident=x,settlement=h,schedule=dict(day_ticks=24,work=[[0,12]]))
                         for x,h in [("a","north"),("b","south")]])


def authority(id,tick,actor="a",domain="NO_CURRENT_GRANT",**extra):
    return dict(id=id,tick=tick,kind="authority",resident=actor,settlement="north" if actor=="a" else "south",
                state=dict(domain=domain,pending=False,alive=True,execution=domain),**extra)


class AnalysisTests(unittest.TestCase):
    def archive(self,events,meta=None):
        temporary=tempfile.TemporaryDirectory();self.addCleanup(temporary.cleanup)
        return save(Path(temporary.name)/"archive",meta or manifest(),events)

    def test_carry_in_boundary_tail_and_independent_axes(self):
        path=self.archive([authority("before",-3),authority("b0",0,"b"),authority("work",6,domain="FIELD_HARVEST"),
                           dict(id="phase",tick=6,kind="phase",resident="a",settlement="north",state="MOVE_TO_TOOL",valid_until=8),
                           dict(id="eligibility",tick=0,kind="availability",resident="a",settlement="north",available=True,valid_until=2),
                           dict(id="refusal",tick=4,kind="decision",settlement="north",reason="NO_TOOL")])
        report=analyze(path);a=next(x for x in report["residents"] if x["resident"]=="a")
        self.assertEqual(a["domains"],{"NO_CURRENT_GRANT":6,"FIELD_HARVEST":6})
        self.assertEqual(a["availability_estimated_ticks"]["AVAILABLE"],2)
        self.assertEqual(report["blockers"][0]["observations"],1)
        self.assertIsNone(report["blockers"][0]["explained_ticks"])
        phases=[x for x in report["domain_phases"] if x["resident"]=="a"]
        self.assertEqual(sum(x["ticks"] for x in phases),12)
        self.assertEqual(sum(x["ticks"] for x in phases if x["phase"]=="MOVE_TO_TOOL"),2)

    def test_gap_is_unknown_until_new_person_observation(self):
        path=self.archive([authority("a0",0),authority("b0",0,"b"),dict(id="gap",tick=3,kind="gap"),authority("a5",5)])
        report=analyze(path);by={x["resident"]:x for x in report["residents"]}
        self.assertEqual(by["a"]["unknown_ticks"],2)
        self.assertEqual(by["b"]["unknown_ticks"],9)
        self.assertEqual(sum(by["a"]["domains"].values()),12)

    def test_missing_baseline_is_not_idle_and_absent_schedule_is_unknown(self):
        m=manifest();m["members"][0]["schedule"]=None
        report=analyze(self.archive([authority("later",7)],m))
        a=report["residents"][0]
        self.assertEqual(a["unknown_ticks"],7)
        self.assertIsNone(a["scheduled_ticks"])
        self.assertEqual(report["residents"][1]["unknown_ticks"],12)

    def test_duplicates_do_not_multiply_results_or_requests(self):
        event=dict(id="stock1",tick=8,kind="result",settlement="north",result_key="effect:one",item="grain",quantity=3,confirmed=True)
        request=dict(id="plan1",tick=1,kind="request",settlement="north",request_key="source:one",quantity=4,accepted=True)
        path=self.archive([event,event,dict(event,id="republication"),request,dict(request,id="plan2",tick=2)])
        report=analyze(path)
        self.assertEqual(report["productivity"][0]["confirmed_output"],{"grain":3})
        self.assertEqual(len(report["requests"]),1)
        self.assertEqual(report["duplicate_results"],1)
        self.assertEqual(report["integrity"]["duplicate_events"],1)

    def test_conflict_and_mixed_process_are_rejected(self):
        event=authority("same",0)
        with self.assertRaises(EvidenceError):analyze(self.archive([event,dict(event,tick=1)]))
        with self.assertRaises(EvidenceError):analyze(self.archive([dict(event,process="foreign")]))

    def test_planning_counters_not_summed_over_polling_or_person_time(self):
        events=[dict(id=str(i),tick=i,kind="planning",settlement="north",calculation_key="one",phase=phase,
                     queued_nanos=100,running_nanos=20,cpu_nanos=10) for i,phase in [(1,"QUEUED"),(2,"RUNNING"),(3,"WORK_LIMIT")]]
        r=analyze(self.archive(events))
        self.assertEqual(r["planning"][0]["queued_nanos"],100)
        self.assertEqual(r["residents"][0]["calendar_ticks"],12)
        self.assertEqual(r["residents"][0]["unknown_ticks"],12)

    def test_lifecycle_counts_are_events_not_busy_duration(self):
        r=analyze(self.archive([authority("start",2,domain="FIELD_HARVEST",transition="START"),
                                authority("handoff",5,domain="MEAL",transition="INTERRUPT"),
                                authority("end",7,transition="COMPLETE")]))
        a=r["residents"][0]
        self.assertEqual((a["starts"],a["completions"],a["interruptions"]),(1,1,1))
        self.assertEqual(sum(a["domains"].values()),12)

    def test_movement_recovery_uses_order_origin_geometry_and_generation(self):
        base = dict(settlement="north", resident="a", execution="claim", generation=7)
        refusal = dict(base, id="no-path", tick=1, kind="decision", source="movement-refusal",
                       observed_inputs=dict(failure="NO_PATH", order="goalOrdinal=0, legalStations=[closed]",
                                            origin="near", geometryRevision=4))
        recovery = dict(base, id="alternative", tick=3, kind="decision", source="meal-pickup-recovery",
                        observed_inputs=dict(rejectedGoal="[closed]", origin="near",
                                             geometryRevision=4, destination="open"))
        effect = dict(base, id="meal", tick=5, kind="effect", result_key="meal-1", confirmed=True,
                      outcome="meal-consequence:APPLIED", inputs=dict(lots={"bread": 2}))
        events = [refusal, dict(refusal, id="retry", tick=2),
                  dict(refusal, id="new-version", generation=8),
                  dict(refusal, id="new-origin", observed_inputs=dict(refusal["observed_inputs"], origin="far")),
                  dict(refusal, id="wait", observed_inputs=dict(refusal["observed_inputs"], failure="UNKNOWN_GEOMETRY")),
                  dict(refusal, id="forecast", observed_inputs=dict(refusal["observed_inputs"], failure="FORECAST_EXHAUSTED")),
                  recovery, effect, dict(effect, id="replay")]
        rows = analyze(self.archive(events))["movement_recovery"]
        self.assertEqual(len(rows), 3)
        actual = next(r for r in rows if r["generation"] == 7 and r["origin"] == "near")
        self.assertEqual(actual["status"], "RECOVERY_AND_EFFECT_OBSERVED")
        self.assertEqual(actual["observations"], 2)
        self.assertTrue(actual["repeated_same_attempt"])
        self.assertEqual((actual["first_refusal_tick"], actual["last_refusal_tick"],
                          actual["recovery_tick"], actual["effect_tick"]), (1, 2, 3, 5))
        self.assertEqual(actual["effect_inputs"], {"lots": {"bread": 2}})
        self.assertEqual([r["status"] for r in rows if r is not actual], ["RECOVERY_UNKNOWN"] * 2)

    def test_repeated_unresolved_refusal_reports_observation_even_if_capture_incomplete(self):
        event = dict(id="first", tick=1, kind="decision", source="movement-refusal", settlement="north",
                     resident="a", execution="claim", generation=2,
                     observed_inputs=dict(failure="NO_PATH", order="closed", origin="near", geometryRevision=1))
        meta = manifest()
        meta["complete"] = False
        report = analyze(self.archive([event, dict(event, id="again", tick=2)], meta))
        row, = report["movement_recovery"]
        self.assertFalse(report["complete"])
        self.assertEqual(row["status"], "REPEATED_REFUSAL_NO_RECOVERY_OBSERVED")
        self.assertNotIn("effect_tick", row)

    def test_stream_limits_preserve_partial_manifest(self):
        with patch("labour_observatory.archive.MAX_EVENTS",2):
            path=self.archive([authority(str(i),i) for i in range(4)])
        meta,events,_=load(path)
        self.assertFalse(meta["complete"])
        self.assertEqual(meta["retained_events"],2)
        self.assertEqual(len(events),2)

    def test_checksum_and_existing_destination_protect_retained_proof(self):
        p=self.archive([authority("a0",0)])
        with self.assertRaises(EvidenceError):save(p,manifest(),[])
        (p/"events.jsonl").write_text("{}\n")
        with self.assertRaises(EvidenceError):load(p)

    def test_cli_report_offline_and_repeat_are_deterministic(self):
        archive=self.archive([authority("a0",0),authority("b0",0,"b")]);out=archive.parent/"report"
        with contextlib.redirect_stdout(io.StringIO()) as stream:
            self.assertEqual(main(["report",str(archive),"--json","--out",str(out)]),0)
        first=json.loads(stream.getvalue())
        with contextlib.redirect_stdout(io.StringIO()) as stream:
            self.assertEqual(main(["summary",str(archive),"--json"]),0)
        self.assertEqual(first,json.loads(stream.getvalue()))
        self.assertTrue((out/"timeline.csv").exists())
        self.assertNotIn(b"\r\n",(out/"timeline.csv").read_bytes())

    def test_random_authority_partitions_match_integer_clock_reference(self):
        rng=random.Random(751)
        for case in range(30):
            points=sorted(rng.sample(range(12),rng.randrange(1,10)))
            events=[authority(f"{case}:{t}",t,domain=rng.choice(["NO_CURRENT_GRANT","FIELD_HARVEST","COURIER"])) for t in points]
            r=analyze(self.archive(events));actual=r["residents"][0]["domains"]
            expected={}
            for t in range(12):
                prior=[e for e in events if e["tick"]<=t]
                state=prior[-1]["state"]["domain"] if prior else "UNKNOWN"
                expected[state]=expected.get(state,0)+1
            self.assertEqual(actual,expected)
        self.assertEqual(scheduled(dict(day_ticks=24,work=[[0,12]]),6,54),24)

if __name__=="__main__":unittest.main()
