import unittest
from shared_requirements import shared_requirements
from test_chain_view import witness


class SharedRequirementsTest(unittest.TestCase):
    def test_split_production_release_is_one_budget(self):
        data = witness()
        data['events'][0]['output'] = 4
        data['supplies'][1]['capturedQuantity'] = 2
        data['supplies'].append(dict(data['supplies'][1]))
        data['requirements'] += [dict(data['requirements'][1], quantity=2)]
        data['transfers'] += [dict(source=2, consumer=2, quantity=2)]
        result = shared_requirements(data)['sharedSources'][0]
        self.assertEqual(result['source'], ('event', 'bake'))
        self.assertEqual((result['captured'], result['assigned'], result['remaining']), (4, 3, 1))

    def test_station_overlap_uses_half_open_intervals(self):
        data = witness()
        data['producers']['bake']['station'] = 'oven'
        data['events'] += [dict(data['events'][0], id='later', rank=1, startsAt=6, releasedAt=9),
                           dict(data['events'][0], id='after', rank=2, startsAt=9, releasedAt=10)]
        data['producers'].update(later={'kind': 'STATION', 'station': 'oven'}, after={'kind': 'STATION', 'station': 'oven'})
        result = shared_requirements(data)
        self.assertEqual(result['stationOverlaps'], [dict(station='oven', events=['bake', 'later'], start=6, end=7)])
        self.assertEqual(result['workerOverlap'], 'UNAVAILABLE_IN_MATERIAL_WITNESS')


if __name__ == '__main__':
    unittest.main()
