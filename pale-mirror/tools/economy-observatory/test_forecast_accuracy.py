import tempfile
import unittest
from pathlib import Path
from store import Store
from window_archive import capture
from forecast_accuracy import compare


class ForecastAccuracyTests(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.panel = Path(temporary.name)/'panel.sqlite'
        self.archive = Path(temporary.name)/'archive.sqlite'
        self.store = Store(self.panel)

    def ingest(self, *records):
        self.store.ingest(dict(schema=1,world='world',session='session',records=list(records)))

    def forecast(self, identity, lo, hi, quantity, kind='FEASIBLE_PLAN'):
        return dict(id=identity,kind='forecast',tick=lo,revision=lo,town='town',
                    evidence=dict(asOfTick=lo,endTick=hi,rows=[dict(item='wheat',category='EXTRACTION',type=kind,quantity=quantity)]))

    def flows(self, tick, quantity):
        return dict(id=f'flow:{tick}',kind='flow',tick=tick,revision=tick,town='town',item='wheat',category='EXTRACTION',quantity=quantity)

    def samples(self, through):
        self.ingest(*(dict(id=f'sample:{tick}',kind='snapshot',tick=tick,revision=tick,settlements=[]) for tick in range(0,through+1,100)))

    def test_original_error_dedup_and_revision(self):
        self.samples(300)
        original=self.forecast('original',0,200,12)
        self.ingest(original,original,self.forecast('revision',100,300,9),self.flows(150,8),self.flows(150,8))
        capture(self.panel,self.archive,'world',0,300)
        capture(self.panel,self.archive,'world',0,300)
        report=compare(self.archive)
        rows={row['forecast']:row for row in report['rows']}
        self.assertEqual(4, rows['original']['error'])
        self.assertEqual(1, rows['revision']['error'])
        self.assertTrue(rows['revision']['overlapsPrior'])
        self.assertEqual(1,report['summary'][0]['independentWindows'])
        self.assertEqual(.5,report['summary'][0]['wape'])

    def test_zero_missing_and_capacity_bound_are_distinct(self):
        self.samples(500)
        self.ingest(self.forecast('zero',100,200,5), self.forecast('upper',200,300,3,'UPPER_BOUND'),
                    self.forecast('capacity',300,400,1,'FEASIBLE_CAPACITY'), self.forecast('pending',400,600,4),
                    self.flows(250,4),self.flows(350,2))
        capture(self.panel,self.archive,'world',0,600)
        report=compare(self.archive)
        rows={row['forecast']:row for row in report['rows']}
        self.assertEqual(5,rows['zero']['error'])
        zero=next(row for row in report['summary'] if row['type']=='FEASIBLE_PLAN' and row['horizon']==100)
        self.assertIsNone(zero['wape'])
        self.assertEqual(1,rows['upper']['boundExceeded'])
        self.assertNotIn('error',rows['capacity'])
        self.assertEqual('IN_PROGRESS',rows['pending']['status'])
        self.assertNotIn('actual',rows['pending'])

    def test_small_sample_jitter_is_separate_from_strict_forecast_accuracy(self):
        self.ingest(*(dict(id=f'sample:{tick}',kind='snapshot',tick=tick,revision=tick,settlements=[])
                      for tick in (0,100,202,300,500,600)))
        self.ingest(self.forecast('jitter',0,300,12),self.forecast('missed',300,500,5),
                    self.flows(150,8),self.flows(450,3))
        capture(self.panel,self.archive,'world',0,600)
        report=compare(self.archive)
        rows={row['forecast']:row for row in report['rows']}
        self.assertEqual('INCOMPLETE_COVERAGE',rows['jitter']['status'])
        self.assertEqual(2,rows['jitter']['unobservedSampleTicks'])
        self.assertTrue(rows['jitter']['jitterQualified'])
        self.assertEqual(8,rows['jitter']['jitterObservedFlow'])
        self.assertEqual(4,rows['jitter']['jitterError'])
        self.assertNotIn('actual',rows['jitter'])
        self.assertNotIn('jitterQualified',rows['missed'])
        summary=next(row for row in report['summary'] if row['horizon']==300)
        self.assertEqual(0,summary['independentWindows'])
        self.assertEqual(1,summary['jitterQualifiedWindows'])
        self.assertEqual(.5,summary['jitterWape'])

    def test_explicit_gap_precludes_jitter_sensitivity(self):
        self.ingest(*(dict(id=f'sample:{tick}',kind='snapshot',tick=tick,revision=tick,settlements=[])
                      for tick in (0,100,201,300)))
        self.ingest(self.forecast('gap',0,300,5),self.flows(150,2),
                    dict(id='gap:loss',kind='gap',tick=175,revision=175,reason='observer_overrun'))
        capture(self.panel,self.archive,'world',0,300)
        row=compare(self.archive)['rows'][0]
        self.assertEqual('INCOMPLETE',row['receiptCoverage'])
        self.assertNotIn('jitterQualified',row)

    def test_export_capacity_is_not_extraction_or_a_sales_prediction(self):
        self.samples(500)
        legacy=self.forecast('legacy',100,200,7,'FEASIBLE_CAPACITY')
        legacy['evidence']['basis']={'stock':1}
        legacy['evidence']['rows'][0]['item']='minecraft:bread'
        modern=self.forecast('modern',200,300,9,'EXPORTABLE_NEW_OUTPUT_CAPACITY')
        modern['evidence']['evidenceSchema']=2
        modern['evidence']['rows'][0].update(item='minecraft:bread',category='CARGO_EXPORT')
        self.ingest(legacy,modern,
                    dict(id='export:old',kind='flow',tick=150,revision=150,town='town',item='minecraft:bread',category='CARGO_EXPORT',quantity=3),
                    dict(id='export:new',kind='flow',tick=250,revision=250,town='town',item='minecraft:bread',category='CARGO_EXPORT',quantity=4),
                    dict(id='bake',kind='flow',tick=150,revision=150,town='town',item='minecraft:bread',category='PRODUCTION_OUTPUT',quantity=11))
        capture(self.panel,self.archive,'world',0,500)
        rows={row['forecast']:row for row in compare(self.archive)['rows']}
        self.assertEqual('EXTRACTION',rows['legacy']['recordedCategory'])
        for name,quantity in [('legacy',3),('modern',4)]:
            row=rows[name]
            self.assertEqual('EXPORTABLE_NEW_OUTPUT_CAPACITY',row['type'])
            self.assertEqual('CARGO_EXPORT',row['category'])
            self.assertEqual(quantity,row['observedExports'])
            self.assertEqual('CONTEXT_ONLY',row['comparison'])
            for field in ('actual','error','capacityMinusActual','boundExceeded'):
                self.assertNotIn(field,row)

    def test_shared_stock_delivery_requirement_is_a_scoped_subset(self):
        self.samples(300)
        selected=self.forecast('stock-delivery',100,200,3,'SHARED_STOCK_DELIVERY_REQUIREMENT')
        selected['evidence']['rows'][0]['category']='LOCAL_SUPPLY'
        self.ingest(selected,dict(id='supply',kind='flow',tick=150,revision=150,town='town',item='wheat',category='LOCAL_SUPPLY',quantity=8))
        capture(self.panel,self.archive,'world',0,300)
        row=compare(self.archive)['rows'][0]
        self.assertEqual(8,row['observedLocalSupply'])
        self.assertEqual('CONTEXT_ONLY',row['comparison'])
        self.assertNotIn('error',row)
        self.assertNotIn('actual',row)

    def test_detail_gap_blocks_comparison(self):
        self.samples(300)
        self.ingest(self.forecast('first',100,300,3),self.flows(200,3))
        with self.store.connect() as db:
            db.execute('DELETE FROM flows')
        capture(self.panel,self.archive,'world',0,300)
        row=compare(self.archive)['rows'][0]
        self.assertEqual('INCOMPLETE_COVERAGE',row['status'])
        self.assertNotIn('actual',row)


if __name__=='__main__':
    unittest.main()
