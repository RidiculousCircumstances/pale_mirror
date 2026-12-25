"""Index simultaneous uses of the same checked material release and station.

The witness states a feasible planned allocation, not the alternatives rejected
by the search. Shared or fully assigned supplies indicate the budget to review.
Individual worker calendars and actual delivery are separate evidence.
"""
import argparse
import collections
import json
from pathlib import Path

from chain_view import ChainView


def shared_requirements(programme):
    view = ChainView(programme)
    groups = {}
    source_keys = {}
    for i, source in enumerate(view.supplies):
        event = source['event']
        key = ('event', event) if event is not None else ('supply', i)
        source_keys[i] = key
        group = groups.setdefault(key, dict(source=key, item=source['item'], scope=source['scope'],
                                            availableAt=source['availableAt'], captured=0, allocations=[]))
        group['captured'] += source['capturedQuantity']
    for transfer in view.transfers:
        source = transfer['source']
        need = view.requirements[transfer['consumer']]
        groups[source_keys[source]]['allocations'].append(dict(requirement=transfer['consumer'],
                    use=need['use'], consumer=need['event'], scope=need['scope'], neededAt=need['neededAt'],
                    quantity=transfer['quantity'], sourceIndex=source))
    shared = []
    for group in groups.values():
        group['assigned'] = sum(x['quantity'] for x in group['allocations'])
        group['remaining'] = group['captured'] - group['assigned']
        recipients = {x['requirement'] for x in group['allocations']}
        if len(recipients) > 1:
            shared.append(group)

    by_station = collections.defaultdict(list)
    for event in view.events.values():
        producer = programme['producers'][event['id']]
        if producer['kind'] == 'STATION' and producer.get('station') is not None:
            by_station[producer['station']].append(event)
    overlaps = []
    for station, events in sorted(by_station.items()):
        active = []
        for event in sorted(events, key=lambda x: (x['startsAt'], x['rank'])):
            active = [previous for previous in active if previous['releasedAt'] > event['startsAt']]
            for previous in active:
                end = min(previous['releasedAt'], event['releasedAt'])
                if end > event['startsAt']:
                    overlaps.append(dict(station=station, events=[previous['id'], event['id']],
                                         start=event['startsAt'], end=end))
            active.append(event)
    return dict(invocation=programme['invocation'], sharedSources=shared, stationOverlaps=overlaps,
                workerOverlap='UNAVAILABLE_IN_MATERIAL_WITNESS')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('programmes', type=Path)
    parser.add_argument('--out', type=Path, required=True)
    args = parser.parse_args()
    with args.programmes.open() as source, args.out.open('x') as output:
        for row in map(json.loads, source):
            result = dict(key=row['key'], status=row['status'])
            if row['status'] == 'CHECKED_WITNESS':
                result.update(shared_requirements(row['programme']))
            output.write(json.dumps(result) + '\n')


if __name__ == '__main__':
    main()
