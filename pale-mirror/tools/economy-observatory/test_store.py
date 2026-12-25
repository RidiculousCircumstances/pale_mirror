from contextlib import contextmanager
import tempfile
import unittest
from pathlib import Path
from store import Store
from food_balance import capture, compare

class Observations(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory();self.addCleanup(self.tmp.cleanup)
        self.store=Store(Path(self.tmp.name)/'test.sqlite')
    def batch(self,records,session='one'):
        return dict(schema=1,world='world',name='Test',session=session,records=records)
    def sample(self,tick=100,revision=1):
        return dict(id='snapshot:'+str(revision),kind='snapshot',tick=tick,revision=revision,status='ACTIVE',settlements=[],stocks=[])
    def sale(self):
        return dict(id='accepted-1',kind='sale',tick=99,revision=1,seller='a',buyer='b',item='minecraft:bread',quantity=3,goodsUnitRaw=2500000,deliveryUnitRaw=500000)
    def test_material_balance_survives_a_skipped_snapshot_but_fences_uncertain_receipts(self):
        town = dict(id='b', name='River', residents=2, productionPlanSequence=1,
                    foodOutlook=dict(asOfTick=100, horizonTicks=10, plannedHarvest=0,
                                     plannedBake=0, householdNeed=4))
        opening = dict(self.sample(), settlements=[town])
        self.store.ingest(self.batch([opening]))
        with self.store.connect() as db:
            baseline = capture(db, 'world')
        def gap(reason, tick):
            return dict(id=reason, kind='gap', tick=tick, revision=2, reason=reason)
        self.store.ingest(self.batch([gap('snapshot_skipped', 104), dict(self.sale(), tick=105),
                                      self.sample(110, 3)]))
        with self.store.connect() as db:
            row, = compare(db, baseline)
            self.assertEqual(('COMPLETE', 3), (row['status'], row['settledFood'][0]['units']))
        self.store.ingest(self.batch([gap('observer_overrun', 108)]))
        with self.store.connect() as db:
            row, = compare(db, baseline)
            self.assertEqual(('GAP', 'observer_overrun'), (row['status'], row['reason']))

    def test_replay_after_commit_and_process_restart_is_not_a_second_sale(self):
        batch=self.batch([self.sample(),self.sale()]);self.store.ingest(batch);self.store.ingest(batch)
        self.store=Store(self.store.path);self.store.ingest(batch)
        result=self.store.view({});self.assertEqual(result['matrix'][0]['quantity'],3)
        self.assertEqual(result['matrix'][0]['goods_raw'],7500000)
        self.assertEqual(result['matrix'][0]['delivery_raw'],1500000)
        self.assertEqual(result['daily'][0]['receipts'],1)
        self.assertEqual(self.store.view({'town':'absent'})['matrix'],[])
        self.store.ingest(self.batch([self.sample(120,2)],'two'))
        self.assertEqual(self.store.view({})['gaps'][0]['reason'],'process_restart')
    def test_restored_timeline_replaces_discarded_flows_and_sale_invoices(self):
        settled = self.sale()
        replayed_flow = dict(id='effect-5', kind='flow', tick=120, revision=2, town='a',
                             item='minecraft:bread', category='PRODUCTION_OUTPUT', quantity=4)
        abandoned = self.batch([self.sample(140, 2), replayed_flow,
                                {**settled, 'id': 'abandoned-sale', 'tick': 137}])
        self.store.ingest(self.batch([self.sample(), settled]))
        self.store.ingest(abandoned)
        self.store.ingest(self.batch([self.sample(130, 3), {**replayed_flow, 'tick': 120, 'quantity': 2}], 'restored'))
        self.store.ingest(abandoned)
        result = self.store.view({})
        self.assertEqual([sale['id'] for sale in result['sales']], ['accepted-1'])
        self.assertEqual(result['daily'][0]['receipts'], 1)
        self.assertEqual(result['flows'][0]['quantity'], 2)
        self.assertEqual(result['world']['last_tick'], 130)
        self.assertIn('checkpoint_restore', {gap['reason'] for gap in result['gaps']})

    def test_history_read_survives_concurrent_retention_in_one_wal_snapshot(self):
        self.store.ingest(self.batch([self.sample(100,1),self.sample(200,2)]))
        connect=self.store.connect
        deleted=[]
        @contextmanager
        def reader():
            with connect() as db:
                def prune_before_history_body(sql):
                    if 'SELECT body FROM samples' in sql and 'AND revision=1' in sql:
                        with connect() as writer:
                            writer.execute('DELETE FROM samples WHERE world=? AND revision=1',('world',))
                        deleted.append(True)
                db.set_trace_callback(prune_before_history_body)
                yield db
        self.store.connect=reader
        result=self.store.view({})
        self.assertEqual(deleted,[True],"retention committed while the view was being assembled")
        self.assertEqual([r['tick'] for r in result['history']],[100,200])
        self.store.connect=connect
        self.assertEqual([r['tick'] for r in self.store.view({})['history']],[200])

    def test_invalid_batch_is_atomic(self):
        bad=self.sale();bad['quantity']=-1
        with self.assertRaises(ValueError):self.store.ingest(self.batch([self.sample(),bad]))
        self.assertEqual(self.store.view({})['worlds'],[])
    def test_pruned_receipt_cannot_reinflate_daily_aggregate(self):
        batch=self.batch([self.sample(),self.sale()]);self.store.ingest(batch)
        self.store.ingest(self.batch([self.sample(24000*31,2)]));self.store.prune()
        self.store.ingest(batch)
        with self.store.connect() as db:
            self.assertEqual(db.execute('SELECT sum(receipts) FROM trade_days').fetchone()[0],1)
        self.assertEqual(self.store.view({})['sales'],[])
    def test_direction_filters_intersect_with_town_and_resource_before_aggregation(self):
        first=self.sale()
        reverse={**first,'id':'reverse','seller':'b','buyer':'a','quantity':10}
        other={**first,'id':'other','seller':'a','buyer':'c','quantity':20}
        self.store.ingest(self.batch([self.sample(),first,reverse,other]))
        view=self.store.view({'seller':'a','buyer':'b','town':'b','item':'minecraft:bread'})
        self.assertEqual([s['id'] for s in view['sales']],['accepted-1'])
        self.assertEqual(view['matrix'][0]['quantity'],3)
        self.assertEqual(view['daily'][0]['quantity'],3)
        self.assertEqual(self.store.view({'seller':'a','buyer':'b','town':'c'})['matrix'],[])
if __name__=='__main__': unittest.main()
