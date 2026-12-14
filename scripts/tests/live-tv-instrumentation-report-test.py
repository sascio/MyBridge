#!/usr/bin/env python3
import importlib.util
from pathlib import Path
import tempfile
import unittest

spec = importlib.util.spec_from_file_location("fixture_report", Path(__file__).with_name("verify-live-tv-instrumentation.py"))
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


class FixtureReportTest(unittest.TestCase):
    def test_missing_skipped_and_passed_tests(self):
        with tempfile.TemporaryDirectory() as root:
            report = Path(root) / "TEST-fixture.xml"
            self.assertEqual(module.main(root), 1)
            cases = "".join(f'<testcase classname="{module.CLASS}" name="{name}"/>' for name in module.EXPECTED)
            report.write_text(f"<testsuite>{cases}</testsuite>", encoding="utf-8")
            self.assertEqual(module.main(root), 0)
            name = sorted(module.EXPECTED)[0]
            report.write_text(f'<testsuite><testcase classname="{module.CLASS}" name="{name}"><skipped/></testcase></testsuite>', encoding="utf-8")
            self.assertEqual(module.main(root), 1)


if __name__ == "__main__":
    unittest.main()
