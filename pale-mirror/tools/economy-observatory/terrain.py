"""Bounded generator-only map demand. No RCON, chunk loading or canonical writes."""
import json
import os
from pathlib import Path
import tempfile
import threading
import time

STEPS = (32, 64, 128, 256, 512, 1024)
SIDE = 16

class Terrain:
    def __init__(self, directory):
        self.directory = directory
        self.lock = threading.Lock()

    def view(self, params):
        directory = self.directory()
        manifest = directory/'manifest.json'
        if not manifest.is_file():
            return {'status':'UNAVAILABLE', 'reason':'Расчёт карты ещё не готов', 'tiles':[]}
        if manifest.stat().st_size > 65536:
            raise ValueError('oversized atlas manifest')
        info = json.loads(manifest.read_text())
        if info.get('schema') != 1 or info.get('world') != params.get('world'):
            return {'status':'UNAVAILABLE','reason':'Карта доступна для текущего мира сервера','tiles':[]}
        if info.get('status') != 'READY':
            return {'status':'UNAVAILABLE','reason':info.get('error') or 'Генератор недоступен','tiles':[], 'manifest':info}
        if time.time()*1000-info['updatedAt'] > 30000:
            return {'status':'UNAVAILABLE','reason':'Обработчик карты не отвечает','tiles':[], 'manifest':info}
        if 'step' not in params:
            return {'status':'READY','manifest':info,'tiles':[]}
        step = int(params['step'])
        if step not in STEPS:
            raise ValueError('unsupported terrain detail')
        coords = [int(params[key]) for key in ('minX','minZ','maxX','maxZ')]
        x0,z0,x1,z1 = coords
        if x1 < x0 or z1 < z0 or x1-x0 >= 6 or z1-z0 >= 6:
            raise ValueError('terrain viewport exceeds36tiles')
        keys = [{'step':step,'x':x,'z':z} for z in range(z0,z1+1) for x in range(x0,x1+1)]
        if any(abs(key[axis]*step*SIDE)>29900000 for key in keys for axis in ('x','z')):
            raise ValueError('terrain coordinates outside supported world')
        tiles, missing = [], []
        for key in keys:
            path = directory/f"{step}_{key['x']}_{key['z']}.json"
            try:
                if path.stat().st_size > 65536: raise ValueError('oversized atlas tile')
                value = json.loads(path.read_text())
                if (value.get('schema') != 1 or value.get('world') != info['world'] or value.get('generation') != info['generation']
                        or any(value.get(k) != v for k,v in key.items())):
                    raise ValueError('atlas tile identity mismatch')
                tiles.append(value)
                os.utime(path,None)  # File LRU; no generated tile contents change.
            except FileNotFoundError:
                missing.append(key)
        if missing:
            # One coalesced viewport file, bounded independently of browser count.
            # Atomic replace prevents the worker from seeing partial JSON.
            request = dict(world=info['world'],generation=info['generation'],tiles=missing)
            with self.lock:
                temporary = None
                try:
                    with tempfile.NamedTemporaryFile(mode='w',dir=directory,prefix='request-',suffix='.tmp',delete=False) as out:
                        temporary=Path(out.name); json.dump(request,out)
                    os.replace(temporary,directory/'request.json')
                finally:
                    if temporary and temporary.exists(): temporary.unlink()
        return {'status':'READY','manifest':info,'tiles':tiles,'requested':len(keys),'missing':len(missing)}
