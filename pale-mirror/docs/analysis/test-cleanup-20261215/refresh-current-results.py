"""Join retained per-invocation evidence to stable baseline and current AST IDs.

No source decision is inferred from an execution result. Run after the AST export
and during/after the bounded main invocation; NOT_RUN includes removed sources.
"""
import argparse
import collections
import csv
import json
import re
from pathlib import Path


def write(path, fields, rows):
    with path.open('w') as stream:
        writer = csv.DictWriter(stream, fields, delimiter='\t', lineterminator='\n')
        writer.writeheader()
        writer.writerows({field: '-' if field == fields[-1] and row[field] == '' else row[field] for field in fields} for row in rows)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('implementation', type=Path)
    parser.add_argument('--ast', default='methods.tsv')
    parser.add_argument('--events', default='current-main-events.jsonl')
    parser.add_argument('--label', default='')
    parser.add_argument('--complete', action='store_true')
    parser.add_argument('--source-ref', default='unspecified')
    args = parser.parse_args()
    root = args.implementation.resolve()
    out = Path(__file__).parent
    proof = root / 'build/test-cleanup-20261215'
    prefix = args.label + '-' if args.label else ''
    results = collections.defaultdict(list)
    starts = set()
    for line in (proof / args.events).read_text().splitlines():
        event = json.loads(line)
        key = (event['module'], event['className'].split('$')[0], re.split(r'\(', event['name'])[0])
        if event['event'] == 'START':
            starts.add(key)
        else:
            results[key].append(event)
    current = []
    annotations = {'Test', 'ParameterizedTest', 'RepeatedTest', 'TestTemplate', 'TestFactory', 'GameTest', 'GameTestGenerator'}
    for line in (proof / 'current-ast' / args.ast).read_text().splitlines():
        values = line.split('\t')
        if len(values) != 8 or values[3] not in annotations:
            continue
        path = Path(values[0]).relative_to(root)
        module = path.parts[0]
        class_name = str(path).split('/java/')[-1][:-5].replace('/', '.')
        current.append({'path': str(path), 'method': values[4], 'line': values[1], 'annotation': values[3], 'key': (module, class_name, values[4])})
    by_source = {(row['path'], row['method']): row for row in current}

    def observed(key):
        executions = results.get(key, [])
        statuses = {'SUCCESS': 'PASS', 'FAILURE': 'FAIL', 'SKIPPED': 'SKIP'}
        states = [statuses[event['result']] for event in executions]
        state = next((value for value in ('FAIL', 'SKIP', 'PASS') if value in states), 'NOT_RUN')
        detail = '; '.join(dict.fromkeys(error for event in executions for error in event.get('errors', []))).replace('\t', ' ').replace('\n', ' ')
        if not executions:
            detail = 'started without terminal evidence' if key in starts else 'no current execution evidence'
        return {'run_status': state, 'executions': len(executions), 'duration_ms': sum(event['end'] - event['start'] for event in executions), 'detail': detail}

    current_rows = [{**{k: v for k, v in row.items() if k != 'key'}, **observed(row['key'])} for row in current]
    fields = ['path', 'method', 'line', 'annotation', 'run_status', 'executions', 'duration_ms', 'detail']
    write(out / (prefix + 'current-method-results.tsv'), fields, current_rows)
    baseline = list(csv.DictReader((out / 'methods.tsv').open(), delimiter='\t'))
    transfers = {r['baseline_id']: r for r in csv.DictReader((out / 'method-transfers.tsv').open(), delimiter='\t')}
    baseline_rows = []
    for row in baseline:
        transfer = transfers.get(row['baseline_id'])
        actual_path = transfer['current_path'] if transfer else row['path']
        actual_method = transfer['current_method'] if transfer else row['method']
        source = by_source.get((actual_path, actual_method))
        path = Path(actual_path)
        baseline_key = (path.parts[0], str(path).split('/java/')[-1][:-5].replace('/', '.'), actual_method)
        result = observed(baseline_key)
        if transfer:
            result['detail'] += '; current execution via explicit ' + transfer['relationship']
        if source is None:
            result['detail'] = (result['detail'] + '; declaration removed/transferred after run source snapshot; see source decision').lstrip('; ')
        baseline_rows.append({**{key: row[key] for key in ['baseline_id', 'path', 'method', 'baseline_result']}, 'source_status': row['status'], 'source_decision': row['decision'], **result})
    write(out / (prefix + 'baseline-current-results.tsv'), ['baseline_id', 'path', 'method', 'baseline_result', 'source_status', 'source_decision', 'run_status', 'executions', 'duration_ms', 'detail'], baseline_rows)
    def status_counts(rows):
        counts = collections.Counter(row['run_status'] for row in rows)
        return {state: counts[state] for state in ('PASS', 'FAIL', 'SKIP', 'TIMEOUT', 'INFRASTRUCTURE_ERROR', 'NOT_RUN')}

    summary = {
        'source_ref': args.source_ref,
        'command_complete': args.complete,
        'run_status_legend': ['PASS', 'FAIL', 'SKIP', 'TIMEOUT', 'INFRASTRUCTURE_ERROR', 'NOT_RUN'],
        'source_decisions': dict(collections.Counter(row['status'] for row in baseline)),
        'baseline_methods': status_counts(baseline_rows),
        'current_methods': status_counts(current_rows),
        'invocations': dict(collections.Counter(event['result'] for events in results.values() for event in events)),
        'historical_failures': status_counts(row for row in baseline_rows if row['baseline_result'] == 'FAIL'),
        'incomplete_started_methods': len(starts - results.keys()),
        'event_source': args.events,
        'ast_source': args.ast,
        'limits': ('Complete retained command.' if args.complete else 'Partial until main command terminates.') + ' No inference of PASS from source review. Specialized methods not launched are NOT_RUN. Infrastructure/timeout disposition requires command/process evidence, never absence alone.',
    }
    (out / (prefix + 'current-run-summary.json')).write_text(json.dumps(summary, indent=2) + '\n')
    print(json.dumps(summary, indent=2))


if __name__ == '__main__':
    main()
