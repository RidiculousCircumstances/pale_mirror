import unittest
from pathlib import Path
import sys
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
from labour_observatory.reliability import analyze_incidents


class ReliabilityTests(unittest.TestCase):
    def event(self, tick, kind, facts=None, **fields):
        return dict(id=f'{tick}:{kind}', tick=tick, kind=kind, settlement='town', resident='worker',
                    execution='job', generation=3, facts=facts or {}, **fields)

    def sample(self, tick, **facts):
        return self.event(tick, 'obligation', dict(authorityKnown=True, domain='PRODUCTION',
                                 jobObserved=True, phase='TO_DESTINATION', **facts))

    def wait(self, tick, phase, **facts):
        return self.event(tick, 'wait_transition', dict(resultKey='exact-result', consumer='owner',
                                 channel='delivery', sinceTick=1, deadlineTick=20, **facts),
                          phase=phase, reason='REVIEW')

    def test_legal_wait_before_deadline_and_exact_wake_closes(self):
        armed = self.wait(1,'ARMED')
        row, = analyze_incidents([armed], 0, 10, True)
        self.assertEqual('DECLARED_WAIT',row['status'])
        row, = analyze_incidents([armed],0,30,True)
        self.assertEqual('DEADLINE_PASSED_NO_WAKE_OBSERVED',row['status'])
        row, = analyze_incidents([armed,self.wait(20,'CONDITION_READY'),self.wait(21,'REVIEWING')],0,30,True)
        self.assertEqual('WAIT_RESOLVED',row['status'])
        self.assertEqual((20,21),(row['ready_tick'],row['resolved_tick']))

    def test_loss_of_coverage_cannot_assert_absence_of_wake(self):
        row, = analyze_incidents([self.wait(1,'ARMED')],0,30,False)
        self.assertEqual('WAIT_COVERAGE_INCOMPLETE',row['status'])

    def test_ready_stock_without_observed_registration_and_then_resolved(self):
        facts=dict(stockWaitKey='stock-op',stockWaitOwner='stock',stockWaitRegistration='NOT_OBSERVED',stockResultReady=True)
        rows=analyze_incidents([self.sample(1,**facts),self.sample(101,**facts)],0,201,True)
        row=next(row for row in rows if row['kind']=='STOCK_WAIT')
        self.assertEqual('READY_WITHOUT_RETAINED_WAKE_OBSERVED',row['status'])
        rows=analyze_incidents([self.sample(1,**facts), self.sample(101,**facts), self.sample(150)],0,201,True)
        row=next(row for row in rows if row['kind']=='STOCK_WAIT')
        self.assertEqual('STOCK_WAIT_RESOLVED',row['status'])
        self.assertEqual(150,row['resolved_tick'])

    def test_alternating_targets_and_repeated_publication_do_not_reset_age(self):
        def reject(tick, target, rev, geometry=1):
            return self.event(tick,'decision',source='movement-refusal',observed_inputs=dict(
                failure='NO_PATH',targets=[target],origin='here',profile='worker',geometryRevision=geometry,
                goalRevision=rev,order=f'order-{rev}',lastTick=tick))
        first = reject(2,'a',1)
        rows=analyze_incidents([self.sample(1,obligationStartedAt=0,position='here'),first,
               dict(first,id='duplicate-view'),reject(3,'b',2),reject(4,'a',3),reject(6,'a',4,geometry=2),
               self.sample(8,position='here')],0,10,True)
        attempts=[r for r in rows if r['kind']=='ROUTE_ATTEMPT']
        repeat=next(r for r in attempts if r['targets']==['a'] and r['geometry_revision']==1)
        self.assertEqual((2,2,'REPEATED_REFUSED_TARGET'),(repeat['observations'],repeat['different_revisions'],repeat['status']))
        self.assertEqual(3,len(attempts))
        age=next(r for r in rows if r['kind']=='OBLIGATION_AGE')
        self.assertEqual(8,age['observed_age_ticks'])
        self.assertIsNone(age['last_physical_progress_tick'])

    def test_closed_grant_and_exact_held_item_with_valid_continuation_or_pending_excluded(self):
        release=self.event(2,'authority',dict(releasedObligation='job',releasedGeneration=3,continuationExecutions=[]),
                           state=dict(pending=False))
        held=self.event(3,'equipment_observation',dict(reserved=True,holder='worker',nativePending=False),
                        equipment='tool')
        row,=analyze_incidents([release,held],0,10,True)
        self.assertEqual('RELEASED_GRANT_HOLD_OBSERVED',row['status'])
        # A truncated archive can omit a continuation without providing a gap
        # row; exact item observations must not establish an orphan hold then.
        row,=analyze_incidents([release,held],0,10,False)
        self.assertEqual('HOLD_COVERAGE_INCOMPLETE',row['status'])
        continuation=dict(release,facts=dict(release['facts'],continuationExecutions=[dict(obligation='job',generation=3)]))
        self.assertEqual([],analyze_incidents([continuation,held],0,10,True))
        self.assertEqual([],analyze_incidents([release,dict(held,facts=dict(held['facts'],nativePending=True))],0,10,True))
        released=dict(held,tick=5,facts=dict(reserved=False))
        row,=analyze_incidents([release,held,released],0,10,True)
        self.assertEqual('HOLD_RELEASED',row['status'])
        row,=analyze_incidents([release,held,released],0,10,False)
        self.assertEqual('HOLD_COVERAGE_INCOMPLETE',row['status'])

    def test_admission_reasons_group_by_actual_selection_and_observed_subject(self):
        first=self.event(2,'decision',source='admission-exclusion',observed_inputs=dict(
            selectionKey='selection',subject='hoe',subjectRevision=4,predicate='TOOL_NOT_IN_CONTAINER'))
        second=dict(first,tick=3,observed_inputs=dict(first['observed_inputs'],subject='worker',predicate='NO_STAFFING_PERMISSION'))
        rows=analyze_incidents([first,first,second],0,10,True)
        self.assertEqual({'TOOL_NOT_IN_CONTAINER','NO_STAFFING_PERMISSION'},{r['predicate'] for r in rows})


if __name__=='__main__':
    unittest.main()
