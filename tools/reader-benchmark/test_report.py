from pathlib import Path
import tempfile
import unittest

from report import compare, report, stats


class ReportTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.path = Path(directory.name, "test.log")
        cold = "launch cold 500\nstart cold 1272x2800 60\nread 1 1 50000000 0 0 0\ndone cold\n"
        self.log = cold * 10 + "launch suite 500\nstart suite 1272x2800 60\n"
        self.log += "".join(f"read {n} 1 30000000 0 0 0\n" for n in range(1, 31))
        self.log += "".join(f"frames {p} 60 100 4 2 0 8000000 30000000\n"
                            for p in ["menu", "middle", "corner"]) + "done suite\n"

    def test_nearest_rank_and_units(self):
        self.assertEqual(stats(list(range(1, 31)))["p95_ms"], 29)
        self.path.write_text(self.log)
        data = report(self.path)
        self.assertEqual(data["warm_read"]["p95_ms"], 30)
        self.assertEqual(data["phases"]["corner"]["over_percent"], 4)

    def test_rejects_missing_frames_incomplete_runs_or_drift(self):
        for log in [self.log.replace("read 2 ", "read 1 ", 1),
                    self.log.replace("done cold", "", 1),
                    self.log.replace("100 4 2 0", "100 4 2 1", 1),
                    self.log.replace("middle 60", "middle 90"),
                    self.log + "done suite\n",
                    self.log.replace("30000000 0 0 0", "-1 0 0 0", 1),
                    self.log.replace("done suite", ""),
                    self.log.replace(" 0 0 0\n", " 0 0 37\n", 1)]:
            with self.subTest(log=log[:25]):
                self.path.write_text(log)
                with self.assertRaises(ValueError):
                    report(self.path)

    def test_comparison_uses_exact_limits_and_same_display(self):
        self.path.write_text(self.log)
        base = report(self.path)
        self.assertTrue(all(compare(base, base).values()))
        self.path.write_text(self.log.replace("30000000 0 0 0", "500000001 0 0 0")
                             .replace("corner 60 100 4", "corner 60 100 5"))
        checks = compare(base, report(self.path))
        self.assertFalse(checks["warm_p95_at_most_500ms"])
        self.assertFalse(checks["corner_below_5_percent"])
        self.assertFalse(checks["corner_within_baseline"])
        self.path.write_text(self.log.replace("1272x2800", "1080x2400"))
        with self.assertRaises(ValueError):
            compare(base, report(self.path))
