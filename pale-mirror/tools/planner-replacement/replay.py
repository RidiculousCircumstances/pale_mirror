#!/usr/bin/env python3
"""Run frozen query packets on their real decoder/binary. No world or database access."""
import argparse
import csv
import hashlib
import json
from pathlib import Path
import subprocess


def sha(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--work', type=Path, required=True)
    parser.add_argument('--cases', type=Path, required=True)
    parser.add_argument('--artifacts', type=Path, required=True)
    parser.add_argument('--java', required=True)
    parser.add_argument('--classpath', required=True)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=True)
    artifacts = json.loads(args.artifacts.read_text())
    rows = []
    for case in json.loads(args.cases.read_text()):
        source = args.work / case['source']
        recorded_sha = sha(source)
        if recorded_sha != case['sha']:
            raise RuntimeError(f"input checksum changed: {source}")
        ident = str(case['id'])
        version, relative = artifacts[ident]
        jar = args.work / relative
        result = {'id': ident, 'input_sha': recorded_sha, 'source': case['source'],
                  'historical_ref': version, 'jar_sha': sha(jar), 'status': '', 'matched': '', 'steps': 0}
        manifest = source.parent / 'manifest.json'
        if manifest.exists() and json.loads(manifest.read_text()).get('complete'):
            run = subprocess.run([args.java, '-Xmx1200m', '-cp', str(jar) + ':' + args.classpath,
                'io.farfrontier.palemirror.internal.frontier.v3.trace.ProductionChoiceReplay', str(source.parent)],
                capture_output=True, text=True, timeout=180)
            (args.output / f'{ident}.stdout').write_text(run.stdout)
            (args.output / f'{ident}.stderr').write_text(run.stderr)
            try:
                report = json.loads(run.stdout)
                result['matched'] = report['matched']
                result['steps'] = len(report['comparisons'])
                result['status'] = 'MATCH' if report['matched'] else 'MISMATCH'
            except (ValueError, KeyError):
                result['status'] = 'REPLAY_ERROR'
        else:
            result['status'] = 'BOUNDARY_ONLY' if manifest.exists() else 'NO_MANIFEST'
        rows.append(result)
        print(ident, result['status'], result['steps'], flush=True)
        with (args.output / 'historical.csv').open('w') as stream:
            writer = csv.DictWriter(stream, fieldnames=result.keys()); writer.writeheader(); writer.writerows(rows)


if __name__ == '__main__':
    main()
