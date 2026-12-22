"""Explain a checked ProductionMaterialWitness without making another economic choice."""
import argparse
import collections
import json
from pathlib import Path


class ChainView:
    def __init__(self, programme):
        self.programme = programme
        self.events = {e['id']: e for e in programme['events']}
        self.supplies = programme['supplies']
        self.requirements = programme['requirements']
        self.transfers = programme['transfers']
        self.heat = programme['heat']
        if len(self.events) != len(programme['events']):
            raise ValueError('duplicate production event')
        self.inputs = collections.defaultdict(list)
        self.incoming = collections.defaultdict(list)
        self.heat_for = collections.defaultdict(list)
        used, covered = collections.Counter(), collections.Counter()
        captured = collections.Counter()
        for i, need in enumerate(self.requirements):
            if need['event'] is not None:
                if self.events[need['event']]['startsAt'] != need['neededAt']:
                    raise ValueError('requirement lost its start boundary')
                self.inputs[need['event']].append(i)
        for i, edge in enumerate(self.transfers):
            j, k, quantity = edge['source'], edge['consumer'], edge['quantity']
            if not (0 <= j < len(self.supplies) and 0 <= k < len(self.requirements)) or quantity <= 0:
                raise ValueError('invalid material flow endpoint')
            source, need = self.supplies[j], self.requirements[k]
            if source['item'] != need['item'] or source['availableAt'] > need['neededAt']:
                raise ValueError('incompatible material or late transfer')
            if source['scope'] is not None and (source['scope'] != need['scope'] or (source['origin'] == 'LOCAL_FUEL') != (need['use'] == 'FUEL')):
                raise ValueError('material escaped its local port')
            if source['event'] is not None:
                before = self.events[source['event']]
                if source['item'] != before['product'] or source['availableAt'] != before['releasedAt'] or source['capturedQuantity'] > before['output']:
                    raise ValueError('material source disagrees with its production event')
                if need['event'] is not None and before['rank'] >= self.events[need['event']]['rank']:
                    raise ValueError('self-supporting cycle')
            used[j] += quantity
            covered[k] += quantity
            self.incoming[k].append(i)
        for j, source in enumerate(self.supplies):
            if source['event'] is not None:
                captured[source['event']] += source['capturedQuantity']
                if captured[source['event']] > self.events[source['event']]['output']:
                    raise ValueError('production output captured twice')
            if used[j] > source['capturedQuantity']:
                raise ValueError('material assigned twice')
        for k, need in enumerate(self.requirements):
            if covered[k] != need['quantity']:
                raise ValueError('required material is not covered')
        seen_source, seen_consumer = set(), set()
        for i, heat in enumerate(self.heat):
            consumer = self.events[heat['consumer']]
            key = (heat['scope'], heat['predecessor'])
            if key in seen_source or heat['consumer'] in seen_consumer or consumer['heatScope'] != heat['scope'] or consumer['startsAt'] != heat['neededAt']:
                raise ValueError('heat duplicated or attached to another station')
            if heat['neededAt'] < heat['availableAt'] or heat['quantity'] > max(0, heat['sourceHeat'] - (heat['neededAt'] - heat['availableAt'])):
                raise ValueError('heat no longer available at the date')
            if heat['predecessor'] is not None:
                before = self.events[heat['predecessor']]
                if before['heatScope'] != heat['scope'] or before['rank'] >= consumer['rank'] or before['releasedAt'] != heat['availableAt']:
                    raise ValueError('heat lost its dated predecessor')
            seen_source.add(key)
            seen_consumer.add(heat['consumer'])
            self.heat_for[heat['consumer']].append(i)

    def trace(self, item, budget, cursor=None):
        if budget <= 0:
            raise ValueError('positive traversal budget required')
        invocation = self.programme['invocation']
        roots = [i for i, r in enumerate(self.requirements) if r['use'] == 'CONSUMER' and r['item'] == item]
        if cursor is None:
            pending = collections.deque(('need', i) for i in roots)
            seen = set()
            uncertain = set()
        else:
            if cursor['invocation'] != invocation or cursor['roots'] != roots:
                raise ValueError('cursor describes another programme or demand')
            pending = collections.deque(tuple(v) for v in cursor['pending'])
            seen = {tuple(v) for v in cursor['seen']}
            uncertain = set(cursor['uncertain'])
        spent = 0
        while pending and spent < budget:
            kind, ref = pending.popleft()
            key = (kind, ref)
            spent += 1
            if key in seen:
                continue
            seen.add(key)
            if kind == 'need':
                pending.extend(('transfer', i) for i in self.incoming[ref])
            elif kind == 'transfer':
                pending.append(('supply', self.transfers[ref]['source']))
            elif kind == 'supply':
                supply = self.supplies[ref]
                if supply['event'] is not None:
                    pending.append(('event', supply['event']))
                elif ref in self.programme['unboundArrivals']:
                    uncertain.add(f'UNBOUND_ARRIVAL:{ref}')
            elif kind == 'event':
                pending.extend(('need', i) for i in self.inputs[ref])
                pending.extend(('heat', i) for i in self.heat_for[ref])
                if self.programme['producers'][ref]['kind'] == 'UNBOUND':
                    uncertain.add(f'UNBOUND_PRODUCER:{ref}')
            elif kind == 'heat':
                predecessor = self.heat[ref]['predecessor']
                if predecessor is not None:
                    pending.append(('event', predecessor))
            else:
                raise ValueError('invalid traversal cursor')
        saved = dict(invocation=invocation, roots=roots, pending=list(pending), seen=sorted(seen), uncertain=sorted(uncertain))
        return dict(status='NO_ROOT' if not roots else 'PARTIAL_BUDGET' if pending else 'PARTIAL_BINDING' if uncertain else 'CHECKED_PLAN',
                    captured_at=self.programme['capturedAt'], roots=[self.requirements[i] for i in roots],
                    events=[self.events[ref] for kind, ref in sorted(seen) if kind == 'event'],
                    supplies=[dict(index=ref, **self.supplies[ref]) for kind, ref in sorted(seen) if kind == 'supply'],
                    transfers=[self.transfers[ref] for kind, ref in sorted(seen) if kind == 'transfer'],
                    heat=[self.heat[ref] for kind, ref in sorted(seen) if kind == 'heat'],
                    uncertain=sorted(uncertain), spent=spent, cursor=saved if pending else None)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('programme_jsonl', type=Path)
    parser.add_argument('--item', required=True)
    parser.add_argument('--budget', type=int, default=32768)
    parser.add_argument('--out', type=Path, required=True)
    args = parser.parse_args()
    with args.programme_jsonl.open() as source, args.out.open('x') as output:
        for line in source:
            record = json.loads(line)
            if record['status'] == 'CHECKED_WITNESS':
                result = ChainView(record['programme']).trace(args.item, args.budget)
                result['key'] = record['key']
            else:
                result = dict(key=record['key'], status=record['status'])
            output.write(json.dumps(result) + '\n')


if __name__ == '__main__':
    main()
