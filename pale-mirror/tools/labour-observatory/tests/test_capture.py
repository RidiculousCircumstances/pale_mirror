"""Exercise the actual controller/normalizer/archive path without a Minecraft process."""
import json
from pathlib import Path
import shutil
import sys
import tempfile
import unittest
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
from labour_observatory.archive import EvidenceError, load, save
from labour_observatory.analysis import analyze
from labour_observatory.native import Capture, NativeClient
from labour_observatory.trace import import_trace

FIXTURE = Path(__file__).parent/'fixtures/example.jfr.events.jsonl'

class FakeNative:
    parse = staticmethod(NativeClient.parse)
    def __init__(self, runtime):
        self.calls=[]
        self.value=dict(state='NONE')
        self.file=runtime/'debug/pale-mirror/activities/activity-example.jfr'
        self.file.parent.mkdir(parents=True)
        self.file.write_bytes(b'controlled native source; no Minecraft')
        for suffix in ('.events.jsonl','.summary.json'):
            shutil.copyfile(Path(str(FIXTURE).removesuffix('.events.jsonl')+suffix),Path(str(self.file)+suffix))
    def info(self):
        self.calls.append('info')
        return dict(self.value)
    def command(self,command):
        self.calls.append(command)
        if command.startswith(('bounded ', 'bounded_choice ')):
            self.value=dict(state='RECORDING',controller='controller',bounded=True,world='world:example',incarnation='incarnation-example',
                            startTick=0,endTick=12,session=dict(file=str(self.file)))
        if command.startswith('stop_owned '): self.value['state']='SAVED'
        return 'PM_LABOUR_CAPTURE '+json.dumps(self.value)

