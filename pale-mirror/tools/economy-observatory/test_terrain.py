import json
from pathlib import Path
from tempfile import TemporaryDirectory
import time
import unittest
from terrain import Terrain

class AtlasBoundary(unittest.TestCase):
    def test_negative_coordinates_request_only_missing_tiles_and_never_cross_worlds(self):
        with TemporaryDirectory() as temp:
            directory=Path(temp); atlas=Terrain(lambda:directory)
            manifest=dict(schema=1,world='current',generation='generator',status='READY',updatedAt=time.time()*1000)
            (directory/'manifest.json').write_text(json.dumps(manifest))
            query=dict(world='archive',step='128',minX='-2',maxX='-1',minZ='-1',maxZ='-1')
            self.assertEqual(atlas.view(query)['status'],'UNAVAILABLE')
            self.assertFalse((directory/'request.json').exists())
            query['world']='current'
            self.assertEqual(atlas.view(query)['missing'],2)
            request=json.loads((directory/'request.json').read_text())
            self.assertEqual(request['tiles'],[dict(step=128,x=-2,z=-1),dict(step=128,x=-1,z=-1)])
            tile=dict(schema=1,world='current',generation='generator',step=128,x=-2,z=-1)
            (directory/'128_-2_-1.json').write_text(json.dumps(tile))
            self.assertEqual(len(atlas.view(query)['tiles']),1)
            self.assertEqual(json.loads((directory/'request.json').read_text())['tiles'],[dict(step=128,x=-1,z=-1)])
            tile['generation']='foreign';(directory/'128_-2_-1.json').write_text(json.dumps(tile))
            with self.assertRaisesRegex(ValueError,'identity mismatch'): atlas.view(query)

    def test_unbounded_views_invalid_detail_and_stale_workers_do_not_admit_demand(self):
        with TemporaryDirectory() as temp:
            directory=Path(temp);atlas=Terrain(lambda:directory)
            manifest=dict(schema=1,world='current',generation='generator',status='READY',updatedAt=time.time()*1000)
            path=directory/'manifest.json';path.write_text(json.dumps(manifest))
            base=dict(world='current',step='128',minX='0',maxX='5',minZ='0',maxZ='5')
            for changed in [dict(maxX='6'),dict(step='1'),dict(minX='-999999999'),dict(minZ='3',maxZ='2')]:
                with self.subTest(changed=changed),self.assertRaises(ValueError): atlas.view({**base,**changed})
            self.assertFalse((directory/'request.json').exists())
            manifest['updatedAt']=0;path.write_text(json.dumps(manifest))
            self.assertEqual(atlas.view(base)['status'],'UNAVAILABLE')
            self.assertFalse((directory/'request.json').exists())
