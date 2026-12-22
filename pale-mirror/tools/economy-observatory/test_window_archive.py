from pathlib import Path
import tempfile
import unittest
from store import Store
from window_archive import capture, daily_report, DAY


class WindowArchiveTests(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.panel = Path(temporary.name) / 'panel.sqlite'
        self.output = Path(temporary.name) / 'archive.sqlite'
        self.store = Store(self.panel)

    def ingest(self, rows, session='s'):
        self.store.ingest(dict(schema=1, world='w', session=session, records=rows))

    @staticmethod
    def snapshot(tick):
        return dict(id='snapshot:' + str(tick), kind='snapshot', revision=tick+1, tick=tick,
                    settlements=[dict(id='t', residents=30, hungry=2)], stocks=[], jobs=[],
                    map=dict(route=['not retained']))

    @staticmethod
    def flow(tick, identity=None):
        return dict(id=identity or 'receipt:' + str(tick), tick=tick, revision=tick+1,
                    kind='flow', town='t', item='minecraft:bread', category='MEAL', quantity=1)

    def test_thirty_days_survive_rotating_panel_and_late_receipt_without_double_count(self):
        end = 30*DAY
        for start in range(0, end+1, 10_000):
            points = [self.snapshot(tick) for tick in range(start, min(start+10_000, end+100), 100)]
            flows = [self.flow(point['tick']) for point in points if point['tick'] > 0]
            self.ingest(points+flows)
            self.store.prune()
            capture(self.panel, self.output, 'w', 0, end)
        late = self.flow(100, 'late')
        self.ingest([late])
        self.ingest([late])
        capture(self.panel, self.output, 'w', 0, end)
        capture(self.panel, self.output, 'w', 0, end)
        report = daily_report(self.output)
        with self.store.connect() as db:
            self.assertEqual(4096, db.execute('SELECT count(*) FROM samples').fetchone()[0])
        self.assertEqual(30, len(report['days']))
        self.assertTrue(all(day['complete'] for day in report['days']))
        self.assertEqual(7200, sum(day['samples'] for day in report['days']))
        self.assertEqual(241, report['days'][0]['flows'][0][3])
        self.assertEqual(240, report['days'][-1]['flows'][0][3])
        self.assertNotIn('map', report['days'][0]['opening'])

    def test_missing_receipt_detail_and_missing_sample_are_explicit(self):
        self.ingest([self.snapshot(100), self.snapshot(300), self.flow(200)])
        with self.store.connect() as db:
            db.execute('DELETE FROM flows')
        capture(self.panel, self.output, 'w', 0, 300)
        report = daily_report(self.output)
        day, = report['days']
        self.assertFalse(day['complete'])
        self.assertEqual(200, day['maxInterval'])
        self.assertEqual(1, day['missingDetails']['flow'])
        self.assertEqual([], day['flows'])

    def test_other_session_is_not_merged(self):
        self.ingest([self.snapshot(100)])
        capture(self.panel, self.output, 'w', 0, 300)
        self.ingest([self.snapshot(200)], 'new-session')
        with self.assertRaisesRegex(ValueError, 'binding differs'):
            capture(self.panel, self.output, 'w', 0, 300)


if __name__ == '__main__':
    unittest.main()