class CaptureTests(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory();self.addCleanup(self.temp.cleanup)
        self.root=Path(self.temp.name);self.runtime=self.root/'runtime';self.client=FakeNative(self.runtime)
    def start(self):
        path=self.root/'capture'
        Capture.start(self.runtime,path,'all',30,4,500,4,self.client)
        return Capture(path,self.client)
    def test_requested_start_status_stop_save_and_offline_repeat(self):
        c=self.start()
        self.assertEqual(c.status()['state'],'RECORDING')
        self.assertEqual(c.stop()['state'],'SAVED')
        self.assertEqual(sum(x.startswith('stop_owned ') for x in self.client.calls),1)
        self.assertTrue((c.path/'source'/self.client.file.name).exists())
        self.assertEqual(analyze(c.path/'archive'),analyze(c.path/'archive'))
        self.client.info=lambda: self.fail('saved capture must work with server offline')
        self.assertEqual(c.status()['state'],'SAVED')
    def test_autofinished_capture_is_collected_without_another_stop(self):
        c=self.start();self.client.value['state']='SAVED'
        self.assertEqual(c.status()['state'],'SAVED')
        self.assertFalse(any(x.startswith('stop_owned ') for x in self.client.calls))
    def test_foreign_controller_is_never_stopped(self):
        c=self.start();self.client.value['controller']='someone-else'
        with self.assertRaises(EvidenceError):c.stop()
        self.assertFalse(any(x.startswith('stop_owned ') for x in self.client.calls))
    def test_source_failure_is_saved_incomplete_and_offline_status_is_available(self):
        c=self.start();Path(str(self.client.file)+'.events.jsonl').write_text('{}\n')
        result=c.stop()
        self.assertEqual(result['state'],'SAVED_INCOMPLETE')
        self.assertTrue((c.path/'source'/self.client.file.name).exists())
        self.assertEqual(Capture(c.path,self.client).status()['state'],'SAVED_INCOMPLETE')
    def test_choice_capture_uses_explicit_mode_and_retains_bounded_packet(self):
        path=self.root/'choice-capture'
        Capture.start(self.runtime,path,'pale_mirror:northwatch',30,4,500,4,self.client,choice=True)
        self.assertTrue(any(c.startswith('bounded_choice pale_mirror:northwatch ') for c in self.client.calls))
        packet=self.client.file.parent/'choice-11111111-1111-1111-1111-111111111111'
        packet.mkdir(); (packet/'manifest.json').write_text('{"complete": false}')
        (packet/'input-1.json.partial').write_text('partial preserved')
        self.client.value['choice']=dict(directory=str(packet))
        result=Capture(path,self.client).stop()
        self.assertEqual(result['state'],'SAVED')
        retained=path/'source'/packet.name
        self.assertEqual((retained/'input-1.json.partial').read_text(),'partial preserved')
        self.assertFalse(json.loads((retained/'manifest.json').read_text())['complete'])
    def test_native_relative_paths_are_resolved_from_the_selected_runtime(self):
        path=self.root/'relative-capture'
        Capture.start(self.runtime,path,'settlement:1',30,4,500,4,self.client,choice=True)
        packet=self.client.file.parent/'choice-11111111-1111-1111-1111-111111111111'
        packet.mkdir(); (packet/'manifest.json').write_text('{"complete": false}')
        self.client.value['choice']=dict(directory=str(packet.relative_to(self.runtime)))
        self.client.value['session']['file']=str(self.client.file.relative_to(self.runtime))
        self.client.value['state']='SAVED'
        result=Capture(path,self.client).status()
        self.assertEqual(result['state'],'SAVED')
        self.assertFalse(result['choice_complete'])
        self.assertTrue((path/'source'/packet.name/'manifest.json').exists())
        self.assertTrue((path/'source'/self.client.file.name).exists())

    def test_choice_rejects_all_settlements_before_control(self):
        with self.assertRaises(EvidenceError):
            Capture.start(self.runtime,self.root/'bad-choice','all',30,4,500,4,self.client,choice=True)
        self.assertFalse(self.client.calls)
    def test_choice_collection_refuses_symlink_to_foreign_data(self):
        c=self.start()
        packet=self.client.file.parent/'choice-11111111-1111-1111-1111-111111111111'
        packet.mkdir(); (packet/'manifest.json').symlink_to(self.client.file)
        self.client.value['choice']=dict(directory=str(packet))
        with self.assertRaises(EvidenceError): c.stop()

    def test_existing_trace_and_invalid_bounds_are_rejected_before_mutation(self):
        self.client.value=dict(state='RECORDING',controller='foreign')
        with self.assertRaises(EvidenceError):self.start()
        self.assertFalse(any(c.startswith('bounded') for c in self.client.calls))
        with self.assertRaises(EvidenceError):Capture.start(self.runtime,self.root/'bad','all',0,4,500,4,self.client)
    def test_lost_mutation_response_is_not_retried(self):
        original=self.client.command
        def lost(command):original(command);return 'reply lost'
        self.client.command=lost
        with self.assertRaises(EvidenceError):self.start()
        self.assertEqual(sum(x.startswith('bounded') for x in self.client.calls),1)
        self.assertEqual(json.loads((self.root/'capture/capture.json').read_text())['state'],'START_UNCONFIRMED')
    def test_fixture_lineage_statuses_latencies_and_disjoint_balance(self):
        path=import_trace(FIXTURE,self.root/'archive');r=analyze(path)
        self.assertTrue(r['complete'])
        a=next(p for p in r['residents'] if p['resident']=='resident:n')
        self.assertEqual(a['domains'],{'NO_CURRENT_GRANT':4,'FIELD_HARVEST':8})
        self.assertEqual((a['starts'],a['completions']),(1,1))
        correlation=r['correlations'][0]
        self.assertEqual(correlation['authorized_quantity'],2,'latest quota, never sum publications')
        self.assertEqual(correlation['admission_to_first_result_ticks'],7,'use earliest retained admission')
        self.assertIsNone(correlation['admission_to_start_ticks'],'uncorrelated transition must not invent exact lineage')
        self.assertEqual(correlation['admission_to_first_assignment_observation_ticks'],5)
        self.assertEqual(correlation['confirmed_output_quantity'],2)
        self.assertTrue(r['planning'][0]['work_limit'])
        self.assertEqual(r['planning'][0]['queued_nanos'],20)
        self.assertIn('admitted',r['planning'][0]['unavailable_metrics'])
        self.assertEqual(r['blockers'][0]['observations'],1)
        self.assertEqual(r['productivity'][0]['effect_correlated_output'],{'grain':2})
        self.assertEqual(r['productivity'][0]['confirmed_output'],{'grain':2,'bread':4},'a transfer and repeated station receipt do not produce another batch')
        self.assertEqual(r['productivity'][0]['confirmed_consequences']['meal-consequence:APPLIED'],1)
        self.assertEqual(r['duplicate_results'],1)
    def test_gap_does_not_resurrect_pre_gap_phase_or_eligibility(self):
        from test_analysis import manifest,authority
        m=manifest();events=[authority('base',0),dict(id='phase',kind='phase',tick=0,resident='a',state='WORK',valid_until=12),
                dict(id='available',kind='availability',tick=0,resident='a',available=True,valid_until=12),
                dict(id='gap',kind='gap',tick=3),authority('recover',5)]
        r=analyze(save(self.root/'gap',m,events))
        last=next(e for e in r['timeline'] if e['resident']=='a' and e['start']==5)
        self.assertEqual((last['phase'],last['availability']),('UNKNOWN','UNKNOWN'))
    def test_retained_plan_has_observation_time_not_fabricated_admission_time(self):
        from test_analysis import manifest
        request=dict(id="snapshot",kind="request",tick=1,settlement="north",request_key="one",
                     accepted=True,admission_observed=False,quantity=3,item="grain")
        result=dict(id="result",kind="result",tick=8,settlement="north",request_key="one",result_key="result",
                    confirmed=True,quantity=2,item="grain")
        row=analyze(save(self.root/'retained',manifest(),[request,result]))['correlations'][0]
        self.assertIsNone(row['admitted_tick'])
        self.assertIsNone(row['admission_to_first_result_ticks'])
        self.assertEqual(row['confirmed_output_quantity'],2)
    def test_unordered_archive_overflow_does_not_extrapolate_dropped_transitions(self):
        from test_analysis import manifest,authority
        from unittest.mock import patch
        with patch('labour_observatory.archive.MAX_EVENTS',2):
            path=save(self.root/'overflow',manifest(),[authority('late',10),authority('earlier',0),authority('lost',5)])
        r=analyze(path)
        self.assertFalse(r['complete'])
        self.assertTrue(all(p['unknown_ticks']==12 for p in r['residents']))
    def test_missing_summary_and_sequence_gap_are_not_full_evidence(self):
        source=self.root/'gap.jfr.events.jsonl';rows=FIXTURE.read_text().splitlines();del rows[7]
        source.write_text('\n'.join(rows)+'\n')
        path=import_trace(source,self.root/'gap')
        m,_,_=load(path)
        self.assertFalse(m['complete'])
        self.assertTrue(any('summary' in e for e in m['issues']))
        self.assertTrue(any('sequence gap' in e for e in m['issues']))

if __name__=='__main__':unittest.main()
