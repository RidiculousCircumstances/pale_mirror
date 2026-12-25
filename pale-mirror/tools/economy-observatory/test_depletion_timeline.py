import unittest
from depletion_timeline import first_gap


class DepletionTimelineTest(unittest.TestCase):
    def test_stock_is_consumed_until_first_unbacked_requirement(self):
        p = dict(invocation='timed', capturedAt=0, events=[], producers={}, unboundArrivals=[1], heat=[],
                 supplies=[dict(origin='STOCK', item='grain', capturedQuantity=2, availableAt=0, event=None, scope=None),
                           dict(origin='ARRIVAL', item='grain', capturedQuantity=1, availableAt=19, event=None, scope=None)],
                 requirements=[dict(use='CONSUMER', item='grain', quantity=2, neededAt=10, event=None, scope=None),
                               dict(use='CONSUMER', item='grain', quantity=1, neededAt=20, event=None, scope=None)],
                 transfers=[dict(source=0, consumer=0, quantity=2), dict(source=1, consumer=1, quantity=1)])
        self.assertEqual(first_gap(p)['first_gap']['needed_at'], 20)
        self.assertEqual(first_gap(p)['first_gap']['missing'], 1)
        self.assertIsNone(first_gap(p, {1: {'readyAt': 19}})['first_gap'])
        self.assertEqual(first_gap(p, {1: {'readyAt': 21}})['first_gap']['needed_at'], 20)
        self.assertEqual(first_gap(p, {1: {'readyAt': 20}})['first_gap']['needed_at'], 20)
        self.assertIsNone(first_gap(p, {1: {'readyAt': 20, 'beforeSameTickUse': True}})['first_gap'])
        self.assertIsNone(first_gap(p, speculative=True)['first_gap'])


if __name__ == '__main__':
    unittest.main()
