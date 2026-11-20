import struct
import time
import unittest
from performance import point, Performance
from unittest.mock import patch
from rcon import receive, frame

class Fragmented:
    def __init__(self, data): self.data=data
    def settimeout(self, value): pass
    def recv(self, size):
        chunk=self.data[:min(size,3)];self.data=self.data[len(chunk):];return chunk

class PerformanceProtocol(unittest.TestCase):
    def test_split_frame_and_invalid_size_are_bounded(self):
        self.assertEqual(receive(Fragmented(frame(2,0,'PMV3_DIAG {}')),time.monotonic()+1),(2,0,'PMV3_DIAG {}'))
        with self.assertRaises(ValueError): receive(Fragmented(struct.pack('<i',1000000)),time.monotonic()+1)
        with self.assertRaises(ConnectionError): receive(Fragmented(b''),time.monotonic()+1)
    def test_missing_measurement_is_unknown_not_zero(self):
        missing=point({},1)
        self.assertIsNone(missing['meanMs']); self.assertIsNone(missing['tps']);self.assertIsNone(missing['ready'])
        measured=point({'metrics':{'stages':[{'stage':'HOST_TICK','kind':'minecraft-complete-tick','recentSamples':2,'recentTotalNanos':8000000,'recentMaxNanos':6000000}]}},1)
        self.assertEqual(measured['meanMs'],4);self.assertEqual(measured['maxMs'],6)

    def test_restart_and_failed_poll_never_bridge_rates(self):
        def diagnostic(process, samples):
            return {'schema':2, 'scope':'native_host', 'processInstance':process,
                    'jvm':{'processCpuNanos':samples*1000000},
                    'metrics':{'stages':[{'stage':'HOST_TICK','kind':'minecraft-complete-tick','samples':samples}]}}
        replies=[('world',diagnostic('a',100)),('world',diagnostic('a',120)),
                 ConnectionError('offline'),('world',diagnostic('a',140)),('world',diagnostic('b',2))]
        observer=Performance('unused')
        class Stop:
            def __init__(self): self.points=[]
            def is_set(self): return len(self.points)==len(replies)
            def wait(self, seconds): self.points.append(observer.view())
        stopping=Stop()
        with patch('performance.query',side_effect=replies): observer.collect(stopping)
        self.assertIsNotNone(stopping.points[1]['history'][-1]['tps'])
        self.assertIsNotNone(stopping.points[2]['error'])
        self.assertIsNone(stopping.points[3]['history'][-1]['tps'])
        self.assertIsNone(stopping.points[3]['history'][-1]['cpuCores'])
        self.assertEqual(len(stopping.points[4]['history']),1)
        self.assertIsNone(stopping.points[4]['history'][0]['tps'])
