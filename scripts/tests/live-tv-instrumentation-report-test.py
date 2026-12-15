#!/usr/bin/env python3
from contextlib import redirect_stdout
import importlib.util
import io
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

    def test_reports_failed_method_and_fixture_line_without_leaking_exception(self):
        with tempfile.TemporaryDirectory() as root:
            name = sorted(module.EXPECTED)[0]
            report = Path(root) / "TEST-fixture.xml"
            report.write_text(
                f'<testsuite><testcase classname="{module.CLASS}" name="{name}">'
                '<failure message="could not find any node matching sensitive.example">at Fixture.test(LiveTvFixturePlaybackTest.kt:42)</failure>'
                '</testcase></testsuite>', encoding="utf-8",
            )
            out = io.StringIO()
            with redirect_stdout(out):
                self.assertEqual(module.main(root), 1)
            self.assertIn(f"{name} (failure) at LiveTvFixturePlaybackTest.kt:42", out.getvalue())
            self.assertIn("selector matched no composed node", out.getvalue())
            self.assertNotIn("sensitive.example", out.getvalue())


if __name__ == "__main__":
    unittest.main()
