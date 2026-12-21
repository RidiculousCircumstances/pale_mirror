"""Compare a frozen flow export with synchronized resident and town snapshots."""
import argparse
import collections
import csv
import json
from pathlib import Path
import sys

DAY = 24000


def load(path):
    return json.loads(path.read_text())


def snapshots(directory, branch, days, start, process, world):
    result = []
    for day in range(days + 1):
        people = [json.loads(line) for line in (directory / f'{branch}{day}.jsonl').read_text().splitlines()]
        towns = [row for line in (directory / f'{branch}{day}-towns.jsonl').read_text().splitlines()
                 if (row := json.loads(line))['kind'] == 'production_model']
        assert len(people) == len({row['id'] for row in people}) == 330
        assert len(towns) == len({row['id'] for row in towns}) == 12
        assert all(row['processInstance'] == process and row['worldInstance'] == world
                   and not row['equipmentKindsTruncated'] for row in towns)
        boundary = start + day * DAY
        assert all(boundary <= row['worldTick'] <= boundary + 1000 for row in people + towns)
        result.append(({row['id']: row for row in people}, {row['id']: row for row in towns}))
    for (before, _), (after, _) in zip(result, result[1:]):
        assert before.keys() == after.keys()
        assert all(a['owner'] == after[key]['owner']
                   and a['nutritionMetabolismPermille'] == after[key]['nutritionMetabolismPermille']
                   and a['life'] == after[key]['life'] == 'ALIVE' for key, a in before.items()), 'changed roster requires person-time accounting'
    return result


def counts(rows, start, end):
    totals = collections.defaultdict(collections.Counter)
    for tick, town, item, category, quantity in rows:
        if start <= tick < end:
            for home in (town, 'all'):
                daily = totals[(tick - start) // DAY, home]
                daily[item, category] += quantity
                if item.endswith('_hoe') and category == 'PRODUCTION_OUTPUT':
                    daily['hoes'] += quantity
    return totals


def table(output, version, totals, snap, census):
    for day, ((people, towns), (later_people, later_towns)) in enumerate(zip(snap, snap[1:])):
        for home in ['all'] + sorted(towns, key=lambda value: int(value.split(':')[1])):
            group = [key for key, person in people.items() if home in ('all', person['owner'])]
            need = sum(people[key]['nutritionMetabolismPermille'] for key in group) / 500
            daily = totals[day, home]
            baked = daily['minecraft:bread', 'PRODUCTION_OUTPUT']
            assert daily['minecraft:wheat', 'PRODUCTION_INPUT'] == 3 * baked
            stats = [''] * 7
            if census:
                def wear(values):
                    return sum(max(0, unit['remainingWear'] - unit['items'])
                               for key, town in values.items() if home in ('all', key)
                               for kind, unit in town['equipmentWear'].items() if kind.endswith('_hoe'))
                satiety = [later_people[key]['nutritionCurrentSatiety'] for key in group]
                meals = [later_people[key]['mealsConsumed'] - people[key]['mealsConsumed'] for key in group]
                assert min(meals) >= 0
                stats = [wear(towns), wear(later_towns), sum(n == 0 for n in satiety),
                         sum(0 < n <= 1000 for n in satiety), sum(n > 1000 for n in satiety),
                         sum(meals), sum(n > 0 for n in meals)]
            output.writerow([version, day + 1, home, len(group), need,
                             daily['minecraft:wheat', 'EXTRACTION'], baked, daily['minecraft:bread', 'MEAL'],
                             daily['hoes'], *stats])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('directory', type=Path)
    parser.add_argument('--branch', required=True)
    parser.add_argument('--version', required=True)
    parser.add_argument('--process', required=True)
    parser.add_argument('--world', required=True)
    parser.add_argument('--start', type=int, required=True)
    parser.add_argument('--end', type=int, required=True)
    parser.add_argument('--reference-flows', type=Path)
    parser.add_argument('--reference-version', default='B')
    args = parser.parse_args()
    span = args.end - args.start
    assert span > 0 and span % DAY == 0
    snap = snapshots(args.directory, args.branch, span // DAY, args.start, args.process, args.world)
    records = load(args.directory / f'{args.branch}-flows.json')
    assert len(records) == len({row['id'] for row in records})
    assert all(row['world'] == args.world for row in records)
    gaps = load(args.directory / f'{args.branch}-gaps.json')
    assert not any(args.start <= gap['tick'] < args.end for gap in gaps), 'flow totals unavailable for a broken window'
    flows = [(row['tick'], row['town'], row['item'], row['category'], row['quantity']) for row in records]
    output = csv.writer(sys.stdout, lineterminator='\n')
    output.writerow('version day town pop need wheat baked eaten newHoes wearStart wearEnd zero low fed meals eaters'.split())
    if args.reference_flows:
        reference = load(args.reference_flows)
        if reference and isinstance(reference[0], dict):
            assert all(row['world'] == args.world for row in reference)
            assert len(reference) == len({row['id'] for row in reference})
            reference = [(row['tick'], row['town'], row['item'], row['category'], row['quantity']) for row in reference]
        table(output, args.reference_version, counts(reference, args.start, args.end), snap, False)
    table(output, args.version, counts(flows, args.start, args.end), snap, True)


if __name__ == '__main__':
    main()
