import unittest
from constraint_report import intervals, exact_stock_ticks


def state(lower, upper, **changes):
    row = dict(station='oven', town='town', ticks=dict(lower=lower, upper=upper), order='bread', operation=None,
               transformed=False, restock=[], retained=True, ready1000=False, worker=None, pending=False,
               firstBatchInputsReady=False, firstBatchHeatReady=False, outputSpaceReady=True, productionPermissions=['worker'])
    return dict(row, **changes)


class ConstraintReportTest(unittest.TestCase):
    def test_parallel_restrictions_count_the_same_ticks_once(self):
        result = intervals([state(0, 0), state(30, 30, order=None)], 0, 30)[0]
        self.assertEqual(result['covered'], 30)
        self.assertEqual(result['unknown'], 0)
        self.assertEqual(result['restrictions'], [{'reasons': ['HEAT_MISSING', 'INPUT_MISSING'], 'ticks': 30}])

    def test_native_boundary_requires_exact_confirmed_owner_operation(self):
        native = [dict(kind='effect', confirmed=True, inputs=dict(stockOperation='A'), tick=5.2),
                  dict(kind='effect', confirmed=True, inputs=dict(stockOperation='B'), tick=12.1),
                  dict(kind='effect', confirmed=False, inputs=dict(stockOperation='C'), tick=7)]
        exact = exact_stock_ticks(native)
        rows = [state(0, 10, stockOperation='A'), state(10, 20, order=None, stockOperation='B')]
        result = intervals(rows, 0, 20, exact)[0]
        self.assertEqual(result['covered'], 7)
        self.assertEqual(result['unknown'], 13)
        self.assertNotIn('C', exact)

    def test_ready_window_ends_at_heat_expiry_and_gap_stays_unknown(self):
        result = intervals([state(0, 5, ready1000=True, readyUntilTick=19), state(25, 30, order=None), state(40, 45)], 0, 45)[0]
        self.assertEqual(result['covered'], 25)
        self.assertEqual(result['unknown'], 20)
        self.assertEqual(result['restrictions'], [{'reasons': ['NO_ORDER'], 'ticks': 10}, {'reasons': ['READY_AWAITING_WORKER'], 'ticks': 15}])


if __name__ == '__main__':
    unittest.main()
