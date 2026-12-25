import unittest
from chain_view import ChainView


def witness():
    return dict(invocation='test', capturedAt=10, producers={'bake': {'kind': 'STATION'}}, unboundArrivals=[],
                events=[dict(id='bake', product='bread', output=1, rank=0, startsAt=5, releasedAt=7, heatScope=None)],
                supplies=[dict(origin='STOCK', item='grain', capturedQuantity=3, availableAt=0, event=None, scope=None),
                          dict(origin='PRODUCTION', item='bread', capturedQuantity=1, availableAt=7, event='bake', scope=None)],
                requirements=[dict(use='INPUT', item='grain', quantity=3, neededAt=5, event='bake', scope='oven'),
                              dict(use='CONSUMER', item='bread', quantity=1, neededAt=8, event=None, scope=None)],
                transfers=[dict(source=0, consumer=0, quantity=3), dict(source=1, consumer=1, quantity=1)], heat=[])


class ChainViewTest(unittest.TestCase):
    def test_bounded_traversal_resumes_without_losing_origins(self):
        view = ChainView(witness())
        partial = view.trace('bread', 2)
        self.assertEqual(partial['status'], 'PARTIAL_BUDGET')
        completed = view.trace('bread', 20, partial['cursor'])
        self.assertEqual(completed['status'], 'CHECKED_PLAN')
        self.assertEqual([e['id'] for e in completed['events']], ['bake'])
        self.assertEqual(len(completed['transfers']), 2)
        self.assertEqual([s['item'] for s in completed['supplies']], ['grain', 'bread'])

    def test_date_scope_and_shared_quantity_are_checked(self):
        data = witness()
        data['supplies'][0]['availableAt'] = 6
        with self.assertRaises(ValueError):
            ChainView(data)
        data = witness()
        data['requirements'].append(dict(use='CONSUMER', item='grain', quantity=1, neededAt=8, event=None, scope=None))
        data['transfers'].append(dict(source=0, consumer=2, quantity=1))
        with self.assertRaises(ValueError):
            ChainView(data)

    def test_unbound_future_arrival_stays_uncertain(self):
        data = witness()
        data['supplies'][0]['origin'] = 'ARRIVAL'
        data['unboundArrivals'] = [0]
        result = ChainView(data).trace('bread', 20)
        self.assertEqual(result['status'], 'PARTIAL_BINDING')
        self.assertEqual(result['uncertain'], ['UNBOUND_ARRIVAL:0'])


if __name__ == '__main__':
    unittest.main()
