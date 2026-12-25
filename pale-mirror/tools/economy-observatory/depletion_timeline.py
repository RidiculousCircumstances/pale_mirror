"""Evaluate a selected material programme under current and dated supply evidence.

A failed selected programme is not proof that all alternative schedules fail.
No predicted external receipt increases the current-facts scenario by default.
"""
import argparse
import collections
import json
from pathlib import Path
from chain_view import ChainView


def first_gap(programme, checked_receipts=None, speculative=False):
    view = ChainView(programme)
    checked_receipts = {} if checked_receipts is None else checked_receipts
    viable = {}
    gaps = []
    arrival_uncertainty = set()
    ready = {}
    for index, source in enumerate(view.supplies):
        if source['origin'] in ('ARRIVAL', 'PURCHASE'):
            receipt = checked_receipts.get(index)
            if receipt is not None:
                ready[index] = (receipt['readyAt'], receipt.get('beforeSameTickUse', False))
            elif speculative:
                ready[index] = (source['availableAt'], False)
                arrival_uncertainty.add(index)
            else:
                ready[index] = None
                arrival_uncertainty.add(index)
        elif source['event'] is None:
            ready[index] = (source['availableAt'], True)

    def missing_material(need_index):
        need = view.requirements[need_index]
        unavailable = []
        for edge_index in view.incoming[need_index]:
            edge = view.transfers[edge_index]
            source_index = edge['source']
            source = view.supplies[source_index]
            if source['event'] is not None:
                available = (source['availableAt'], True) if viable.get(source['event'], False) else None
            else:
                available = ready[source_index]
            if available is None or available[0] > need['neededAt'] or (available[0] == need['neededAt'] and not available[1]):
                unavailable.append(dict(source=source_index, origin=source['origin'], item=need['item'], quantity=edge['quantity'],
                                        known_ready=None if available is None else available[0]))
        if unavailable:
            gaps.append(dict(event=need['event'], requirement=need_index, item=need['item'], needed_at=need['neededAt'],
                             missing=sum(x['quantity'] for x in unavailable), causes=unavailable))
        return bool(unavailable)

    for event in sorted(view.events.values(), key=lambda e: (e['rank'], e['id'])):
        missing = False
        for requirement in view.inputs[event['id']]:
            missing |= missing_material(requirement)
        for index in view.heat_for[event['id']]:
            heat = view.heat[index]
            predecessor = heat['predecessor']
            if predecessor is not None and not viable.get(predecessor, False):
                missing = True
                gaps.append(dict(event=event['id'], item='heat', needed_at=heat['neededAt'], missing=heat['quantity'],
                                 causes=[dict(predecessor=predecessor)]))
        viable[event['id']] = not missing
    for i, need in enumerate(view.requirements):
        if need['use'] == 'CONSUMER':
            missing_material(i)
    gaps.sort(key=lambda gap: (gap['needed_at'], gap['event'] or '', gap['item']))
    return dict(captured_at=programme['capturedAt'], scenario='WITH_SPECULATIVE_ARRIVALS' if speculative else 'CURRENT_AND_CHECKED_RECEIPTS',
                first_gap=gaps[0] if gaps else None, gaps=gaps, uncertain_arrival_indices=sorted(arrival_uncertainty),
                viable_events=[event for event, supported in viable.items() if supported])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('programme_jsonl', type=Path)
    parser.add_argument('--out', type=Path, required=True)
    args = parser.parse_args()
    with args.programme_jsonl.open() as source, args.out.open('x') as output:
        for line in source:
            record = json.loads(line)
            result = dict(key=record['key'], status=record['status'])
            if record['status'] == 'CHECKED_WITNESS':
                p = record['programme']
                result['current'] = first_gap(p)
                result['hypothesis'] = first_gap(p, speculative=True)
            output.write(json.dumps(result) + '\n')


if __name__ == '__main__':
    main()
