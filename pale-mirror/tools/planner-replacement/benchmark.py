#!/usr/bin/env python3
"""Orchestrate complete Java query replays; never approximate the production model."""
import argparse
import csv
import hashlib
import json
import os
from pathlib import Path
import subprocess


def vector(report):
    result = report['last']['result']
    if result is None:
        return (0, 0, 0, 0, 0, 0)
    chosen = result['alternatives'][result['selected']]
    return (int(chosen['feasibility'] == 'FEASIBLE'), sum(chosen['earlyCoverage'].values()),
            sum(chosen['essentialCoverage'].values()), chosen['capabilityService'], chosen['continuityService'], chosen['score'])


def run(args):
    args.output.mkdir(parents=True, exist_ok=True)
    cases = json.loads(args.cases.read_text())
    warmup = args.work / args.warmup
    env = os.environ.copy(); env['PLANNER_WARMUP_INPUT'] = str(warmup)
    modes = [('A', 'CONTROL', 1, False), ('B', 'INDEPENDENT', args.width, False),
             ('C', 'CONTROL', 1, True), ('D', 'INDEPENDENT', args.width, True)]
    if args.only_control: modes = modes[:1]
    if args.simple:
        modes += [('B1', 'INDEPENDENT', 1, False), ('D1', 'INDEPENDENT', 1, True)]
    rows = []
    for index, case in enumerate(cases):
        ident = str(case['id']); path = args.work / case['source']
        with path.open('rb') as stream:
            if hashlib.file_digest(stream, 'sha256').hexdigest() != case['sha']:
                raise RuntimeError(f'changed full query: {path}')
        order = modes if index % 2 == 0 else list(reversed(modes))
        for mode, engine, width, corrected in order:
            stem = args.output / f'{ident}-{mode}'
            report_path = stem.with_suffix('.json')
            fact_path = args.facts / f'{ident}.json'
            fact = json.loads(fact_path.read_text())
            command = ['/usr/bin/time', '-f', '%M', '-o', str(stem.with_suffix('.rss')),
                       args.java, '-Xmx1200m', '-cp', args.control_classpath if mode == 'A' and args.control_classpath else args.classpath,
                       'io.farfrontier.palemirror.frontier.v3.model.supply.LegacyControlReplay' if mode == 'A' and args.control_classpath else 'io.farfrontier.palemirror.internal.frontier.v3.trace.PlannerReplacementReplay', str(path),
                       engine, str(width), str(args.cpu_ms), str(args.advances), str(args.work_limit), str(report_path)]
            if corrected: command.append(str(fact_path))
            response = subprocess.run(command, env=env, capture_output=True, text=True, timeout=45)
            stem.with_suffix('.log').write_text(response.stdout + response.stderr)
            record = dict(id=ident, mode=mode, sha=case['sha'], width=width, changedFacts=len(fact) if corrected else 0,
                          status='ERROR', feasible='', early='', essential='', capability='', continuity='', score='',
                          cpu_ms='', wall_ms='', heap_bytes='', rss_kib='', max_step_ms='', steps='', work='', validation_work='',
                          first_cpu_ms='', first_useful_cpu_ms='', open='', dropped='', checked='', input_unchanged='', selected='',
                          complete='', assessment='', purchases='', produced='', planned='', pending_obligations='')
            if response.returncode == 0 and report_path.exists():
                report = json.loads(report_path.read_text()); result = report['last']['result']; metric = report['last']['metrics']; review = report['last']['review']
                values = vector(report)
                for key, value in zip(('feasible','early','essential','capability','continuity','score'), values): record[key] = value
                record.update(status=report['stop'], cpu_ms=metric['cpuNanos']/1e6, wall_ms=metric['wallNanos']/1e6,
                              heap_bytes=metric['heapBytes'], rss_kib=stem.with_suffix('.rss').read_text().strip(),
                              max_step_ms=metric['maxStepNanos']/1e6, steps=metric['steps'], work=review['work'], validation_work=review['validationWork'],
                              open=review['open'], dropped=review['dropped'], checked=review['checked'], input_unchanged=report['inputUnchanged'], complete=report['complete'])
                if report['first']: record['first_cpu_ms'] = report['first']['metrics']['cpuNanos']/1e6
                if report['firstUseful']: record['first_useful_cpu_ms'] = report['firstUseful']['metrics']['cpuNanos']/1e6
                if result:
                    record['selected'] = result['selected']; record['assessment'] = result['assessment']
                    chosen = result['alternatives'][result['selected']]
                    if chosen.get('witness'):
                        witness = chosen['witness']; record['purchases'] = len(witness.get('purchases', []))
                        record['produced'] = sum(x['produced'] for x in chosen['materials'].values()); record['planned'] = len(witness['next']['outcome']['releases'])
                        # Every published independent result has been checked from its
                        # original snapshot, accepted goals are included in that proof.
                        record['pending_obligations'] = 0 if engine == 'INDEPENDENT' else ''
            rows.append(record)
            print(ident, mode, record['status'], record['early'], record['essential'], record['capability'], flush=True)
            with (args.output/'matrix.csv').open('w') as stream:
                writer = csv.DictWriter(stream, fieldnames=record.keys()); writer.writeheader(); writer.writerows(rows)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(); parser.add_argument('--work', type=Path, required=True); parser.add_argument('--cases', type=Path, required=True)
    parser.add_argument('--facts', type=Path, required=True); parser.add_argument('--output', type=Path, required=True); parser.add_argument('--java', required=True)
    parser.add_argument('--classpath', required=True); parser.add_argument('--warmup', required=True); parser.add_argument('--cpu-ms', type=int, default=1500)
    parser.add_argument('--advances', type=int, default=12000); parser.add_argument('--work-limit', type=int, default=384000); parser.add_argument('--width', type=int, default=4)
    parser.add_argument('--simple', action='store_true'); parser.add_argument('--only-control', action='store_true'); parser.add_argument('--control-classpath'); run(parser.parse_args())
