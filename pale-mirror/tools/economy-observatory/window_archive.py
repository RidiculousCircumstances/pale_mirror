"""Durable bounded export of an explicitly selected observational window.

The dashboard is a rotating read model. Export only its existing committed
records, keeping owner receipt IDs and distinguishing coverage from quantities.
No connection to the simulated owners or PostgreSQL is needed.
"""
from __future__ import annotations

import argparse
from collections import Counter
from contextlib import closing
import json
from pathlib import Path
import sqlite3
import time

DAY = 24_000
CADENCE = 100
MAX_WINDOW = 30 * DAY
MAX_ARCHIVE_PAGES = 1_048_576  # 4 GiB with the standard 4096-byte page size
TABLES = ('samples', 'events', 'flows', 'sales', 'gaps', 'forecasts', 'transports')
SCHEMA = '''
CREATE TABLE IF NOT EXISTS binding(world TEXT, session TEXT, start INTEGER, end INTEGER);
CREATE TABLE IF NOT EXISTS cursors(name TEXT PRIMARY KEY, source_row INTEGER);
CREATE TABLE IF NOT EXISTS head(tick INTEGER, revision INTEGER, status TEXT);
CREATE TABLE IF NOT EXISTS samples(revision INTEGER PRIMARY KEY, tick INTEGER, body TEXT);
CREATE INDEX IF NOT EXISTS sample_time ON samples(tick);
CREATE TABLE IF NOT EXISTS events(id TEXT PRIMARY KEY, tick INTEGER, kind TEXT);
CREATE TABLE IF NOT EXISTS flows(id TEXT PRIMARY KEY, tick INTEGER, town TEXT, item TEXT, category TEXT, quantity INTEGER);
CREATE TABLE IF NOT EXISTS sales(id TEXT PRIMARY KEY, tick INTEGER, seller TEXT, buyer TEXT, item TEXT, quantity INTEGER, goods_raw INTEGER, delivery_raw INTEGER);
CREATE TABLE IF NOT EXISTS forecasts(id TEXT PRIMARY KEY, tick INTEGER, town TEXT, body TEXT);
CREATE TABLE IF NOT EXISTS transports(id TEXT PRIMARY KEY, tick INTEGER, town TEXT, mission TEXT, body TEXT);
CREATE TABLE IF NOT EXISTS gaps(id TEXT, tick INTEGER, reason TEXT, body TEXT, PRIMARY KEY(id,tick));
CREATE TABLE IF NOT EXISTS export_checks(tick INTEGER, reason TEXT, PRIMARY KEY(tick,reason));
CREATE INDEX IF NOT EXISTS flow_time ON flows(tick);
CREATE INDEX IF NOT EXISTS sale_time ON sales(tick);
'''
COLUMNS = {
    'samples': ('revision', 'tick', 'body'),
    'events': ('id', 'tick', 'kind'),
    'flows': ('id', 'tick', 'town', 'item', 'category', 'quantity'),
    'sales': ('id', 'tick', 'seller', 'buyer', 'item', 'quantity', 'goods_raw', 'delivery_raw'),
    'gaps': ('id', 'tick', 'reason', 'body'),
    'forecasts': ('id', 'tick', 'town', 'body'),
    'transports': ('id', 'tick', 'town', 'mission', 'body'),
}


def connect_readonly(path):
    return sqlite3.connect(Path(path).resolve().as_uri() + '?mode=ro', uri=True, timeout=2)


def compact_sample(body):
    sample = json.loads(body)
    # Keep the fields needed for balance, forecasts, owner coverage, and
    # actual transport/job classification. Map paths are independently
    # available for bounded scene investigations.
    phases = Counter((j.get('town'), j.get('kind'), j.get('phase')) for j in sample.get('jobs', []))
    data = {key: sample[key] for key in
            ('tick', 'revision', 'status', 'sampleCadence', 'settlements', 'stocks', 'publications', 'missions', 'contracts', 'orders')
            if key in sample}
    data['jobPhases'] = [dict(town=k[0], kind=k[1], phase=k[2], count=n) for k, n in phases.items()]
    return json.dumps(data, separators=(',', ':'), sort_keys=True)


def sample_cadence(archive):
    """The old observer starts its wait after finishing a multi-town cut."""
    first = archive.execute('SELECT body FROM samples ORDER BY tick LIMIT 1').fetchone()
    if not first:
        return CADENCE
    sample = json.loads(first[0])
    return sample.get('sampleCadence', CADENCE + max(0, len(sample.get('settlements', []))-1))


def record_issue(archive, tick, reason):
    archive.execute('INSERT OR IGNORE INTO export_checks VALUES (?,?)', (tick, reason))


