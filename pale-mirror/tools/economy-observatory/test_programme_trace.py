import unittest
from programme_trace import trace


def receipt(sequence, action, postings, **references):
    return dict(type='effect', owner='stock', sequence=sequence, references=dict(action=action, **references),
                postings=[dict(holding=dict(lot=lot), delta=quantity) for lot, quantity in postings])


class ProgrammeTraceTest(unittest.TestCase):
    def test_mixed_recipe_receipt_is_counted_once_and_meal_has_recipient(self):
        rows = [receipt(1, 'TAKE', [('a', -2), ('a', 2)]),
                receipt(2, 'Recipe', [('a', -2), ('b', -1), ('bread', 1)],
                        inputLots={'a': 2, 'b': 1}, output='bread', intent='order-one'),
                receipt(3, 'CONSUME', [('bread', -1)], actor='resident-a')]
        result = trace(rows + [rows[1]], ['a', 'b'], 10)
        self.assertEqual(result['status'], 'RETAINED_RECEIPTS')
        self.assertEqual(result['spent'], 3)
        self.assertEqual(result['lots'], ['a', 'b', 'bread'])
        self.assertEqual(result['receipts'][-1]['references']['actor'], 'resident-a')

    def test_mixed_outputs_and_missing_postings_preserve_uncertainty(self):
        rows = [receipt(1, 'Recipe', [('a', -1), ('bread', 1)], inputLots={'a': 2}, output='bread'),
                receipt(2, 'Recipe', [('bread', -1)], inputLots={'bread': 1}, output='missing')]
        result = trace(rows, ['a'], 10)
        self.assertEqual(result['status'], 'PARTIAL_BINDING')
        self.assertEqual([x['reason'] for x in result['unresolved']], ['INPUT_POSTING_MISMATCH', 'OUTPUT_POSTING_MISSING'])
        self.assertNotIn('missing', result['lots'])

    def test_budget_and_conflicting_receipt(self):
        rows = [receipt(1, 'TAKE', [('a', -1), ('a', 1)]), receipt(2, 'PLACE', [('a', -1), ('a', 1)])]
        self.assertEqual(trace(rows, ['a'], 1)['status'], 'PARTIAL_BUDGET')
        with self.assertRaises(ValueError):
            trace(rows + [receipt(2, 'CONSUME', [('a', -1)])], ['a'], 10)


if __name__ == '__main__':
    unittest.main()
