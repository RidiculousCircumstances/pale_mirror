"""Bounded read-only polling of the existing server performance diagnostic."""
from collections import deque
from rcon import query
import threading
import time

COMMAND = 'pale_mirror v3 inspect performance'
INTERVAL = 10


def point(diagnostic, observed):
    metrics = diagnostic.get('metrics') or {}
    timing = next((s for s in metrics.get('stages', []) if s.get('stage') == 'HOST_TICK'
                   and s.get('kind') == 'minecraft-complete-tick'), {})
    count = timing.get('recentSamples', 0)
    pressure = metrics.get('pressure') or {}
    planning = diagnostic.get('planning') or {}
    return dict(at=observed, tick=diagnostic.get('worldTick'), samples=timing.get('samples'),
                meanMs=timing.get('recentTotalNanos', 0)/count/1e6 if count else None,
                maxMs=timing.get('recentMaxNanos', 0)/1e6 if count else None,
                ready=pressure.get('ready'), routesWaiting=planning.get('pending'),
                fastForward=None, tps=None, cpuCores=None,
                processCpuNanos=(diagnostic.get('jvm') or {}).get('processCpuNanos'))


class Performance:
    def __init__(self, source):
        self.source = source
        self.lock = threading.Lock()
        self.history = deque(maxlen=360)
        self.latest = None
        self.world = None
        self.error = None
        self.observed = None
        self.previous = None

    def collect(self, stopping):
        while not stopping.is_set():
            started = time.monotonic()
            try:
                world, diagnostic = query(self.source, COMMAND, "performance")
                if diagnostic.get('schema') != 2 or diagnostic.get('scope') != 'native_host':
                    raise ValueError('unsupported current-owner performance schema')
                now = time.time()
                current = point(diagnostic, now)
                monotonic = time.monotonic()
                with self.lock:
                    identity = diagnostic.get('processInstance')
                    if world != self.world or identity != getattr(self, 'process', None) or (self.previous and current['samples'] is not None
                            and self.previous[1] is not None and current['samples'] < self.previous[1]):
                        self.history.clear()
                        self.previous = None
                    if self.previous and current['samples'] is not None and self.previous[1] is not None:
                        current['tps'] = (current['samples']-self.previous[1])/(monotonic-self.previous[0])
                    if self.previous and current['processCpuNanos'] is not None and self.previous[2] is not None:
                        cpu = current['processCpuNanos'] - self.previous[2]
                        current['cpuCores'] = cpu / 1e9 / (monotonic - self.previous[0]) if cpu >= 0 else None
                    self.process = identity
                    self.previous = (monotonic, current['samples'], current['processCpuNanos'])
                    self.world, self.latest, self.observed, self.error = world, diagnostic, now, None
                    self.history.append(current)
            except Exception as exc:
                with self.lock:
                    self.error = type(exc).__name__ + ': ' + str(exc)
                    self.previous = None  # Do not bridge missing telemetry as measured TPS.
            stopping.wait(max(0, INTERVAL-(time.monotonic()-started)))

    def view(self):
        with self.lock:
            return dict(world=self.world, latest=self.latest, history=list(self.history), error=self.error,
                        ageSeconds=None if self.observed is None else max(0, time.time()-self.observed), intervalSeconds=INTERVAL)