def capture(database, output, world, start, end):
    if end <= start or end - start > MAX_WINDOW:
        raise ValueError('expected a positive window of at most 30 days')
    if Path(database).resolve() == Path(output).resolve():
        raise ValueError('export destination must be separate from the rotating panel')
    with closing(connect_readonly(database)) as source, closing(sqlite3.connect(output)) as archive:
        source.execute('BEGIN')
        head = source.execute('SELECT session,last_tick,revision,status FROM worlds WHERE world=?', (world,)).fetchone()
        if head is None:
            raise ValueError('unknown observation world')
        session, tick, revision, status = head
        archive.executescript(SCHEMA)
        archive.execute(f'PRAGMA max_page_count={MAX_ARCHIVE_PAGES}')
        with archive:
            binding = archive.execute('SELECT * FROM binding').fetchone()
            if binding is None:
                archive.execute('INSERT INTO binding VALUES (?,?,?,?)', (world, session, start, end))
            elif binding != (world, session, start, end):
                # A restore/restart changes observation lineage. Never merge
                # two branches whose operation IDs may legitimately recur.
                raise ValueError('archive binding differs from the current world/session/window')
            previous = archive.execute('SELECT tick,revision FROM head').fetchone()
            if previous and (tick < previous[0] or revision < previous[1]):
                raise ValueError('observation watermark rewound')
            counts = {}
            existing_tables = {row[0] for row in source.execute("SELECT name FROM sqlite_master WHERE type='table'")}
            for table in TABLES:
                if table not in existing_tables:
                    if table in ('forecasts', 'transports'):  # old control has no event schema
                        continue
                    raise ValueError('missing observation table: ' + table)
                columns = COLUMNS[table]
                last = archive.execute('SELECT source_row FROM cursors WHERE name=?', (table,)).fetchone()
                cursor = last[0] if last else 0
                current = source.execute(f'SELECT COALESCE(max(rowid),0) FROM {table}').fetchone()[0]
                if current < cursor:
                    record_issue(archive, tick, 'source_rowid_rewind:' + table)
                    cursor = 0
                # Gap publications may be updated in-place (retention limit).
                # Read their retained history on every export, using id+tick.
                lower = start if table in ('samples', 'forecasts') else start + 1
                query = f'SELECT rowid,{",".join(columns)} FROM {table} WHERE world=? AND tick BETWEEN ? AND ?'
                args = (world, lower, end)
                if table != 'gaps':
                    query += ' AND rowid>?'
                    args += (cursor,)
                query += ' ORDER BY rowid'
                count = 0
                for row in source.execute(query, args):
                    values = list(row[1:])
                    if table == 'samples':
                        values[2] = compact_sample(values[2])
                    placeholders = ','.join('?' for _ in values)
                    count += archive.execute(f'INSERT OR IGNORE INTO {table} VALUES ({placeholders})', values).rowcount
                    # An extant key with different data is a contradiction.
                    primary = columns[0]
                    condition = primary + '=?' + (' AND tick=?' if table == 'gaps' else '')
                    key = (values[0], values[1]) if table == 'gaps' else (values[0],)
                    retained = archive.execute(f'SELECT {",".join(columns)} FROM {table} WHERE {condition}', key).fetchone()
                    if retained != tuple(values):
                        raise ValueError('conflicting observation key in ' + table)
                archive.execute('INSERT INTO cursors VALUES (?,?) ON CONFLICT(name) DO UPDATE SET source_row=excluded.source_row',
                                (table, current))
                counts[table] = count
            # The panel keeps ledger identifiers for 30 days even if the
            # detailed flow/sale cap is hit. Compare these IDs with exported
            # receipts rather than estimating missing quantities.
            for kind, table in (('flow', 'flows'), ('sale', 'sales'), ('forecast', 'forecasts'), ('transport', 'transports')):
                missing = archive.execute(f'SELECT count(*) FROM events e LEFT JOIN {table} r ON e.id=r.id '
                                          'WHERE e.kind=? AND r.id IS NULL', (kind,)).fetchone()[0]
                if missing:
                    record_issue(archive, tick, f'missing_{kind}_details')
            archive.execute('DELETE FROM head')
            archive.execute('INSERT INTO head VALUES (?,?,?)', (tick, revision, status))
        return dict(world=world, session=session, start=start, end=end, headTick=tick, inserted=counts)


