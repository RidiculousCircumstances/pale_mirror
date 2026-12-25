"""Capture accepted settlement forecasts and compare their dated horizons with settled flows."""
import argparse
import json
import sqlite3
from pathlib import Path


def capture(db, world):
    head = db.execute('SELECT world,session FROM worlds WHERE world=?', (world,)).fetchone()
    if head is None:
        raise ValueError('unknown world')
    sample = db.execute('SELECT body FROM samples WHERE world=? ORDER BY revision DESC LIMIT 1', (world,)).fetchone()
    snapshot = json.loads(sample[0])
    return dict(world=world, session=head['session'], tick=snapshot['tick'], towns=[
        dict(id=town['id'], name=town['name'], residents=town['residents'],
             plan=town.get('productionPlanSequence'), forecast=town.get('foodOutlook')) for town in snapshot['settlements']])


def compare(db, baseline):
    world = baseline['world']
    head = db.execute('SELECT last_tick,session,first_tick FROM worlds WHERE world=?', (world,)).fetchone()
    if not head or head['session'] != baseline['session'] or head['last_tick'] < baseline['tick']:
        raise ValueError('observer session changed or world rewound; capture another baseline')
    rows = []
    for town in baseline['towns']:
        forecast = town['forecast']
        row = dict(town=town['name'], plan=town['plan'], forecast=forecast)
        rows.append(row)
        if forecast is None:
            row['status'] = 'MISSING_FORECAST'
            continue
        start = forecast['asOfTick'] + 1
        end = min(head['last_tick'], forecast['asOfTick'] + forecast['horizonTicks'])
        row.update(firstTick=start, lastTick=end)
        if end < start:
            row['status'] = 'AWAITING_FIRST_TICK'
            continue
        if start < max(head['first_tick'], head['last_tick'] - 30 * 24000):
            row['status'] = 'OUTSIDE_RETENTION'
            continue
        # The baseline already contains the accepted forecast. Subsequent
        # stock snapshots are independent of confirmed material and cash flows.
        gap = db.execute("""SELECT reason FROM gaps WHERE world=? AND tick BETWEEN ? AND ?
                            AND reason != 'snapshot_skipped' LIMIT 1""", (world, start, end)).fetchone()
        if gap:
            row.update(status='GAP', reason=gap[0])
            continue
        for table in ('flows', 'sales'):
            if db.execute('SELECT 1 FROM gaps WHERE world=? AND id=?', (world, 'retention:' + table)).fetchone():
                oldest = db.execute('SELECT MIN(tick) FROM ' + table + ' WHERE world=?', (world,)).fetchone()[0]
                if oldest is None or start <= oldest:
                    row['status'] = 'OUTSIDE_RETENTION'
        if row.get('status'):
            continue
        totals = {(x['item'], x['category']): x['qty'] for x in db.execute(
            'SELECT item,category,SUM(quantity) qty FROM flows WHERE world=? AND town=? AND tick BETWEEN ? AND ? GROUP BY item,category',
            (world, town['id'], start, end))}
        row.update(harvested=totals.get(('minecraft:wheat', 'EXTRACTION'), 0),
                   grainUsed=totals.get(('minecraft:wheat', 'PRODUCTION_INPUT'), 0),
                   baked=totals.get(('minecraft:bread', 'PRODUCTION_OUTPUT'), 0),
                   eaten=totals.get(('minecraft:bread', 'MEAL'), 0),
                   fuelUsedAllStations={item: q for (item, category), q in totals.items() if category == 'FUEL'})
        row['settledFood'] = [dict(s) for s in db.execute(
            """SELECT seller,buyer,item,COUNT(*) receipts,SUM(quantity) units,SUM(goods_raw) goodsRaw,SUM(delivery_raw) freightRaw
               FROM sales WHERE world=? AND (seller=? OR buyer=?) AND tick BETWEEN ? AND ?
               AND item IN ('minecraft:wheat','minecraft:bread') GROUP BY seller,buyer,item""",
            (world, town['id'], town['id'], start, end))]
        complete = end == start + forecast['horizonTicks'] - 1
        row['status'] = 'COMPLETE' if complete else 'IN_PROGRESS'
        if complete:
            row.update(harvestMinusPlan=row['harvested'] - forecast['plannedHarvest'],
                       bakeMinusPlan=row['baked'] - forecast['plannedBake'], mealsMinusNeed=row['eaten'] - forecast['householdNeed'])
    return rows


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('database', type=Path)
    action = parser.add_mutually_exclusive_group(required=True)
    action.add_argument('--capture', metavar='WORLD')
    action.add_argument('--compare', type=Path, metavar='CAPTURE_JSON')
    args = parser.parse_args()
    with sqlite3.connect(args.database.resolve().as_uri() + '?mode=ro', uri=True) as db:
        db.row_factory = sqlite3.Row
        db.execute('BEGIN')
        result = capture(db, args.capture) if args.capture else compare(db, json.loads(args.compare.read_text()))
        print(json.dumps(result, ensure_ascii=False, indent=2))
