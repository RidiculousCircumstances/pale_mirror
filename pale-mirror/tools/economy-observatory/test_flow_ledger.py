import unittest
from flow_ledger import build_flow_ledger


class FlowLedgerTest(unittest.TestCase):
    def test_partial_receipt_deduplicates_exact_identity_without_inventing_harvest(self):
        actor = dict(economicOwner='t', account='actor', custody='Actor', item='wheat', lot='a')
        store = dict(economicOwner='t', account='store', custody='Container', item='wheat', lot='a')
        base = dict(type='effect', owner='stock-t', operation='transfer', sequence=2, kind='Transfer', town='t',
                    postings=[dict(holding=actor, delta=-5), dict(holding=store, delta=5)])
        holdings = [dict(town='t', stockOwner='stock-t', holding=actor, boundary='opening', quantity=8),
                    dict(town='t', stockOwner='stock-t', holding=actor, boundary='independentClosing', quantity=3),
                    dict(town='t', stockOwner='stock-t', holding=store, boundary='independentClosing', quantity=5)]
        result = build_flow_ledger(holdings, [base, base, dict(type='endpoint', checkedStockOwners=['stock-t'])], 'A')
        self.assertEqual(result['receipt_count'], 1)
        self.assertEqual([x['residual'] for x in result['balances']], [0, 0])
        self.assertEqual(result['receipt_kinds'], {'Transfer': 1})
        second = dict(base, sequence=3, postings=[dict(holding=actor, delta=-1), dict(holding=store, delta=1)])
        result = build_flow_ledger(holdings, [base, second, dict(type='endpoint', checkedStockOwners=['stock-t'])], 'A')
        self.assertEqual(result['receipt_count'], 2)
        self.assertEqual([x['residual'] for x in result['balances']], [-1, 1])

    def test_missing_independent_endpoint_or_owner_gap_does_not_become_a_balanced_loss(self):
        holding = dict(economicOwner='t', account='store', custody='Container', item='wheat', lot='a')
        row = dict(town='t', stockOwner='stock-t', holding=holding, boundary='opening', quantity=3)
        result = build_flow_ledger([row], [], 'A')
        self.assertIsNone(result['balances'][0]['residual'])
        result = build_flow_ledger([row], [dict(type='endpoint', checkedStockOwners=['stock-t']), dict(type='gap', owner='stock-t')], 'A')
        self.assertEqual(result['balances'][0]['coverage'], 'UNKNOWN')

    def test_conflicting_effect_is_rejected(self):
        base = dict(type='effect', owner='stock-t', operation='transfer', sequence=2, kind='Transfer', town='t', postings=[])
        with self.assertRaises(ValueError):
            build_flow_ledger([], [base, dict(base, kind='Consume')], 'A')


if __name__ == '__main__':
    unittest.main()