def daily_report(path):
    with closing(connect_readonly(path)) as archive:
        world, session, start, end = archive.execute('SELECT * FROM binding').fetchone()
        head_tick = archive.execute('SELECT tick FROM head').fetchone()[0]
        cadence = sample_cadence(archive)
        issues = archive.execute('SELECT tick,reason FROM export_checks ORDER BY tick').fetchall()
        # Exposed gap reasons are never treated as zero production. Detail-row
        # retention by itself may be harmless if all event IDs were preserved.
        gaps = archive.execute('SELECT tick,reason,id FROM gaps ORDER BY tick').fetchall()
        days = []
        for lo in range(start, end, DAY):
            hi = min(lo + DAY, end)
            samples = list(archive.execute('SELECT tick,body FROM samples WHERE tick>? AND tick<=? ORDER BY tick', (lo, hi)))
            times = [t for t, _ in samples]
            interval = [lo, *times, max(lo, min(hi, head_tick))]
            max_gap = max((b-a for a, b in zip(interval, interval[1:])), default=0)
            day_gaps = [g for g in gaps if lo < g[0] <= hi and g[1] != 'detail_row_retention_limit']
            missing = {}
            for kind, table in (('flow', 'flows'), ('sale', 'sales'), ('forecast', 'forecasts'), ('transport', 'transports')):
                missing[kind] = archive.execute(f'SELECT count(*) FROM events e LEFT JOIN {table} r ON e.id=r.id '
                                                'WHERE e.kind=? AND e.tick>? AND e.tick<=? AND r.id IS NULL',
                                                (kind, lo, hi)).fetchone()[0]
            complete = (head_tick >= hi and max_gap <= cadence and len(times) == len(set(times))
                        and not day_gaps and not any(missing.values()) and not issues)
            # Persist interval counts and material balance inputs. Opening and
            # closing positions are sampled, so retain their actual ticks.
            totals = archive.execute('SELECT town,item,category,sum(quantity) FROM flows '
                                     'WHERE tick>? AND tick<=? GROUP BY 1,2,3', (lo, hi)).fetchall()
            sales = archive.execute('SELECT seller,buyer,item,sum(quantity),sum(goods_raw),sum(delivery_raw),count(*) '
                                    'FROM sales WHERE tick>? AND tick<=? GROUP BY 1,2,3', (lo, hi)).fetchall()
            predecessor = archive.execute('SELECT tick,body FROM samples WHERE tick<=? ORDER BY tick DESC LIMIT 1', (lo,)).fetchone()
            points = ([predecessor] if predecessor and lo-predecessor[0] <= cadence else []) + samples
            statistics = {}
            for index, (tick, body) in enumerate(points):
                begin = max(lo, tick)
                next_tick = points[index+1][0] if index+1 < len(points) else min(hi, head_tick)
                duration = max(0, min(hi, next_tick, tick+cadence)-begin)
                if not duration:
                    continue
                for town in json.loads(body).get("settlements", []):
                    member = statistics.setdefault(town["id"], dict(observedTicks=0, hungryTicks=0, wantsFoodTicks=0,
                                                                    wantsFoodCoverage=0, zeroSatietyTicks=0, zeroSatietyCoverage=0))
                    member["observedTicks"] += duration
                    member["hungryTicks"] += town.get("hungry",0)*duration
                    meal = town.get("mealProgress") or {}
                    if "wantsFood" in meal:
                        member["wantsFoodTicks"] += meal["wantsFood"]*duration
                        member["wantsFoodCoverage"] += duration
                    if "zeroSatiety" in meal:
                        member["zeroSatietyTicks"] += meal["zeroSatiety"]*duration
                        member["zeroSatietyCoverage"] += duration
            for member in statistics.values():
                member["meanHungry"] = member["hungryTicks"]/member["observedTicks"]
                member["meanWantsFood"] = member["wantsFoodTicks"]/member["wantsFoodCoverage"] if member["wantsFoodCoverage"] else None
                member["meanZeroSatiety"] = member["zeroSatietyTicks"]/member["zeroSatietyCoverage"] if member["zeroSatietyCoverage"] else None
            opening = predecessor if predecessor and lo-predecessor[0] <= cadence else (samples[0] if samples else None)
            days.append(dict(start=lo, end=hi, complete=complete, samples=len(times), maxInterval=max_gap,
                             first=times[0] if times else None, last=times[-1] if times else None,
                             opening=json.loads(opening[1]) if opening else None,
                             openingTick=opening[0] if opening else None,
                             closing=json.loads(samples[-1][1]) if samples else None, flows=totals,
                             sales=sales, statistics=statistics, gaps=day_gaps, missingDetails=missing))
        return dict(world=world, session=session, start=start, end=end, headTick=head_tick,
                    days=days, issues=issues, gaps=gaps, cadence=cadence)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('database', type=Path, help='rotating economy panel for capture, archive for report')
    actions = parser.add_subparsers(dest='command', required=True)
    action = actions.add_parser('capture')
    action.add_argument('--world', required=True)
    action.add_argument('--start', type=int, required=True)
    action.add_argument('--end', type=int, required=True)
    action.add_argument('--output', type=Path, required=True)
    actions.add_parser('report')
    args = parser.parse_args()
    result = (capture(args.database, args.output, args.world, args.start, args.end)
              if args.command == 'capture' else daily_report(args.database))
    print(json.dumps(result, separators=(',', ':'), ensure_ascii=False))


if __name__ == '__main__':
    main()
