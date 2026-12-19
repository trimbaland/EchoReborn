import unittest
from echo_perf import parse_mem, parse_system, parse_cpu, parse_frames, summarize, PACKAGES
class PerfParserTest(unittest.TestCase):
    def test_pss_modern_and_legacy(self):
        text = "** MEMINFO in pid 1 [foo] **\nTOTAL 123 4 5 6\nTOTAL PSS: 123 TOTAL SWAP PSS: 5\n** MEMINFO in pid 2 [foo:player] **\nTOTAL PSS: 200 TOTAL SWAP PSS: 2"
        self.assertEqual(parse_mem(text), {"pss_kib":323,"swap_pss_kib":7,"process_count":2})
        self.assertEqual(parse_mem("** MEMINFO in pid 1 [foo] **\n TOTAL 7 3 2 1")["pss_kib"],7)
        self.assertIsNone(parse_mem("No process found")["pss_kib"])
    def test_cpu(self):
        self.assertAlmostEqual(parse_cpu("  1.2% 13/org.echoreborn.display: 1% user\n  0.2% 15/org.echoreborn.display:voice: 0% user\n  9% 14/other: 9% user",PACKAGES[0]),1.4)
        self.assertIsNone(parse_cpu("not available",PACKAGES[1]))
    def test_system(self):
        self.assertEqual(parse_system("MemTotal: 999 kB\nMemAvailable: 222 kB")["MemAvailable"],222)
    def test_frames(self):
        text="---PROFILEDATA---\nFlags,IntendedVsync,FrameCompleted,\n0,1000000,11000000,\n0,1000000,41000000,\n1,1000000,21000000,\n---PROFILEDATA---"
        self.assertEqual(parse_frames(text),{"count":2,"p95_ms":40.0,"over_33_3_ms":1})
    def test_missing_not_zero(self):
        s={"apps": {PACKAGES[0]:{"pss_kib":5000,"cpu_pct":0}, PACKAGES[1]:{"pss_kib":None,"cpu_pct":None}},"system_kib":{"MemAvailable":1222}}
        r=summarize([s])
        self.assertIsNone(r["combined_pss_kib"]["median"])
        self.assertEqual(r["display_pss_kib"]["median"],5000)
if __name__=="__main__": unittest.main()
