"""Check conservation across captured owner effects and independent endpoint holdings.

The input is OwnerJournalReplay's JSONL. A posting is a change caused by one
persisted effect, never an assumed residual. An absent independent endpoint or
missing owner sequence makes the result explicitly incomplete.
"""
import argparse
import collections
import json
from pathlib import Path


def read_jsonl(path):
    with path.open() as rows:
        for line in rows:
            yield json.loads(line)


def location(town, holding):
    return (town, holding['economicOwner'], holding['account'], holding['custody'], holding['item'])


def build_flow_ledger(holdings, observations, branch):
    counts = collections.defaultdict(collections.Counter)
    owners = {}
    seen = {}
    incomplete = set()
    checked = set()
    events = collections.Counter()
    unknown_deltas = collections.Counter()
    transfer_material = collections.Counter()
    for observation in observations:
        kind = observation['type']
        if kind == 'gap':
            incomplete.add(observation['owner'])
            continue
        if kind == 'endpoint':
            checked.update(observation['checkedStockOwners'])
            continue
        if kind == 'coverage':
            incomplete.update(observation['unavailableOwners'])
            continue
        if kind != 'effect':
            raise ValueError(f'unknown observation type {kind}')
        key = (branch, observation['owner'], observation['operation'], observation['sequence'])
        if key in seen:
            if seen[key] != observation:
                raise ValueError(f'conflicting receipt {key}')
            continue
        seen[key] = observation
        event_kind = observation['kind']
        events[event_kind] += 1
        town = observation['town']
        changes = collections.Counter()
        delta_by_item = collections.Counter()
        for posting in observation['postings']:
            holding, amount = posting['holding'], posting['delta']
            if not isinstance(amount, int) or amount == 0:
                raise ValueError(f'invalid quantity on {key}')
            loc = location(town, holding)
            owners[loc] = observation['owner']
            changes[loc] += amount
            delta_by_item[holding['economicOwner'], holding['item']] += amount
        for loc, quantity in changes.items():
            counts[loc]['received' if quantity > 0 else 'sent'] += abs(quantity)
            if event_kind in ('ResourceExtractionAccrued', 'StationStockCold') and quantity > 0:
                counts[loc]['produced'] += quantity
            elif event_kind in ('StationStockCold', 'Consume') and quantity < 0:
                counts[loc]['consumed'] -= quantity
            elif quantity > 0:
                counts[loc]['transferred_in'] += quantity
            else:
                counts[loc]['transferred_out'] -= quantity
        if event_kind == 'Transfer' and not any(delta_by_item.values()):
            # Negative postings from a local input/fuel port are an actual
            # collection. Keep the amount and source separate from a new output.
            for loc, quantity in changes.items():
                if quantity < 0 and ('section=ContainerSectionId[value=input]' in loc[3]
                                     or 'section=ContainerSectionId[value=fuel]' in loc[3]):
                    transfer_material[town, loc[4]] += -quantity
        elif event_kind not in ('ResourceExtractionAccrued', 'StationStockCold', 'Consume'):
            for (economic_owner, item), amount in delta_by_item.items():
                if amount:
                    unknown_deltas[town, economic_owner, item, event_kind] += amount
    for row in holdings:
        quantity = row['quantity']
        if not isinstance(quantity, int) or quantity < 0:
            raise ValueError('invalid boundary holding')
        loc = location(row['town'], row['holding'])
        owner = row.get('stockOwner')
        if owner is not None:
            owners[loc] = owner
        counts[loc][row['boundary']] += quantity
    result = []
    for loc, values in sorted(counts.items()):
        owner = owners.get(loc)
        known = owner in checked and owner not in incomplete
        residual = values['opening'] + values['received'] - values['sent'] - values['independentClosing'] if known else None
        result.append(dict(town=loc[0], economic_owner=loc[1], account=loc[2], custody=loc[3], item=loc[4],
                           opening=values['opening'], incoming=values['received'], outgoing=values['sent'],
                           produced=values['produced'], consumed=values['consumed'],
                           transferred_in=values['transferred_in'], transferred_out=values['transferred_out'],
                           replay_closing=values['closing'], independent_closing=values['independentClosing'] if known else None,
                           residual=residual, coverage='CHECKED' if known else 'UNKNOWN'))
    return dict(branch=branch, receipt_count=len(seen), receipt_kinds=dict(events),
                unavailable_owners=sorted(incomplete), independently_checked_owners=sorted(checked - incomplete),
                balances=result,
                unknown_effect_deltas=[dict(town=k[0], economic_owner=k[1], item=k[2], effect=k[3], delta=v) for k, v in sorted(unknown_deltas.items()) if v],
                port_collection=[dict(town=k[0], item=k[1], quantity=v) for k, v in sorted(transfer_material.items())])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('replay_dir', type=Path)
    parser.add_argument('--branch', required=True)
    parser.add_argument('--out', type=Path, required=True)
    args = parser.parse_args()
    result = build_flow_ledger(read_jsonl(args.replay_dir / 'holdings.jsonl'), read_jsonl(args.replay_dir / 'observations.jsonl'), args.branch)
    with args.out.open('x') as output:
        json.dump(result, output, indent=2)


if __name__ == '__main__':
    main()
