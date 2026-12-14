#!/usr/bin/env python3
"""Verify fixture failures remain visible after evidence collection."""
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

SCRIPT = Path(__file__).resolve().parent / "run-live-tv-emulator.sh"


class EmulatorRunnerTest(unittest.TestCase):
    def run_fixture(self, status):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "gradlew").write_text(
                "#!/bin/sh\necho 'e: file:/repo/Fixture.kt:3: unresolved reference'\n"
                f"exit {status}\n", encoding="utf-8")
            (root / "gradlew").chmod(0o755)
            (root / "adb").write_text("#!/bin/sh\nexit 1\n", encoding="utf-8")
            (root / "adb").chmod(0o755)
            return subprocess.run(["bash", str(SCRIPT)], cwd=root, text=True,
                                  capture_output=True, env={**os.environ, "RUNNER_TEMP": tmp,
                                                            "PATH": f"{tmp}:{os.environ['PATH']}"})

    def test_failure_status_survives_failed_evidence_pull(self):
        result = self.run_fixture(17)
        self.assertEqual(result.returncode, 17)
        self.assertIn("::error title=Live TV fixture::e: file:/repo/Fixture.kt:3", result.stdout)

    def test_success_is_not_changed_by_missing_evidence(self):
        result = self.run_fixture(0)
        self.assertEqual(result.returncode, 0)
        self.assertNotIn("::error title=Live TV fixture", result.stdout)


if __name__ == "__main__":
    unittest.main()
