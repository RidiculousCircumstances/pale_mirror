"""Compare frozen dated advisory evidence with unique confirmed flow receipts."""
from collections import defaultdict
from contextlib import closing
import argparse
import json
from pathlib import Path

from window_archive import connect_readonly, sample_cadence


def compare(path):
    with closing(connect_readonly(path)) as db:
        world, session, start, end = db.execute('SELECT * FROM binding').fetchone()
        head = db.execute('SELECT tick FROM head').fetchone()[0]
        if not db.execute("SELECT 1 FROM sqlite_master WHERE name='forecasts' AND type='table'").fetchone():
            return dict(world=world, session=session, status='NO_FORECAST_SCHEMA', rows=[], summary=[])
        cadence = sample_cadence(db)
        issues = db.execute('SELECT tick,reason FROM export_checks').fetchall()
        rows = []
        # Retain one record per publication, never overwrite its horizon with
        # a new result for the same town. Each original window is evaluated.
        previous = {}
        for identity, published, town, body in db.execute('SELECT id,tick,town,body FROM forecasts ORDER BY tick,id'):
            forecast = json.loads(body)
            lo, hi = forecast['asOfTick'], forecast['endTick']
            overlap = lo < previous.get(town, -1)
            if not overlap:
                previous[town] = hi
            valid = 'COMPLETE'
            coverage = {}
            jitter_qualified = False
            if lo < start or hi > end:
                valid = 'OUTSIDE_WINDOW'
            elif head < hi:
                valid = 'IN_PROGRESS'
            else:
                samples = [r[0] for r in db.execute('SELECT tick FROM samples WHERE tick>? AND tick<=? ORDER BY tick', (lo,hi))]
                points = [lo, *samples, hi]
                intervals = [b-a for a,b in zip(points,points[1:])]
                uncovered = sum(max(0, duration-cadence) for duration in intervals)
                unique = len(samples) == len(set(samples))
                receipt_complete = (not issues
                    and not db.execute("SELECT 1 FROM gaps WHERE tick>? AND tick<=? AND reason!='detail_row_retention_limit' LIMIT 1", (lo,hi)).fetchone()
                    and not db.execute("SELECT 1 FROM events e LEFT JOIN flows f ON f.id=e.id WHERE e.kind='flow' AND e.tick>? AND e.tick<=? AND f.id IS NULL LIMIT 1", (lo,hi)).fetchone())
                coverage = dict(unobservedSampleTicks=uncovered, maxSampleInterval=max(intervals),
                                receiptCoverage='NO_DETECTED_LOSS' if receipt_complete else 'INCOMPLETE')
                if uncovered or not unique or not receipt_complete:
                    valid = 'INCOMPLETE_COVERAGE'
                    # Keep the strict verdict. A separate sensitivity estimate
                    # can use uniquely retained receipts when sample jitter
                    # costs less than one nominal interval in total.
                    jitter_qualified = (receipt_complete and unique and bool(samples)
                                        and 0 < uncovered < cadence and max(intervals) < 2*cadence)
            if forecast.get('missingProcesses') and valid == 'COMPLETE':
                valid = 'INCOMPLETE_FORECAST'
            if forecast.get('missingProcesses'):
                jitter_qualified = False
            totals = {(item,category):qty for item,category,qty in db.execute(
                'SELECT item,category,SUM(quantity) FROM flows WHERE town=? AND tick>? AND tick<=? GROUP BY 1,2',
                (town,lo,min(hi,head,end)))}
            for stage in forecast['rows']:
                quantity = stage['quantity']
                category, kind = stage['category'], stage['type']
                # Schema 1 of the native observer named independent additional
                # exportable new-output capacity "extraction", even for recipes.
                # Preserve the original publication; correct only its analytic
                # interpretation when its provenance identifies that schema.
                legacy_capacity = (forecast.get('evidenceSchema') is None
                                   and ('basis' in forecast or forecast.get('provenance') == 'READ_ONLY_DIAGNOSTIC_SAMPLE')
                                   and category == 'EXTRACTION' and kind == 'FEASIBLE_CAPACITY')
                if legacy_capacity:
                    category, kind = 'CARGO_EXPORT', 'EXPORTABLE_NEW_OUTPUT_CAPACITY'
                row = dict(world=world, session=session, forecast=identity, town=town, publishedTick=published,
                           asOfTick=lo, endTick=hi, horizon=hi-lo, overlapsPrior=overlap, publicationLag=published-lo,
                           item=stage['item'], category=category, type=kind, expected=quantity, status=valid)
                row.update(coverage)
                if legacy_capacity:
                    row.update(recordedCategory=stage['category'], recordedType=stage['type'])
                if valid == 'COMPLETE':
                    actual = totals.get((stage['item'],category),0)
                    if kind == 'EXPORTABLE_NEW_OUTPUT_CAPACITY':
                        # Exports include opening stock and mutually exclusive
                        # choices. They provide context, not realized new output
                        # attributable to this independently tested capacity.
                        row.update(observedExports=actual, comparison='CONTEXT_ONLY')
                    elif kind == 'SHARED_STOCK_DELIVERY_REQUIREMENT':
                        # The positive witness covers shared captured stock.
                        # Observed local supply also includes newly produced
                        # material and other receipts without this provenance.
                        row.update(observedLocalSupply=actual, comparison='CONTEXT_ONLY')
                    else:
                        row['actual'] = actual
                        if kind == 'FEASIBLE_PLAN':
                            row['error'] = quantity-actual
                        elif kind == 'UPPER_BOUND':
                            row['boundExceeded'] = max(0,actual-quantity)
                        elif kind == 'NEED':
                            row['unmetNeed'] = max(0,quantity-actual)
                        else:
                            row['capacityMinusActual'] = quantity-actual
                if jitter_qualified:
                    observed = totals.get((stage['item'],category),0)
                    row.update(jitterQualified=True, jitterObservedFlow=observed)
                    if kind == 'FEASIBLE_PLAN':
                        row['jitterError'] = quantity-observed
                rows.append(row)
        groups = defaultdict(list)
        for row in rows:
            groups[(row['town'],row['item'],row['category'],row['type'],row['horizon'])].append(row)
        summary = []
        for key, group in sorted(groups.items()):
            matched = [row for row in group if row['status']=='COMPLETE' and not row['overlapsPrior']]
            jitter = [row for row in group if row.get('jitterQualified') and not row['overlapsPrior']]
            item = dict(zip(('town','item','category','type','horizon'),key))
            item.update(publications=len(group), independentWindows=len(matched),
                        revisions=sum(row['overlapsPrior'] for row in group),
                        incomplete=sum(row['status']!='COMPLETE' for row in group),
                        jitterQualifiedWindows=len(jitter))
            if key[3]=='FEASIBLE_PLAN':
                actual = sum(row['actual'] for row in matched)
                absolute = sum(abs(row['error']) for row in matched)
                item.update(meanError=sum(row['error'] for row in matched)/len(matched) if matched else None,
                            mae=absolute/len(matched) if matched else None, wape=absolute/actual if actual else None,
                            zeroActual=sum(row['actual']==0 for row in matched))
                jitter_actual = sum(row['jitterObservedFlow'] for row in jitter)
                jitter_absolute = sum(abs(row['jitterError']) for row in jitter)
                item.update(jitterMeanError=sum(row['jitterError'] for row in jitter)/len(jitter) if jitter else None,
                            jitterMae=jitter_absolute/len(jitter) if jitter else None,
                            jitterWape=jitter_absolute/jitter_actual if jitter_actual else None)
            summary.append(item)
        return dict(world=world, session=session, status='OBSERVED' if rows else 'NO_FORECAST_PUBLICATIONS',
                    start=start, end=end, rows=rows, summary=summary)


if __name__ == '__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('archive',type=Path)
    print(json.dumps(compare(parser.parse_args().archive),ensure_ascii=False,indent=2))
