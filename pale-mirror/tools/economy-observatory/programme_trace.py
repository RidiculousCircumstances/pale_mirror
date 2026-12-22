"""Trace exact retained stock receipts from material lots to uses and output lots.

The receipt is the unit of evidence. A recipe that mixes lots does not assign
its whole output independently to each input, and a transfer is not production.
The trace is bounded by receipts and does not infer missing history.
"""
import argparse
import collections
import json
from pathlib import Path


def receipt_key(effect):
    return effect['owner'], effect['sequence']


def trace(rows, roots, budget):
    if budget < 1 or not roots:
        raise ValueError('require at least one lot and a positive receipt budget')
    by_lot = collections.defaultdict(list)
    by_receipt = {}
    for row in rows:
        if row.get('type') != 'effect':
            continue
        key = receipt_key(row)
        if key in by_receipt:
            if by_receipt[key] != row:
                raise ValueError('receipt identity has differing facts')
            continue
        by_receipt[key] = row
        for lot in {posting['holding']['lot'] for posting in row['postings']}:
            by_lot[lot].append(key)

    pending = collections.deque(sorted(set(roots)))
    visited_lots, visited_receipts = set(), set()
    receipts, unresolved = [], []
    spent = 0
    while pending:
        lot = pending.popleft()
        if lot in visited_lots:
            continue
        visited_lots.add(lot)
        for key in by_lot[lot]:
            if key in visited_receipts:
                continue
            if spent >= budget:
                return dict(status='PARTIAL_BUDGET', roots=roots, lots=sorted(visited_lots),
                            receipts=sorted(receipts, key=receipt_key), unresolved=unresolved, spent=spent)
            spent += 1
            visited_receipts.add(key)
            row = by_receipt[key]
            refs = row.get('references', {})
            receipts.append(row)
            if refs.get('action') == 'Recipe':
                output = refs['output']
                source = refs['inputLots']
                if not any(p['delta'] > 0 and p['holding']['lot'] == output for p in row['postings']):
                    unresolved.append(dict(receipt=key, reason='OUTPUT_POSTING_MISSING'))
                else:
                    pending.append(output)
                for source_lot, quantity in source.items():
                    debited = -sum(p['delta'] for p in row['postings']
                                   if p['delta'] < 0 and p['holding']['lot'] == source_lot)
                    if debited != quantity:
                        unresolved.append(dict(receipt=key, lot=source_lot, reason='INPUT_POSTING_MISMATCH'))
            elif not refs and row.get('kind') in ('StationStockCold', 'Observed'):
                unresolved.append(dict(receipt=key, reason='TYPED_REFERENCES_UNAVAILABLE'))
    absent = [lot for lot in roots if lot not in by_lot]
    return dict(status='PARTIAL_BINDING' if unresolved or absent else 'RETAINED_RECEIPTS', roots=roots,
                lots=sorted(visited_lots), absent=absent,
                receipts=sorted(receipts, key=receipt_key), unresolved=unresolved, spent=spent)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('observations', type=Path)
    parser.add_argument('--lot', action='append', required=True)
    parser.add_argument('--budget', type=int, default=32768)
    parser.add_argument('--out', type=Path, required=True)
    args = parser.parse_args()
    with args.observations.open() as source, args.out.open('x') as output:
        json.dump(trace(map(json.loads, source), args.lot, args.budget), output, indent=2)


if __name__ == '__main__':
    main()
