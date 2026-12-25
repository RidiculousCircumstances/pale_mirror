#!/usr/bin/env python3
"""Select one finite connected proposal from native generator reports.

The output is placement input, never proof of building fit, resources or roads.
Native genesis still admits every actual plot and local ingress.
Distance links request survey coverage, never executable walking routes.
"""
import argparse
import hashlib
import json
import math
from pathlib import Path

NAMES = ['Northwatch', 'Stonefield', 'Dawnbridge', 'Redwillow', 'Ashcross',
         'Hearthvale', 'Clearwater', 'Ironmeadow', 'Southgate', 'Mossbrook',
         'Westhaven', 'Sunreach']


def distance(a, b):
    return (a['center']['x'] - b['center']['x']) ** 2 + (a['center']['z'] - b['center']['z']) ** 2


def tree(sites, maximum):
    reached = {0}
    links = []
    while len(reached) < len(sites):
        choices = [(distance(sites[a], sites[b]), a, b) for a in sorted(reached)
                   for b in range(len(sites)) if b not in reached]
        length, a, b = min(choices)
        if length > maximum ** 2:
            return None
        links.append((a, b))
        reached.add(b)
    return links


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--reports', nargs='+', type=Path, required=True)
    parser.add_argument('--settlements', type=int, default=12, choices=range(2, 13))
    parser.add_argument('--spacing', type=int, default=512)
    parser.add_argument('--maximum-connection', type=int, default=3072)
    parser.add_argument('--maximum-chunks', type=int, default=16384)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    if not 384 <= args.spacing <= args.maximum_connection <= 8192:
        parser.error('invalid separation/connection bounds')
    if not 1 <= len(args.reports) <= 32 or not 7500 <= args.maximum_chunks <= 16384:
        parser.error('invalid report/preparation budget')
    candidates, inputs, context = {}, [], None
    for path in args.reports:
        raw = path.read_bytes()
        if len(raw) > 1048576:
            raise ValueError('terrain report exceeds1MiB')
        report = json.loads(raw)
        identity = (report['seed'], report['generationSha256'], report['dimension'])
        if context is None:
            context = identity
        if (context != identity or report['format'] != 'pm-natural-terrain-search-v1'
                or report['placementAuthority'] is not False
                or report['samplingMethod'] != 'NATIVE_OCEAN_FLOOR_WG'
                or report['nativeColumnParityChecks'] < 3):
            raise ValueError('mixed or unverified generator context')
        inputs.append({'path': str(path.resolve()), 'sha256': hashlib.sha256(raw).hexdigest(),
                       'completion': report['result']['completion']})
        for candidate in report['result']['candidates']:
            point = candidate['center']
            candidates[(point['x'], point['z'])] = candidate
    ordered = sorted(candidates.values(), key=lambda c: (
        -c['largestGentleComponent'] / c['sampledCells'], -c['agriculturalPercent'],
        c['maximumY'] - c['minimumY'], c['nearestWaterSampleDistance'],
        c['center']['x'], c['center']['z']))
    # Try every retained centre as a deterministic network root. Grow only within
    # the declared connection distance; do not accept twelve disconnected pads.
    proposals = []
    for root in ordered:
        selected = [root]
        while len(selected) < args.settlements:
            eligible = [c for c in ordered if all(distance(c, s) >= args.spacing ** 2 for s in selected)
                        and min(distance(c, s) for s in selected) <= args.maximum_connection ** 2]
            if not eligible:
                break
            selected.append(min(eligible, key=lambda c: (
                min(distance(c, s) for s in selected), ordered.index(c))))
        if len(selected) == args.settlements:
            links = tree(selected, args.maximum_connection)
            proposals.append((sum(math.sqrt(distance(selected[a], selected[b])) for a, b in links), selected, links))
    if not proposals:
        raise ValueError(f'no connected{args.settlements}-site proposal from{len(ordered)} retained candidates; widen search')
    _, selected, links = min(proposals, key=lambda p: (p[0], [ordered.index(c) for c in p[1]]))
    points = [c['center'] for c in selected] + [{'x': 512, 'z': 512}, {'x': 1536, 'z': 512}]
    min_x = math.floor((min(p['x'] for p in points) - 512) / 16) * 16
    min_z = math.floor((min(p['z'] for p in points) - 512) / 16) * 16
    max_x = math.ceil((max(p['x'] for p in points) + 512) / 16) * 16
    max_z = math.ceil((max(p['z'] for p in points) + 512) / 16) * 16
    lines = ['# Generator-selected proposal; native plot admission and per-journey route checks remain mandatory.',
             'format=1', f'seed={context[0]}', f'bounds={min_x},{min_z},{max_x-min_x},{max_z-min_z}',
             f'settlements={len(selected)}']
    for index, site in enumerate(selected, 1):
        point = site['center']
        lines += [f'settlement.{index}.name={NAMES[index-1]}',
                  f'settlement.{index}.position={point["x"]},{point["z"]}',
                  f'settlement.{index}.style=pale_mirror:medieval_spruce_furnished']
    lines += ['connections=' + ','.join(f'{min(a,b)+1}-{max(a,b)+1}' for a,b in sorted(links)),
              'hive.1=512,512', 'hive.2=1536,512', 'survey.radius=192', 'survey.hiveRadius=48',
              'survey.corridorHalfWidth=32', f'survey.maximumChunks={args.maximum_chunks}',
              'survey.depth=8', 'survey.landParcelChunks=4', 'streetExtent=112']
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text('\n'.join(lines) + '\n')
    evidence = {'format': 'pm-natural-world-selection-v1', 'seed': context[0],
                'generationSha256': context[1], 'inputs': inputs, 'sites': selected,
                'connections': links, 'spacing': args.spacing, 'maximumConnection': args.maximum_connection,
                'evidence': 'GENERATOR_PROPOSAL_REQUIRES_NATIVE_ADMISSION',
                'descriptionSha256': hashlib.sha256(args.output.read_bytes()).hexdigest()}
    args.output.with_suffix('.selection.json').write_text(json.dumps(evidence, indent=2) + '\n')
    print(json.dumps({'sites': len(selected), 'description': str(args.output), 'seed': context[0]}))


if __name__ == '__main__':
    main()
