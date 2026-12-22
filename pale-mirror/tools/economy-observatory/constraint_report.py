"""Summarize non-overlapping, supported station intervals from a replay.

Times are conservative interiors between observed owner transitions. Multiple
simultaneous restrictions form a single set; time outside those interiors is
unknown. A selected order and a forecast do not themselves prove work began.
"""
import argparse
import collections
import json
from pathlib import Path


def restrictions(facts):
    if facts['operation'] is not None:
        if facts['transformed']:
            return ('OUTPUT_PENDING',)
        return ('OPERATION_BOUND',)
    if facts['order'] is None:
        return ('BUFFER_ONLY',) if facts['restock'] else ('NO_ORDER',)
    if not facts['retained']:
        return ('ORDER_NOT_RETAINED',)
    if facts['ready1000'] is True:
        return ('READY_AWAITING_WORKER',) if facts['worker'] is None else ('READY_WORKER_ASSIGNED',)
    blocked = []
    if facts.get('firstBatchInputsReady') is False:
        blocked.append('INPUT_MISSING')
    if facts.get('firstBatchHeatReady') is False:
        blocked.append('HEAT_MISSING')
    if facts.get('outputSpaceReady') is False:
        blocked.append('OUTPUT_BLOCKED')
    if facts['pending']:
        blocked.append('OWNER_EFFECT_PENDING')
    if facts.get('productionPermissions') == []:
        blocked.append('NO_PRODUCTION_PERMISSION')
    return tuple(sorted(blocked)) if blocked else ('UNRESOLVED',)


def exact_stock_ticks(native_events):
    ticks = {}
    ambiguous = set()
    for event in native_events:
        operation = event.get('inputs', {}).get('stockOperation')
        if event.get('kind') != 'effect' or not event.get('confirmed') or operation is None:
            continue
        tick = int(event['tick'])
        if operation in ticks and ticks[operation] != tick:
            ambiguous.add(operation)
        ticks[operation] = tick
    return {operation: tick for operation, tick in ticks.items() if operation not in ambiguous}


def intervals(rows, start, end, exact_ticks=None):
    result = []
    by_station = collections.defaultdict(list)
    exact_ticks = {} if exact_ticks is None else exact_ticks
    for row in rows:
        operation = row.get('stockOperation')
        if operation in exact_ticks:
            tick = exact_ticks[operation]
            row = dict(row, ticks=dict(lower=tick, upper=tick))
        by_station[row['station']].append(row)
    for station, samples in sorted(by_station.items()):
        counts = collections.Counter()
        covered = 0
        cursor = start
        for before, after in zip(samples, samples[1:]):
            a, b = before['ticks']['upper'], after['ticks']['lower']
            if a < 0 or b < 0:
                continue
            lower, upper = max(start, a, cursor), min(end, b)
            if before['ready1000'] is True and before.get('readyUntilTick') is not None:
                upper = min(upper, before['readyUntilTick'] + 1)
            if upper <= lower:
                continue
            category = restrictions(before)
            counts[category] += upper - lower
            covered += upper - lower
            cursor = upper
        result.append(dict(station=station, town=samples[0]['town'], start=start, end=end,
                           covered=covered, unknown=end-start-covered,
                           restrictions=[dict(reasons=list(key), ticks=value) for key, value in sorted(counts.items())]))
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('station_jsonl', type=Path)
    parser.add_argument('start', type=int)
    parser.add_argument('end', type=int)
    parser.add_argument('--out', type=Path, required=True)
    parser.add_argument('--native', type=Path, help='optional exact native stock effect receipts')
    args = parser.parse_args()
    exact = {}
    if args.native:
        with args.native.open() as native:
            exact = exact_stock_ticks(map(json.loads, native))
    with args.station_jsonl.open() as source, args.out.open('x') as output:
        json.dump(intervals(map(json.loads, source), args.start, args.end, exact), output, indent=2)


if __name__ == '__main__':
    main()
