"""Reconcile owner snapshots and completed material flows for one exact branch."""
import argparse
from collections import Counter, defaultdict
import csv
import json
from pathlib import Path
import sys


def records(path):
    with path.open() as source:
        for line in source:
            yield json.loads(line)


def read_final(folder, owner):
    revisions = {}
    for kind in ('snapshots', 'events'):
        path = folder / f'{owner}-{kind}.tsv'
        with path.open() as source:
            for line in source:
                pid, rev, *_ = line.split('\t', 3)
                rev = int(rev)
                if kind == 'events':
                    assert revisions.get(pid, 0) + 1 == rev, (pid, rev)
                revisions[pid] = rev
    for row in records(folder / f'{owner}-final.jsonl'):
        assert revisions.pop(row['pid']) == row['seq']
        yield row
    assert not revisions


def retired(state):
    for name in ('groundLoss', 'groundPickup'):
        marker = state.get(name, {})
        for branch in ('pending', 'lastClosed'):
            observed = (marker.get(branch) or {}).get('observed') or {}
            if observed.get('outcome') == 'APPLIED' and (name == 'groundLoss'
                    or observed.get('request', {}).get('disposition') == 'CREATIVE_DISCARD'):
                return True
    return False


def inventory(folder):
    stock = defaultdict(Counter)
    items = {}
    for row in read_final(folder, 'fungible-stock'):
        value = row['value']
        home = value['owner']['subject']['value']
        for account in value['resources']['accounts'].values():
            for lot, count in account['lotQuantities'].items():
                declaration = value['resources']['lots'][lot]
                material_home = declaration['economicOwnerId']['value']
                # Include each physical lot/account once, with its current economic owner.
                stock[material_home][declaration['itemKind']] += count
        stock[home]
    for row in read_final(folder, 'exact-equipment'):
        state = row['value']['equipment']
        item = state['lastItem']
        if not item['itemKind'].endswith('_hoe'):
            continue
        home = item['economicOwnerId']['value']
        condition = item['condition']
        # In r43 the three hoe definitions reserve one durability point and
        # harvesting consumes one. Keep the calculation per exact item.
        wear = max(0, condition['maximumDamage'] - condition['damage'] - 1)
        if retired(state):
            wear = 0
        items[row['pid']] = (home, item['id']['value'], item['itemKind'], wear, row['seq'])
    return stock, items


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('initial', type=Path)
    parser.add_argument('final', type=Path)
    parser.add_argument('flows', type=Path)
    parser.add_argument('sales', type=Path)
    parser.add_argument('start', type=int)
    parser.add_argument('end', type=int)
    parser.add_argument('--wear-output', type=Path)
    parser.add_argument('--intermediate', type=Path, nargs='*', default=[])
    args = parser.parse_args()
    initial, tools0 = inventory(args.initial)
    final, tools1 = inventory(args.final)
    flow = defaultdict(Counter)
    for row in json.loads(args.flows.read_text()):
        if args.start <= row['tick'] < args.end:
            flow[row['town']][row['item'], row['category']] += row['quantity']
    sales = [row for row in json.loads(args.sales.read_text()) if args.start <= row['tick'] < args.end]
    output = csv.writer(sys.stdout, lineterminator='\n')
    output.writerow(('town', 'item', 'initial', 'extraction', 'output', 'productionInput', 'fuel', 'consumption',
                     'final', 'unreconciled', 'paidSales'))
    for town in sorted(initial.keys() | final.keys()):
        before, after = initial[town], final[town]
        for material in sorted(before.keys() | after.keys() | {kind for kind, _ in flow[town]}):
            # Equipment manufacture is a separate exact owner, not a fungible stock.
            if material.endswith(('_hoe', '_pickaxe', '_shovel', '_axe', '_sword')) or material == 'minecraft:crossbow':
                continue
            f = flow[town]; a, b = before[material], after[material]
            extraction, produced, used, fuel = (f[material, category] for category in
                                                 ('EXTRACTION', 'PRODUCTION_OUTPUT', 'PRODUCTION_INPUT', 'FUEL'))
            consumed = sum(f[material, category] for category in ('MEAL','MEDICINE','AMMUNITION','CONSUMPTION'))
            payment = sum(row['quantity'] for row in sales if row['item']==material and town in (row['seller'],row['buyer']))
            output.writerow((town, material, a, extraction, produced, used, fuel, consumed, b,
                             b - a - extraction - produced + used + fuel + consumed, payment))
    print('exact hoe owners', len(tools0), len(tools1), 'paid sales', len(sales), file=sys.stderr)
    print('physical wear above reserve', sum(v[3] for v in tools0.values()), sum(v[3] for v in tools1.values()), file=sys.stderr)
    if args.wear_output:
        equipment_balance([*args.intermediate, args.final], tools0, tools1, args.wear_output)


def equipment_balance(folders, before, after, output):
    observed = defaultdict(Counter)
    missing = Counter()
    previous = {pid: item[4] for pid, item in before.items()}
    for row in (entry for folder in folders for entry in records(folder / 'exact-equipment-decoded.jsonl')):
        pid = row['pid']
        if pid not in after or row['seq'] <= previous.get(pid, 0):
            continue
        seq = row['seq']
        if row['mode'] == 'snapshots':
            missing[pid] += seq - previous.get(pid, 0)
            previous[pid] = seq
            continue
        if seq != previous.get(pid, 0) + 1:
            missing[pid] += seq - previous.get(pid, 0) - 1
        previous[pid] = seq
        value = row['value']; change = value.get('change', {})
        kind = change.get('operation', {}).get('kind')
        if value['_type'] == 'Initialized':
            observed[pid]['new'] += usable(value['initial']['lastItem'])
        elif kind == 'EQUIPMENT_WORK_USED':
            used = change['use']
            observed[pid]['use'] += min(usable(used['before']), used['wear'])
        elif kind == 'EQUIPMENT_MAINTENANCE_APPLIED':
            request = change['request']
            observed[pid]['repair'] += usable(request['after']) - usable(request['completed']['inputCustody']['target'])
    totals = defaultdict(Counter)
    for pid in before.keys() | after.keys():
        old, new = before.get(pid), after.get(pid)
        owner = (new or old)[0]
        totals[owner]['start'] += old[3] if old else 0
        totals[owner]['end'] += new[3] if new else 0
        totals[owner]['newOwners'] += int(old is None)
        totals[owner]['lostOwners'] += int(new is None)
        totals[owner]['missingRevisions'] += missing[pid]
        if old and new and old[0] != new[0]:
            totals[owner]['ownerChanges'] += 1
        totals[owner].update(observed[pid])
    cols = ('town','start','end','newOwners','lostOwners','ownerChanges','new','use','repair','missingRevisions','unreconciled')
    totals['all'] = sum(totals.values(), Counter())
    with output.open('w') as target:
        writer = csv.writer(target, lineterminator='\n'); writer.writerow(cols)
        for owner, data in sorted(totals.items()):
            residual = data['end'] - data['start'] - data['new'] + data['use'] - data['repair']
            writer.writerow([owner, *[data[key] for key in cols[1:-1]], residual])


def usable(item):
    condition = item['condition']
    return max(0, condition['maximumDamage'] - condition['damage'] - 1)


if __name__ == '__main__':
    main()
